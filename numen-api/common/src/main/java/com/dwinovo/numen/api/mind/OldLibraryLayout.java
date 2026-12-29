package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Fingerprint;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.Shelf;
import com.dwinovo.numen.api.mcp.client.McpClientConfig;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Atomic;
import com.dwinovo.numen.api.store.Trees;
import com.dwinovo.numen.api.voice.VoiceProfile;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * 把库目录的旧布局搬成现在的({@code <库>/<名字>},只放主人自己的)。旧布局是 {@code <库>/<命名空间>/<名字>},随模组带来的内容复制在里面,
 * 清单 {@value #MANIFEST} 记每个文件上次写进去的指纹;旧布局的一切只有这里知道。库目录下有清单就要搬,客户端起来时、开库之前搬一次
 * ({@link ClientMachine}),在调用线程上做完。
 *
 * <ul>
 *   <li>没改过的自带内容和所有 {@value #NEW_SUFFIX} 删掉;指着它们的绑定与开关不用动:旧写法 {@code 命名空间:名字} 里命名空间就是插件 id,
 *       和现在插件带来的条目的 id({@link EntryId})是同一个写法;</li>
 *   <li>改过的自带内容与主人自己的搬到平铺的位置,成了主人自己的条目,绑定与开关改指它的新 id;在两个命名空间下有同名的,{@value #MINE}
 *       下的留用原名,别的改叫 {@code <名字>_2};</li>
 *   <li>主人删掉过的自带条目,有开关的库里记成关掉;</li>
 *   <li>全搬成了才删清单。</li>
 * </ul>
 *
 * <p>随时中断都能接着搬:旧的命名空间目录先整个挪进 {@value #ASIDE}(平铺的位置从此只有搬好的东西);先改指向它的绑定与开关、再挪
 * 文件;要删的先整个挪进垃圾目录。一条搬不成记一笔、留在原处,清单留着下次再来,别的照搬。
 */
final class OldLibraryLayout {

    /** 旧布局里有命名空间那一层的几种库。 */
    private static final List<LibraryKind> KINDS = List.of(PersonaLibrary.KIND, ProviderLibrary.KIND, VoiceProfile.KIND,
            SkillRegistry.KIND, McpClientConfig.KIND);
    private static final String MANIFEST = ".shipped.json";
    private static final String NEW_SUFFIX = ".new";
    private static final String ASIDE = ".old";
    private static final String TRASH = ".trash";
    /** 清单里的记号:删掉过的自带条目已经记进偏好了。 */
    private static final String RECORDED = "deletionsRecorded";
    /** 旧布局里主人自己建的条目所在的命名空间。 */
    private static final String MINE = "my";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** 旧布局里的一条。 */
    private record Old(String namespace, String name, Path path) {}

    private final Path client;
    private final Path library;
    /** 清单里记着的文件:相对库目录的路径到指纹。 */
    private final Map<String, String> tracked = new HashMap<>();
    private boolean failed;

    private OldLibraryLayout(Path client) {
        this.client = client;
        this.library = client.resolve("library");
    }

    /**
     * 库目录还是旧布局就搬。搬不成不抛出:记日志,东西都还在,下次启动接着搬。
     *
     * @param client 这台电脑上她的东西的根({@code config/numen/client/})
     */
    static void move(Path client) {
        Path manifest = client.resolve("library").resolve(MANIFEST);
        if (!Files.isRegularFile(manifest)) {
            return;
        }
        try {
            new OldLibraryLayout(client).run(manifest);
        } catch (IOException | RuntimeException e) {
            Constants.LOG.warn("[numen-library] moving the old library layout failed, nothing is lost and it is tried again "
                    + "at the next start", e);
        }
    }

    private void run(Path manifest) throws IOException {
        JsonObject root = object(manifest);
        root.getAsJsonObject("files").entrySet().forEach(e ->
                tracked.put(e.getKey(), e.getValue().getAsJsonObject().get("fingerprint").getAsString()));
        for (Path file : files(library)) {
            if (file.getFileName().toString().endsWith(NEW_SUFFIX)) {
                Trees.deleteFile(file);
            }
        }
        // 要赶在挪动和删除之前:之后"清单里有、盘上没有"就分不清是他删的还是搬走的了
        if (!root.has(RECORDED)) {
            switchOffDeleted();
            root.addProperty(RECORDED, true);
            Atomic.write(manifest, GSON.toJson(root));
        }
        for (LibraryKind kind : KINDS) {
            setAside(kind);
        }
        for (LibraryKind kind : KINDS) {
            moveKind(kind);
        }
        if (failed) {
            return;
        }
        Path aside = library.resolve(ASIDE);
        Trees.delete(aside.resolve(TRASH));
        if (Files.isDirectory(aside)) {
            try (Stream<Path> walk = Files.walk(aside)) {
                walk.sorted(Comparator.reverseOrder()).forEach(Trees::deleteIfEmpty);
            }
            if (Files.isDirectory(aside)) {
                Constants.LOG.warn("[numen-library] files that are not library entries were left in {}", aside);
            }
        }
        Trees.deleteFile(manifest);
    }

    /** 清单里记着、盘上一个文件也没有的自带条目是他删掉的:有开关的库里记成关掉(按同伴挂的库没有开关)。 */
    private void switchOffDeleted() throws IOException {
        Path prefs = client.resolve("prefs.json");
        for (LibraryKind kind : KINDS) {
            if (Mount.chosenPerCompanion(kind)) {
                continue;
            }
            Map<String, Boolean> present = new HashMap<>();
            for (String path : tracked.keySet()) {
                String[] parts = path.split("/");
                if (parts.length == 3 && parts[0].equals(kind.dir()) && parts[2].endsWith(kind.suffix())) {
                    present.merge(parts[1] + ":" + parts[2].substring(0, parts[2].length() - kind.suffix().length()),
                            Files.isRegularFile(library.resolve(path)), Boolean::logicalOr);
                }
            }
            List<String> deleted = present.entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey)
                    .sorted().toList();
            if (deleted.isEmpty()) {
                continue;
            }
            JsonObject read = readable(prefs);
            JsonObject root = read == null ? new JsonObject() : read;
            JsonObject off = root.has("disabled") ? root.getAsJsonObject("disabled") : new JsonObject();
            JsonArray names = off.has(kind.dir()) ? off.getAsJsonArray(kind.dir()) : new JsonArray();
            deleted.forEach(names::add);
            off.add(kind.dir(), names);
            root.add("disabled", off);
            Atomic.write(prefs, GSON.toJson(root));
        }
    }

    /** 这种库的旧命名空间目录整个挪进 {@value #ASIDE}。 */
    private void setAside(LibraryKind kind) throws IOException {
        for (Path folder : children(library.resolve(kind.dir()))) {
            String namespace = folder.getFileName().toString();
            if (!Files.isDirectory(folder) || namespace.startsWith(".") || !isNamespace(kind, folder)) {
                continue;
            }
            Path target = library.resolve(ASIDE).resolve(kind.dir()).resolve(namespace);
            try {
                Files.createDirectories(target.getParent());
                Files.move(folder, target);
            } catch (IOException e) {
                failed(folder, e);
            }
        }
    }

    /** 文件型的库里目录都是命名空间;目录型的库里,条目自己带着那个必须有的文件,命名空间目录装的是条目。 */
    private boolean isNamespace(LibraryKind kind, Path folder) throws IOException {
        if (!kind.isDirectory()) {
            return true;
        }
        if (Files.isRegularFile(folder.resolve(kind.marker()))) {
            return false;
        }
        String prefix = kind.dir() + "/" + folder.getFileName() + "/";
        return tracked.keySet().stream().anyMatch(path -> path.startsWith(prefix))
                || children(folder).stream().anyMatch(child -> Files.isRegularFile(child.resolve(kind.marker())));
    }

    private void moveKind(LibraryKind kind) throws IOException {
        Path dir = library.resolve(kind.dir());
        Path aside = library.resolve(ASIDE).resolve(kind.dir());
        List<Old> entries = new ArrayList<>();
        for (Path space : children(aside)) {
            for (Path path : children(space)) {
                String file = path.getFileName().toString();
                boolean entry = kind.isDirectory() ? Files.isDirectory(path)
                        : Files.isRegularFile(path) && file.endsWith(kind.suffix());
                String name = entry && !kind.isDirectory() ? file.substring(0, file.length() - kind.suffix().length()) : file;
                if (entry && EntryId.segment(name)) {
                    entries.add(new Old(space.getFileName().toString(), name, path));
                }
            }
        }
        entries.sort(Comparator.comparing((Old old) -> !old.namespace().equals(MINE))
                .thenComparing(Old::namespace).thenComparing(Old::name));

        // 文件名不分大小写地算占用:Windows 上只差大小写的两个放不进同一个目录
        Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        Shelf.Scan flat = Shelf.scan(kind, null, dir);
        flat.items().keySet().forEach(id -> taken.add(id.name()));
        flat.broken().forEach(broken -> taken.add(broken.name()));
        // 改名要避开的:已经搬好的、还没搬的、清单记过的。中断了再来,这一批还是这些名字,挑出来的新名字不变
        Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        all.addAll(taken);
        entries.forEach(old -> all.add(old.name()));
        for (String path : tracked.keySet()) {
            String[] parts = path.split("/");
            if (parts.length >= 3 && parts[0].equals(kind.dir())) {
                all.add(kind.isDirectory() || !parts[2].endsWith(kind.suffix()) ? parts[2]
                        : parts[2].substring(0, parts[2].length() - kind.suffix().length()));
            }
        }

        for (Old old : entries) {
            try {
                if (untouched(kind, old)) {
                    discard(old.path());
                    continue;
                }
                if (kind.isDirectory() && !Files.isRegularFile(old.path().resolve(kind.marker()))) {
                    Constants.LOG.warn("[numen-library] {} has no {}, left where it is", old.path(), kind.marker());
                    continue;
                }
                String name = old.name();
                if (taken.contains(name)) {
                    for (int i = 2; all.contains(name); i++) {
                        name = old.name() + "_" + i;
                    }
                }
                repoint(kind, old.namespace() + ":" + old.name(), EntryId.own(name).toString());
                Files.createDirectories(dir);
                Files.move(old.path(), dir.resolve(kind.isDirectory() ? name : name + kind.suffix()));
                taken.add(name);
                all.add(name);
            } catch (IOException | RuntimeException e) {
                failed(old.path(), e);
            }
        }
    }

    /** 是清单记着的自带内容,而且一个文件没多、没少、没改。 */
    private boolean untouched(LibraryKind kind, Old old) throws IOException {
        String base = kind.dir() + "/" + old.namespace() + "/" + old.name();
        Map<String, String> recorded = new HashMap<>();
        tracked.forEach((path, fingerprint) -> {
            if (kind.isDirectory() ? path.startsWith(base + "/") : path.equals(base + kind.suffix())) {
                recorded.put(path, fingerprint);
            }
        });
        if (recorded.isEmpty()) {
            return false;
        }
        Map<String, String> now = new HashMap<>();
        for (Path file : kind.isDirectory() ? files(old.path()) : List.of(old.path())) {
            String path = kind.isDirectory()
                    ? base + "/" + old.path().relativize(file).toString().replace(java.io.File.separatorChar, '/')
                    : base + kind.suffix();
            now.put(path, Fingerprint.of(Files.readAllBytes(file)));
        }
        return now.equals(recorded);
    }

    /** 整个挪进垃圾目录(一步到位),全搬完了再清:删到一半的目录下次会被当成他改过的。 */
    private void discard(Path path) throws IOException {
        Path trash = library.resolve(ASIDE).resolve(TRASH);
        Files.createDirectories(trash);
        Files.move(path, trash.resolve(java.util.UUID.randomUUID().toString()), StandardCopyOption.ATOMIC_MOVE);
    }

    /** 指着 {@code from} 的绑定与开关改指 {@code to}。 */
    private void repoint(LibraryKind kind, String from, String to) throws IOException {
        for (Path home : children(client.resolve("companions"))) {
            Path file = home.resolve(Bindings.FILE);
            JsonObject binding = readable(file);
            if (binding == null) {
                continue;
            }
            String before = binding.toString();
            for (Slot slot : Slot.values()) {
                if (!slot.kind().equals(kind)) {
                    continue;
                }
                JsonElement value = binding.get(slot.wire());
                if (value instanceof JsonObject bound) {
                    replace(bound, "id", from, to);
                } else {
                    replace(binding, slot.wire(), from, to);
                }
            }
            for (Mount mount : Mount.values()) {
                if (mount.kind().equals(kind) && binding.get(mount.wire()) instanceof JsonArray ids) {
                    replace(ids, from, to);
                }
            }
            if (!binding.toString().equals(before)) {
                Atomic.write(file, GSON.toJson(binding));
            }
        }
        Path prefs = client.resolve("prefs.json");
        JsonObject root = readable(prefs);
        if (root != null && root.get("disabled") instanceof JsonObject off && off.get(kind.dir()) instanceof JsonArray ids
                && replace(ids, from, to)) {
            Atomic.write(prefs, GSON.toJson(root));
        }
    }

    private static void replace(JsonObject o, String key, String from, String to) {
        if (o.get(key) instanceof JsonPrimitive p && p.getAsString().equals(from)) {
            o.addProperty(key, to);
        }
    }

    private static boolean replace(JsonArray array, String from, String to) {
        boolean changed = false;
        for (int i = 0; i < array.size(); i++) {
            if (array.get(i) instanceof JsonPrimitive p && p.getAsString().equals(from)) {
                array.set(i, new JsonPrimitive(to));
                changed = true;
            }
        }
        return changed;
    }

    private void failed(Path path, Exception e) {
        failed = true;
        Constants.LOG.warn("[numen-library] cannot move {}, it stays where it is and is tried again at the next start: {}",
                path, e.toString());
    }

    /** 这个 JSON 文件的内容;没有这个文件、或写坏了(里面没有可改指的东西)是 {@code null}。 */
    private static JsonObject readable(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            return object(file);
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-library] {} cannot be read, left as it is: {}", file, unreadable.toString());
            return null;
        }
    }

    private static JsonObject object(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static List<Path> children(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(dir)) {
            return children.sorted().toList();
        }
    }

    private static List<Path> files(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
