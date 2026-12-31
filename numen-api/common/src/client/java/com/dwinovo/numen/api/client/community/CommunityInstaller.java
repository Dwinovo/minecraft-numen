package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.client.community.Catalog.Card;
import com.dwinovo.numen.api.client.community.Catalog.Detail;
import com.dwinovo.numen.api.client.community.Catalog.Kind;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.FrontMatter;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.Shelf;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Trees;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.*;
import static com.dwinovo.numen.api.client.community.CommunityFailure.conflict;

/** 安装的边界是一次无覆盖的本地新增。网络和授权都在进入货架的临界区前完成。 */
public final class CommunityInstaller {
    private final Function<LibraryKind, Library> libraries;
    private final Predicate<String> reserved;

    public CommunityInstaller(Function<LibraryKind, Library> libraries, Predicate<String> reserved) {
        this.libraries = libraries;
        this.reserved = reserved;
    }

    private Library library(Kind kind) {
        return libraries.apply(switch (kind) {
            case SKILL -> SkillRegistry.KIND;
            case PERSONA -> PersonaLibrary.KIND;
            case PLUGIN -> throw new CommunityFailure(PACKAGE);
        });
    }

    /** 在查询线程打开这一页用到的库。画面只读最新货架,同名仅表示位置已占用。 */
    public Predicate<Card> localEntries(List<Card> items) {
        var shelves = new EnumMap<Kind, Shelf>(Kind.class);
        for (Card card : items) {
            if (card.kind() != Kind.PLUGIN) shelves.computeIfAbsent(card.kind(), k -> library(k).shelf());
        }
        return card -> {
            Shelf shelf = shelves.get(card.kind());
            EntryId id = card.localId();
            return shelf != null && id != null && shelf.holds(id);
        };
    }

    public void install(Detail detail, byte[] bytes) {
        var card = detail.card();
        Map<String, byte[]> files = CommunityPackage.unpack(card, detail.download(), bytes);
        Library library = library(card.kind());
        LibraryKind kind = library.kind();
        EntryId id = card.localId();
        Shelf shelf = library.shelf();
        Path target = shelf.pathOf(id);
        if (!kind.isDirectory()) {
            try {
                shelf.createFile(id, files.get(card.fileName()));
            } catch (FileAlreadyExistsException conflict) {
                throw conflict(target);
            } catch (IOException failed) {
                throw new CommunityFailure(DISK);
            }
            return;
        }

        String text = new String(files.get(kind.marker()), StandardCharsets.UTF_8);
        var called = kind.check().of(id, text);
        if (called.problem() != null || !called.name().equals(id.name())
                || FrontMatter.parse(text).content().isBlank())
            throw new CommunityFailure(PACKAGE);
        if (reserved.test(called.name())) throw new CommunityFailure(COMMAND, called.name());

        try {
            shelf.checkDirectory();
            Files.createDirectories(shelf.dir());
            Path root = shelf.dir().getParent();
            Path temp = Files.createTempDirectory(root.getParent(), ".install-");
            try {
                Path staged = temp.resolve(target.getFileName());
                for (var file : files.entrySet()) {
                    Path path = staged.resolve(file.getKey());
                    Files.createDirectories(path.getParent());
                    Files.write(path, file.getValue(), StandardOpenOption.CREATE_NEW);
                }
                synchronized (shelf) {
                    shelf.settled().join();
                    library.reload();
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw conflict(target);
                    for (Shelf.Item item : shelf.items()) {
                        if (kind.check().of(item.id(), item.text()).name().equalsIgnoreCase(called.name()))
                            throw conflict(item.path());
                    }
                    try {
                        Files.move(staged, target);
                    } catch (FileAlreadyExistsException exists) {
                        throw conflict(target);
                    }
                    boolean loaded = false;
                    try {
                        library.reload();
                        Library.Entry entry = library.findAny(id);
                        if (entry == null || !text.equals(entry.text())) throw new CommunityFailure(DISK);
                        loaded = true;
                    } finally {
                        if (!loaded && unchanged(target, files)) {
                            Files.move(target, staged);
                            library.reload();
                        }
                    }
                }
            } finally {
                Trees.delete(temp);
            }
        } catch (IOException failed) {
            throw new CommunityFailure(DISK);
        }
    }

    private static boolean unchanged(Path target, Map<String, byte[]> files) throws IOException {
        Set<Path> expected = new HashSet<>();
        for (var file : files.entrySet()) {
            Path path = target.resolve(file.getKey());
            while (path.startsWith(target)) {
                expected.add(path);
                path = path.getParent();
            }
        }
        try (var tree = Files.walk(target)) {
            if (!tree.allMatch(p -> expected.remove(p) && !Files.isSymbolicLink(p)) || !expected.isEmpty()) return false;
        }
        for (var file : files.entrySet()) {
            Path path = target.resolve(file.getKey());
            if (!Files.isRegularFile(path) || Files.size(path) != file.getValue().length
                    || !Arrays.equals(Files.readAllBytes(path), file.getValue())) return false;
        }
        return true;
    }
}
