package com.dwinovo.numen.plugins.minecraft.place;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.plugins.minecraft.SavedDataAccess;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 同一存档里主人与其同伴共用的地点簿。名称全等优先,标签与模糊匹配只在没有歧义时使用。只在服务端主线程访问。 */
public final class PlaceBook extends SavedData {

    /** 存档内的数据名。 */
    private static final String DATA_NAME = "numen_places";

    /** 上限。够记下一个基地的全部设施与几处矿点;再多就不是"记得住"而是"翻不完"。 */
    public static final int MAX_PLACES = 64;
    public static final int MAX_NAME_CHARS = 48;
    public static final int MAX_TAGS = 12;
    public static final int MAX_TAG_CHARS = 16;
    public static final int MAX_NOTE_CHARS = 120;

    /** 记录位置时的视线长度:与玩家的交互距离同量级,够从站着的位置指到旁边那格。 */
    private static final double AIM_REACH = 5.0;

    /**
     * 一个地点。
     *
     * @param name      主人/她给的说法,如"床旁边的箱子"。查表的第一个键。
     * @param tags      自由词条:床边、矿石、石头、常用…… <b>她自己打</b>,记的是用途。
     * @param dimension 维度。<b>必须存</b>——不存的话主世界基地的箱子和地狱的箱子
     *                  在记录里长得一模一样,那正是这个类要修的病。
     * @param block     记录时那一格的方块 id,自动填。用来在回执里说清"这是什么"。
     * @param note      一句话备注(可选)。
     * @param since     记录时刻(毫秒),只用于显示先后。
     */
    public record Place(String name, List<String> tags, ResourceKey<Level> dimension,
                        int x, int y, int z, String block, String note, long since) {

        public BlockPos pos() {
            return new BlockPos(x, y, z);
        }

        /** 一行给人看的样子:名字 (方块) @x,y,z [词条] — 备注。 */
        public String line() {
            StringBuilder sb = new StringBuilder(name);
            if (block != null && !block.isBlank()) {
                sb.append(" (").append(block).append(')');
            }
            sb.append(" ").append(dimId(dimension)).append(" @").append(x).append(',').append(y).append(',').append(z);
            if (!tags.isEmpty()) {
                sb.append(" [").append(String.join("/", tags)).append(']');
            }
            if (note != null && !note.isBlank()) {
                sb.append(" — ").append(note);
            }
            return sb.toString();
        }
    }

    /** 查表结果:{@code place} 命中唯一一条,{@code candidates} 是歧义/查无时的候选。 */
    public record Match(Place place, List<Place> candidates) {
        public boolean found() {
            return place != null;
        }
    }

    private static <T> MapCodec<T> strictOptionalField(Codec<T> codec, String name, T fallback) {
        return new MapCodec<>() {
            @Override
            public <S> Stream<S> keys(DynamicOps<S> ops) {
                return Stream.of(ops.createString(name));
            }

            @Override
            public <S> DataResult<T> decode(DynamicOps<S> ops, MapLike<S> input) {
                S value = input.get(name);
                if (value == null) {
                    return DataResult.success(fallback);
                }
                return codec.parse(ops, value);
            }

            @Override
            public <S> RecordBuilder<S> encode(T input, DynamicOps<S> ops, RecordBuilder<S> prefix) {
                return prefix.add(name, codec.encodeStart(ops, input));
            }
        };
    }

