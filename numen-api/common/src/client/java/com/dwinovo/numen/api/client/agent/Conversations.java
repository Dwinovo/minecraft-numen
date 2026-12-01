package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.agent.conversation.Conversation;
import com.dwinovo.numen.api.store.JsonDoc;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.dwinovo.numen.api.client.seat.ClientSeats;
import com.dwinovo.numen.api.mind.LoopHost;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 主人客户端上跟她们的私聊:名册上每只同伴一个({@link Conversation});选中谁、置顶、文件夹、草稿、已读是这台机器的展示偏好,落在
 * {@code conversation_prefs.json},删了不丢她的任何东西。说话、停止都落到她的大脑上。
 *
 * <p>客户端主线程专用。
 */
public final class Conversations {

    private static Conversations instance;

    private final Path prefsFile;

    /** 当前交互对象的 id(见 {@link #select});重进游戏还是对着上次那个。 */
    private String selectedId;
    /** 每个会话主人看到哪了(最后看到的那条的时间戳);左栏据此数未读。 */
    private final Map<String, Long> seen = new HashMap<>();
    /** 每个会话里打了一半没发的话(Telegram 的草稿):切走时留下,切回来拿回;左栏标"草稿"。 */
    private final Map<String, String> drafts = new HashMap<>();
    /** 置顶的会话(Telegram 左栏置顶),按置顶的先后排在最上面。 */
    private final List<String> pinned = new ArrayList<>();
    /** 会话分组(Telegram 的 Chat Folders):主人建的分组、选中哪个分组。 */
    private final ChatFolders folders = new ChatFolders();

    private Conversations(Path prefsFile) {
        this.prefsFile = prefsFile;
    }

    public static Conversations instance() {
        if (instance == null) {
            instance = new Conversations(Homes.clientDir().resolve("conversation_prefs.json"));
            instance.load();
        }
        return instance;
    }

    // ---- 展示偏好的落盘 ----

    private JsonDoc doc(Path file) {
        return new JsonDoc(file, JsonDoc.Format.of(1), NumenIo.inline("numen-convo"));
    }

