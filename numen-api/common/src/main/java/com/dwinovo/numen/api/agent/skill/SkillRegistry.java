package com.dwinovo.numen.api.agent.skill;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.prompt.NumenPrompts;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.FrontMatter;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * 一位玩家的技能。技能是 markdown 目录,她按需用 {@code skill} 工具装进来:把"怎么做某件事"的长篇说明从系统提示挪到工具调用的
 * 对话里,只在相关时才出现。
 *
 * <h2>一处来源</h2>
 * 技能都在主人客户端上的库里({@link #KIND},每条一个目录:{@code skills/<命名空间>/<技能>/SKILL.md} 加它指着的其余文件);随模组与插件
 * 发布的,客户端起来时同步进这个库({@code Shipped#sync})。玩家可以关掉某条,开关记在他自己的偏好里({@code Library#setEnabled})。
 * 系统提示的清单、{@code skill} 工具、斜杠命令读的都是这一份。
 *
 * <h2>目录里的样子</h2>
 * {@code SKILL.md} 必须有,它的 {@code name:}/{@code description:} 开头是模型看到的东西;目录里可以带正文指着的其他材料。
 * 目录名只是版面,技能的名字是 {@code name:} 这一项。
 * <pre>
 * &lt;名字空间&gt;/&lt;技能&gt;/
 *   SKILL.md       (必须——YAML 开头加 markdown 正文)
 *   references/    (可选)
 * </pre>
 *
 * <h2>送进系统提示的清单</h2>
 * {@link #formatList()} 每轮生成一块 Markdown:一句引导语,接着一个技能一行 {@code - 名字: 说明}。
 *
 * <p>线程:读任何线程。她自己的技能从库的内存表里解析出来,库变了(复制、重扫)下一次读自动重新解析;手改磁盘上的文件要重扫。
 */
public final class SkillRegistry {

    /** 每个技能目录里必须有的文件。 */
    public static final String SKILL_FILENAME = "SKILL.md";

    /** 技能这种库:一条一个目录,里面有 {@value #SKILL_FILENAME}。 */
    public static final LibraryKind KIND = LibraryKind.directories("skills", SKILL_FILENAME);

    private final Library library;

    private long parsedAt = -1;
    private Map<String, Parsed> skills = Map.of();

    /** 一个技能连同它在库里的 id。 */
    private record Parsed(SkillInfo info, EntryId id) {}

    private SkillRegistry(Library library) {
        this.library = library;
    }

    /** 主人技能库里的技能。 */
    public static SkillRegistry at(Library library) {
        return new SkillRegistry(library);
    }

    /** 库变了就重新解析;解析不了的一条记一笔并跳过。同名时主人自己的({@link EntryId#MINE})优先。 */
    private synchronized Map<String, Parsed> skills() {
        long now = library.version();
        if (now != parsedAt) {
            Map<String, Parsed> next = new LinkedHashMap<>();
            for (Library.Entry entry : library.entries()) {
                SkillInfo info = read(entry.path());
                if (info != null && (!next.containsKey(info.name()) || EntryId.MINE.equals(entry.id().namespace()))) {
                    next.put(info.name(), new Parsed(info, entry.id()));
                }
            }
            skills = next;
            parsedAt = now;
        }
        return skills;
    }

    /** 已知的技能,不论开关:"有没有这个技能"问这里。 */
    public Optional<SkillInfo> find(String name) {
        Parsed parsed = skills().get(name);
        return Optional.ofNullable(parsed == null ? null : parsed.info());
    }

    /** 开着的技能:对 skill 工具与技能命令,关掉的技能不可见。"能不能用"问这里。 */
    public Optional<SkillInfo> get(String name) {
        Parsed parsed = skills().get(name);
        return parsed == null || !library.enabled(parsed.id()) ? Optional.empty() : Optional.of(parsed.info());
    }

    /** 开着的技能,连正文。没有这一份或被关着,答复是 {@link IllegalArgumentException}。 */
    public CompletableFuture<SkillInfo> read(String name) {
        Parsed parsed = skills().get(name);
        if (parsed == null || !library.enabled(parsed.id())) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("unknown skill: " + name));
        }
        return CompletableFuture.completedFuture(parsed.info());
    }

    /** 所有已知的技能,含关掉的。 */
    public Collection<SkillInfo> all() {
        return skills().values().stream().map(Parsed::info).toList();
    }

    /**
     * 她能用的技能:有描述的(模型对一份什么都不知道的技能挑不出来,同 opencode),玩家没关掉的。系统提示的
     * 系统提示里的技能表与点错名字时列出的"有哪些"都是这一份。
     */
    public List<SkillInfo> available() {
        return skills().values().stream()
                .filter(p -> p.info().description() != null && !p.info().description().isBlank())
                .filter(p -> library.enabled(p.id()))
                .map(Parsed::info)
                .toList();
    }

    public int size() {
        return skills().size();
    }

    /** 这个技能是不是被玩家关着。 */
    public boolean isDisabled(String name) {
        Parsed parsed = skills().get(name);
        return parsed != null && !library.enabled(parsed.id());
    }

    /**
     * 追加进系统提示的技能表:一句引导语,空一行,一个技能一行 {@code - 名字: 说明}(说明里的换行压成空格)。没有带描述的技能时返回空串,
     * 调用方可以无条件追加。
     */
    public String formatList() {
        List<SkillInfo> described = available();
        if (described.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(256);
        sb.append(NumenPrompts.SKILLS_INTRO).append("\n\n");
        for (SkillInfo s : described) {
            sb.append("- ").append(s.name()).append(": ").append(s.description().replaceAll("\\s+", " ").strip())
                    .append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /**
     * 三级披露:读取技能目录内的一个附属文件(SKILL.md 正文以相对路径引用,模型按需拉取)。
     *
     * @return 文件文本;技能不存在、路径越界、文件缺失或超限时答复是 IllegalArgumentException
     */
    public CompletableFuture<String> readSupportFile(String skillName, String relPath) {
        Parsed parsed = skills().get(skillName);
        if (parsed == null || !library.enabled(parsed.id())) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("unknown skill: " + skillName));
        }
        try {
            return CompletableFuture.completedFuture(
                    SkillFiles.read(parsed.info().location().getParent(), skillName, relPath));
        } catch (IllegalArgumentException refused) {
            return CompletableFuture.failedFuture(refused);
        }
    }

    /** 读一个技能目录的 {@code SKILL.md};读不了或没有 {@code name:} 记一笔并返回 {@code null}。 */
    public static SkillInfo read(Path skillDir) {
        Path file = skillDir.resolve(SKILL_FILENAME);
        try {
            SkillInfo info = parse(Files.readString(file, StandardCharsets.UTF_8), file.toAbsolutePath());
            if (info == null) {
                Constants.LOG.warn("[numen-skill] {} missing required 'name:' frontmatter; skipping", file);
            }
            return info;
        } catch (IOException | RuntimeException ex) {
            Constants.LOG.warn("[numen-skill] failed to parse {}: {}", file, ex.toString());
            return null;
        }
    }

    /**
     * 把 {@code SKILL.md} 的文字解析成 {@link SkillInfo};没有 {@code name:} 就是 {@code null}。
     */
    private static SkillInfo parse(String raw, Path location) {
        FrontMatter.Parsed parsed = FrontMatter.parse(raw);
        String name = parsed.frontmatter().get("name");
        if (name == null || name.isBlank()) return null;
        String description = parsed.frontmatter().get("description");
        if (description != null && description.isBlank()) description = null;
        return new SkillInfo(name.trim(), description, parsed.content(), location);
    }
}