    private static final Codec<Place> PLACE_CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(Place::name),
            strictOptionalField(Codec.STRING.listOf(), "tags", List.of()).forGetter(Place::tags),
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(Place::dimension),
            Codec.INT.fieldOf("x").forGetter(Place::x),
            Codec.INT.fieldOf("y").forGetter(Place::y),
            Codec.INT.fieldOf("z").forGetter(Place::z),
            strictOptionalField(Codec.STRING, "block", "").forGetter(Place::block),
            strictOptionalField(Codec.STRING, "note", "").forGetter(Place::note),
            strictOptionalField(Codec.LONG, "since", 0L).forGetter(Place::since)
    ).apply(i, Place::new));

    private static final Codec<PlaceBook> CODEC = RecordCodecBuilder.create(i -> i.group(
            PLACE_CODEC.listOf().fieldOf("places")
                    .forGetter(b -> new ArrayList<>(b.places))
    ).apply(i, PlaceBook::new));

    private final List<Place> places = new ArrayList<>();
    /** The saved-data payload could not be decoded. Keep it read-only so a bad load cannot overwrite the original file. */
    private boolean unreadable;

    PlaceBook() {}

    private PlaceBook(List<Place> loaded) {
        places.addAll(loaded);
    }

    // 1.20.1 早于 SavedData.Factory:走 get/set 并在外层 .dat 不可读时 fail-closed。
    public static PlaceBook get(MinecraftServer server, java.util.UUID owner) {
        if (owner == null) throw new IllegalStateException("Missing place book owner");
        Path dataFile = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA_NAME + "_" + owner + ".dat");
        PlaceBook book = getOrCreate(server.overworld().getDataStorage(), dataFile);
        book.checkReadable();
        return book;
    }

    static PlaceBook getOrCreate(DimensionDataStorage storage, Path dataFile) {
        String file = dataFile.getFileName().toString();
        String key = file.substring(0, file.length() - ".dat".length());
        return SavedDataAccess.getOrCreate(storage, key, dataFile, PlaceBook::load, PlaceBook::new, () -> {
            Constants.LOG.error("[numen-place] Existing numen_places data could not be read; locking place book read-only");
            return unreadableBook();
        });
    }

    private static PlaceBook unreadableBook() {
        PlaceBook broken = new PlaceBook();
        broken.unreadable = true;
        return broken;
    }

    private void checkReadable() {
        if (unreadable) {
            throw new IllegalStateException("Invalid numen_places data");
        }
    }

    // ==================== 查 ====================

    public List<Place> all() {
        checkReadable();
        return List.copyOf(places);
    }

    public boolean isEmpty() {
        checkReadable();
        return places.isEmpty();
    }

    /**
     * 按名字或词条查一处地点。
     *
     * <p>打分从高到低:名字全等 → 词条全等 → 名字互相包含 → 词条互相包含 → 备注/方块包含。
     * <b>同分的取不到就报歧义</b>,把同分的都列进 candidates —— 猜一个错的比说"我不确定"
     * 更贵:她会跑到错的地方,而主人得从头解释一遍。
     */
    public Match find(String query) {
        checkReadable();
        String q = normalize(cleanName(query));
        if (q.isEmpty()) {
            return new Match(null, all());
        }
        return bestMatch(places, q);
    }

    private static Match bestMatch(List<Place> pool, String q) {
        int best = 0;
        List<Place> top = new ArrayList<>();
        for (Place p : pool) {
            int s = score(p, q);
            if (s > best) {
                best = s;
                top.clear();
                top.add(p);
            } else if (s == best && s > 0) {
                top.add(p);
            }
        }
        if (top.size() == 1) {
            return new Match(top.get(0), List.of());
        }
        return new Match(null, List.copyOf(top));
    }

    /** 折叠大小写、空格、下划线、连字符、全角空格:"床边的箱子"/"床边 箱子"/"床边_箱子"是同一个词。 */
    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '_' || c == '-' || c == '　' || c == '\t' || c == '\n') {
                continue;
            }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    /** 一条记录对 {@code q}(已 normalize)的匹配分;0 = 不匹配。 */
    static int score(Place p, String q) {
        String name = normalize(p.name());
        if (name.equals(q)) {
            return 100;
        }
        for (String t : p.tags()) {
            if (normalize(t).equals(q)) {
                return 90;
            }
        }
        if (!name.isEmpty() && (name.contains(q) || q.contains(name))) {
            return 70;
        }
        for (String t : p.tags()) {
            String n = normalize(t);
            if (!n.isEmpty() && (n.contains(q) || q.contains(n))) {
                return 60;
            }
        }
        if (normalize(p.note()).contains(q)) {
            return 30;
        }
        if (normalize(p.block()).contains(q)) {
            return 20;
        }
        return 0;
    }

    /** 用过的全部词条(去重、保序)。查不到时连同候选一起给人看,下一次就能对上。 */
    public List<String> allTags() {
        checkReadable();
        Set<String> out = new LinkedHashSet<>();
        for (Place p : places) {
            out.addAll(p.tags());
        }
        return List.copyOf(out);
    }

    // ==================== 写 ====================

    /**
     * 记一处地点。<b>同名且同维度才更新</b>:坐标覆盖,词条取并集(她可以一次加几个词条,
     * 不必一次说全)。不同维度允许使用相同的人类名称,避免下界的地点覆盖主世界记录。
     *
     * @return 记下的那条;已满且不是同名更新时返回 null
     */
    public Place remember(String name, List<String> tags, ResourceKey<Level> dimension,
                          BlockPos pos, String block, String note) {
        checkReadable();
        String clean = clip(name, MAX_NAME_CHARS);
        if (normalize(clean).isEmpty()) {
            return null;
        }
        List<String> newTags = cleanTags(tags);
        for (int i = 0; i < places.size(); i++) {
            Place old = places.get(i);
            if (!normalize(old.name()).equals(normalize(clean)) || !old.dimension().equals(dimension)) {
                continue;
            }
            Set<String> merged = new LinkedHashSet<>(old.tags());
            merged.addAll(newTags);
            Place updated = new Place(clean, merged.stream().limit(MAX_TAGS).toList(), dimension,
                    pos.getX(), pos.getY(), pos.getZ(), block,
                    note == null || note.isBlank() ? old.note() : clip(note, MAX_NOTE_CHARS),
                    old.since() == 0 ? System.currentTimeMillis() : old.since());
            places.set(i, updated);
            setDirty();
            return updated;
        }
        if (places.size() >= MAX_PLACES) {
            return null;
        }
        Place created = new Place(clean, newTags, dimension, pos.getX(), pos.getY(), pos.getZ(),
                block, clip(note, MAX_NOTE_CHARS), System.currentTimeMillis());
        places.add(created);
        setDirty();
        return created;
    }

    /** 只按当前维度的规范化全名删除,避免标签或模糊词误删另一处地点。 */
    public boolean forget(String query, ResourceKey<Level> here) {
        checkReadable();
        String wanted = normalize(cleanName(query));
        if (wanted.isEmpty()) {
            return false;
        }
        Place match = null;
        for (Place place : places) {
            if (place.dimension().equals(here) && normalize(place.name()).equals(wanted)) {
                if (match != null) {
                    return false;
                }
                match = place;
            }
        }
        if (match == null) {
            return false;
        }
        places.remove(match);
        setDirty();
        return true;
    }

    public int clear() {
        checkReadable();
        int n = places.size();
        if (n > 0) {
            places.clear();
            setDirty();
        }
        return n;
    }

    // ==================== 位置 ====================

    /**
     * "这里"是哪一格:<b>先看她眼睛盯着的那一格,再看脚下</b>。
     *
     * <p>只有这一条规则,命令与工具共用。指着箱子说"记住这个"是最自然的用法,
     * 而"站在旁边"是退路——空手站在旷野里记一个坐标也是合理的用法(农田、矿口)。
     */
    public static BlockPos aimPosition(Entity actor, Level level) {
        Vec3 eye = actor.getEyePosition();
        Vec3 end = eye.add(actor.getViewVector(1.0F).scale(AIM_REACH));
        BlockHitResult hit = level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, actor));
        if (hit.getType() != HitResult.Type.MISS) {
            return hit.getBlockPos();
        }
        return actor.blockPosition().below();
    }

    /** 那一格的方块 id(去命名空间留给显示层,这里给全名)。 */
    public static String blockIdAt(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return "";
        }
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
    }

    /** 优先解析当前维度的精确名与匹配；仅存在异维度匹配时明确拒绝，避免在主世界走向下界同坐标。 */
    public BlockPos resolve(String query, ResourceKey<Level> here) {
        checkReadable();
        String q = normalize(cleanName(query));
        if (q.isEmpty()) {
            throw new ApiError(ErrorKind.NOT_FOUND,
                    renderMiss(query, new Match(null, all())), null);
        }
        List<Place> local = new ArrayList<>();
        List<Place> others = new ArrayList<>();
        List<Place> localExact = new ArrayList<>();
        List<Place> otherExact = new ArrayList<>();
        for (Place p : places) {
            if (p.dimension().equals(here)) {
                local.add(p);
                if (normalize(p.name()).equals(q)) {
                    localExact.add(p);
                }
            } else {
                others.add(p);
                if (normalize(p.name()).equals(q)) {
                    otherExact.add(p);
                }
            }
        }
        if (localExact.size() == 1) {
            return localExact.get(0).pos();
        }
        if (localExact.size() > 1) {
            throw new ApiError(ErrorKind.NOT_FOUND,
                    renderMiss(query, new Match(null, List.copyOf(localExact))), null);
        }
        if (otherExact.size() == 1) {
            Place other = otherExact.get(0);
            throw new ApiError(ErrorKind.FAILED,
                    other.name() + " is in " + dimId(other.dimension()) + ", you are in " + dimId(here)
                            + ". Enter that dimension first.", null);
        }
        if (otherExact.size() > 1) {
            throw new ApiError(ErrorKind.FAILED,
                    query + " exists in other dimensions, not in " + dimId(here)
                            + ". Enter the target dimension first.", null);
        }
        Match localMatch = bestMatch(local, q);
        if (localMatch.found()) {
            return localMatch.place().pos();
        }
        if (!localMatch.candidates().isEmpty()) {
            throw new ApiError(ErrorKind.NOT_FOUND,
                    renderMiss(query, localMatch), null);
        }
        Match otherMatch = bestMatch(others, q);
        if (otherMatch.found()) {
            Place other = otherMatch.place();
            throw new ApiError(ErrorKind.FAILED,
                    other.name() + " is in " + dimId(other.dimension()) + ", you are in " + dimId(here)
                            + ". Enter that dimension first.", null);
        }
        throw new ApiError(ErrorKind.NOT_FOUND,
                renderMiss(query, otherMatch), null);
    }

    /** 只在没找到时给模型看可选的地点,不把整本地点簿带进每轮上下文。 */
    String renderMiss(String query, Match match) {
        checkReadable();
        if (places.isEmpty()) {
            return "The place book is empty. Aim at a block and call minecraft.remember_place first.";
        }
        boolean ambiguous = !match.candidates().isEmpty();
        StringBuilder out = new StringBuilder(ambiguous ? "Several places match " : "No place matches ");
        out.append(query).append(". Pick a unique name from the places and tags below.");
        for (Place p : ambiguous ? match.candidates() : places) {
            out.append('\n').append(p.line());
        }
        return out.toString();
    }

    private static List<String> cleanTags(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String t : raw) {
            String c = clip(t, MAX_TAG_CHARS);
            if (!c.isBlank()) {
                out.add(c);
            }
            if (out.size() >= MAX_TAGS) {
                break;
            }
        }
        return List.copyOf(out);
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.strip();
        return t.length() <= max ? t : t.substring(0, max);
    }

    /** 逗号/顿号/空格/分号分隔的词条串 → 列表。工具与命令共用。 */
    public static List<String> splitTags(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[,，、;；|/\\s]+")) {
            String t = part.strip();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    // ==================== 落盘 ====================

    @Override
    public CompoundTag save(CompoundTag tag) {
        checkReadable();
        var encoded = CODEC.encodeStart(NbtOps.INSTANCE, this);
        if (encoded.error().isPresent()) {
            throw new IllegalStateException("Could not encode numen_places data");
        }
        Tag t = encoded.result().orElseThrow(() -> new IllegalStateException("Could not encode numen_places data"));
        if (!(t instanceof CompoundTag c)) {
            throw new IllegalStateException("Could not encode numen_places data");
        }
        tag.merge(c);
        return tag;
    }

    private static boolean hasValidNbtTypes(CompoundTag tag) {
        if (tag.getTagType("places") != Tag.TAG_LIST) {
            return false;
        }
        Tag rawPlaces = tag.get("places");
        if (!(rawPlaces instanceof ListTag placesTag)) {
            return false;
        }
        if (!placesTag.isEmpty() && placesTag.getElementType() != Tag.TAG_COMPOUND) {
            return false;
        }
        for (int i = 0; i < placesTag.size(); i++) {
            if (!(placesTag.get(i) instanceof CompoundTag entry)) {
                return false;
            }
            if (entry.contains("tags")) {
                if (entry.getTagType("tags") != Tag.TAG_LIST) {
                    return false;
                }
                if (!(entry.get("tags") instanceof ListTag tagsTag)) {
                    return false;
                }
                if (!tagsTag.isEmpty() && tagsTag.getElementType() != Tag.TAG_STRING) {
                    return false;
                }
                for (int j = 0; j < tagsTag.size(); j++) {
                    if (tagsTag.get(j).getId() != Tag.TAG_STRING) {
                        return false;
                    }
                }
            }
            if (entry.contains("block") && entry.getTagType("block") != Tag.TAG_STRING) {
                return false;
            }
            if (entry.contains("note") && entry.getTagType("note") != Tag.TAG_STRING) {
                return false;
            }
            if (entry.contains("since") && !isIntegerTag(entry.getTagType("since"))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIntegerTag(byte type) {
        return type == Tag.TAG_BYTE || type == Tag.TAG_SHORT
                || type == Tag.TAG_INT || type == Tag.TAG_LONG;
    }

    // 包内可见:持久化是这个类的全部价值,得让单测够得着。
    static PlaceBook load(CompoundTag tag) {
        if (tag.isEmpty()) {
            return new PlaceBook();
        }
        if (!hasValidNbtTypes(tag)) {
            Constants.LOG.error("[numen-place] Could not decode numen_places data: unexpected NBT field type");
            return unreadableBook();
        }
        var parsed = CODEC.parse(NbtOps.INSTANCE, tag);
        if (parsed.error().isPresent()) {
            Constants.LOG.error("[numen-place] Could not decode numen_places data");
            return unreadableBook();
        }
        return parsed.result().orElseGet(() -> {
            Constants.LOG.error("[numen-place] Could not decode numen_places data: empty result");
            return unreadableBook();
        });
    }

    /** 名字里去掉首尾引号与多余空白——主人常带着引号说"叫『家里』"。 */
    public static String cleanName(String raw) {
        if (raw == null) {
            return "";
        }
        String t = raw.strip();
        while (t.length() >= 2 && isQuote(t.charAt(0)) && isQuote(t.charAt(t.length() - 1))) {
            t = t.substring(1, t.length() - 1).strip();
        }
        return t;
    }

    private static boolean isQuote(char c) {
        return c == '"' || c == '\'' || c == '「' || c == '」' || c == '『' || c == '』'
                || c == '“' || c == '”' || c == '‘' || c == '’';
    }

    /** 维度 id 的短名(全部小写比较用)。 */
    public static String dimId(ResourceKey<Level> dim) {
        return dim == null ? "?" : dim.location().toString().toLowerCase(Locale.ROOT);
    }
}