    /** 读展示偏好。 */
    private void load() {
        Path source = prefsFile;
        try {
            doc(source).read().ifPresent(this::readPrefs);
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-convo] {} cannot be read, using empty display preferences: {}", source.getFileName(), unreadable.toString());
        }
    }

    private void readPrefs(JsonObject root) {
        selectedId = root.has("selected") && root.get("selected").isJsonPrimitive()
                ? root.get("selected").getAsString() : null;
        seen.clear();
        if (root.has("seen") && root.get("seen").isJsonObject()) {
            for (var e : root.getAsJsonObject("seen").entrySet()) {
                if (e.getValue().isJsonPrimitive()) {
                    seen.put(e.getKey(), e.getValue().getAsLong());
                }
            }
        }
        pinned.clear();
        if (root.has("pinned") && root.get("pinned").isJsonArray()) {
            for (var e : root.getAsJsonArray("pinned")) {
                if (e.isJsonPrimitive()) pinned.add(e.getAsString());
            }
        }
        drafts.clear();
        if (root.has("drafts") && root.get("drafts").isJsonObject()) {
            for (var e : root.getAsJsonObject("drafts").entrySet()) {
                if (e.getValue().isJsonPrimitive()) {
                    drafts.put(e.getKey(), e.getValue().getAsString());
                }
            }
        }
        folders.read(root);
    }

    private void save() {
        JsonObject root = new JsonObject();
        if (selectedId != null) {
            root.addProperty("selected", selectedId);
        }
        if (!seen.isEmpty()) {
            JsonObject o = new JsonObject();
            for (var e : seen.entrySet()) {
                o.addProperty(e.getKey(), e.getValue());
            }
            root.add("seen", o);
        }
        if (!pinned.isEmpty()) {
            JsonArray a = new JsonArray();
            pinned.forEach(a::add);
            root.add("pinned", a);
        }
        if (!drafts.isEmpty()) {
            JsonObject o = new JsonObject();
            for (var e : drafts.entrySet()) {
                o.addProperty(e.getKey(), e.getValue());
            }
            root.add("drafts", o);
        }
        folders.write(root);
        doc(prefsFile).write(root);
    }

    // ---- 看到哪了 ----

    public long lastSeen(Conversation conv) {
        return seen.getOrDefault(conv.id(), 0L);
    }

    /** 主人看到了这一条(及之前的)。只在更晚时记并落盘——面板每帧都会调,不能每帧写盘。 */
    public void markSeen(Conversation conv, long ts) {
        if (ts > lastSeen(conv)) {
            seen.put(conv.id(), ts);
            save();
        }
    }

    // ---- 置顶 ----

    public boolean pinned(Conversation conv) {
        return pinned.contains(conv.id());
    }

    /** 置顶或取消置顶;新置顶的排在已置顶的最下面。落盘。 */
    public void togglePin(Conversation conv) {
        if (!pinned.remove(conv.id())) pinned.add(conv.id());
        save();
    }

    // ---- 分组 ----

    /** 标签条上的分组,按显示顺序。 */
    public List<String> folderIds() {
        return folders.ids();
    }

    /** 左栏此刻按哪个分组筛。 */
    public String folder() {
        return folders.active();
    }

    /** 切到这个分组。只在变了时落盘。 */
    public void selectFolder(String id) {
        if (folders.select(id)) save();
    }

    /** 这个会话在不在这个分组里。 */
    public boolean inFolder(String folderId, Conversation conv) {
        return folders.includes(folderId, conv.id());
    }

    /** 主人建的那个分组;内置的是 null。 */
    public ChatFolders.Folder customFolder(String id) {
        return folders.get(id);
    }

    /** 建一个分组(起名、收哪些会话)。落盘。 */
    public void createFolder(String name, List<String> conversationIds) {
        folders.create(name, conversationIds);
        save();
    }

    /** 改分组的名字和收哪些会话。落盘。 */
    public void editFolder(String id, String name, List<String> conversationIds) {
        if (folders.edit(id, name, conversationIds)) save();
    }

    /** 删分组;里面的会话不受影响。落盘。 */
    public void deleteFolder(String id) {
        if (folders.delete(id)) save();
    }

    /** 把这个会话放进分组,已经在里面就拿出来。落盘。 */
    public void toggleInFolder(String folderId, Conversation conv) {
        if (folders.toggle(folderId, conv.id())) save();
    }

    // ---- 草稿 ----

    /** 这个会话里没发出去的那句;没有是空串。 */
    public String draft(Conversation conv) {
        return drafts.getOrDefault(conv.id(), "");
    }

    /** 记下(空串 = 清掉)。只在变了时落盘。 */
    public void setDraft(Conversation conv, String text) {
        String t = text == null ? "" : text;
        if (t.equals(draft(conv))) return;
        if (t.isEmpty()) drafts.remove(conv.id()); else drafts.put(conv.id(), t);
        save();
    }

    // ---- 当前交互对象 ----

    /** 选中这个会话:转盘确认、G 面板开在谁身上或切到谁,都走这里。落盘。 */
    public void select(Conversation conv) {
        if (conv == null || conv.id().equals(selectedId)) {
            return;
        }
        selectedId = conv.id();
        save();
    }

    /**
     * 选中的那个:id 就是她的 UUID,看她还在不在名册上;遣散了的、别的存档里的、不是 UUID 的,都是 null。
     */
    public Conversation selected() {
        if (selectedId == null) {
            return null;
        }
        UUID her;
        try {
            her = UUID.fromString(selectedId);
        } catch (IllegalArgumentException notUuid) {
            return null;
        }
        return NumenRoster.instance().name(her) != null ? of(her) : null;
    }

    // ---- 取 ----

    /** 跟这一只的私聊:id 就是她的 UUID,面板每帧重列左栏、每次说话都现构一遍,身份得稳定才认得出"还是同一个"。 */
    public Conversation of(UUID companion) {
        return Conversation.with(companion);
    }

    /** 左栏列的那些:名册上每只一个。置顶的按置顶先后排最上面,其余照名册的顺序。 */
    public List<Conversation> all() {
        Map<String, Conversation> out = new java.util.LinkedHashMap<>();
        for (NumenRoster.Entry e : NumenRoster.instance().entries()) {
            Conversation c = of(e.uuid());
            out.put(c.id(), c);
        }
        List<Conversation> sorted = new ArrayList<>();
        for (String id : pinned) {
            Conversation c = out.remove(id);
            if (c != null) sorted.add(c);
        }
        sorted.addAll(out.values());
        return sorted;
    }

    /** 这个私聊的那一只:背包、用量、目标、人设、遣散这些同伴专属的东西都落在她身上。 */
    public UUID soloOf(Conversation conv) {
        return conv.members().getFirst();
    }

    // ---- 说 ----

    /**
     * 在这个私聊里说一句话——Y 键、面板输入框、语音转写共用的唯一一个入口:话直接交给她的大脑。
     *
     * @return 这句话有没有送出去(话不空、她的大脑在)。界面拿它判"要不要把主人这句话回显在聊天流里"
     */
    public boolean say(Conversation conv, String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        LoopHost brain = ClientSeats.brain(soloOf(conv));
        if (brain == null) {
            return false;
        }
        brain.submitPrompt(text);
        return true;
    }

    /** 她此刻在向主人提问的提问;没有是 null。 */
    public static com.dwinovo.numen.api.agent.tool.Asking asking(Conversation conv) {
        LoopHost brain = ClientSeats.brain(instance().soloOf(conv));
        return brain == null ? null : brain.questions().pending();
    }

    // ---- 停 ----

    /** 停止:她的循环停下。 */
    public void abort(Conversation conv) {
        LoopHost brain = ClientSeats.brain(soloOf(conv));
        if (brain != null) {
            brain.abort();
        }
    }

    /** 她能不能被停。 */
    public boolean canAbort(Conversation conv) {
        return ClientCompanions.get(soloOf(conv)).map(view -> view.status().canInterrupt()).orElse(false);
    }
}
