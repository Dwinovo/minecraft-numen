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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 一只同伴的技能。技能是 markdown 目录,她按需用 {@code skill} 工具装进来:把"怎么做某件事"的长篇说明从系统提示挪到工具调用的
 * 对话里,只在相关时才出现。
 *
 * <h2>库里的条目中她挂着的那些</h2>
 * 技能都在主人客户端上的库里({@link #KIND},每条一个目录:{@code skills/<命名空间>/<技能>/SKILL.md} 加它指着的其余文件);随模组与插件
 * 发布的,客户端起来时同步进这个库({@code Shipped#sync})。她身上只有一张名单(她的绑定里挂着的 id),这里是名单上、库里也有的那些——
 * 挂着却在库里找不到的(删了、换了电脑)不列。同名({@code name:} 相同)时主人自己的({@link EntryId#MINE})优先。系统提示的清单、
 * {@code skill} 工具、斜杠命令读的都是这一份。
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
 * <p>线程:读任何线程。技能从库的内存表里解析出来,库变了(复制、重扫)或她的名单变了,下一次读自动重新解析;手改磁盘上的文件要重扫。
 */
public final class SkillRegistry {

    /** 每个技能目录里必须有的文件。 */
    public static final String SKILL_FILENAME = "SKILL.md";

    /** 技能这种库:一条一个目录,里面有 {@value #SKILL_FILENAME}。 */
    public static final LibraryKind KIND = LibraryKind.directories("skills", SKILL_FILENAME);

    private final Library library;
    private final Supplier<List<EntryId>> mounted;

    private long parsedAt = -1;
    private List<EntryId> parsedFor = List.of();
    private Map<String, SkillInfo> skills = Map.of();

    private SkillRegistry(Library library, Supplier<List<EntryId>> mounted) {
        this.library = library;
        this.mounted = mounted;
    }

    /**
     * 一只同伴的技能。
     *
     * @param library 主人的技能库
     * @param mounted 她挂着的那几条的 id,每次读现问
     */
    public static SkillRegistry of(Library library, Supplier<List<EntryId>> mounted) {
        return new SkillRegistry(library, mounted);
    }

    /** 库或她的名单变了就重新解析;解析不了的一条记一笔并跳过。 */
    private synchronized Map<String, SkillInfo> skills() {
        long now = library.version();
        List<EntryId> hers = mounted.get();
        if (now != parsedAt || !hers.equals(parsedFor)) {
            Map<String, SkillInfo> next = new LinkedHashMap<>();
            Map<String, EntryId> from = new LinkedHashMap<>();
            for (Library.Entry entry : library.entries()) {
                if (!hers.contains(entry.id())) {
                    continue;
                }
                SkillInfo info = read(entry.path());
                if (info != null && (!next.containsKey(info.name()) || EntryId.MINE.equals(entry.id().namespace())
                        && !EntryId.MINE.equals(from.get(info.name()).namespace()))) {
                    next.put(info.name(), info);
                    from.put(info.name(), entry.id());
                }
            }
            skills = next;
            parsedAt = now;
            parsedFor = List.copyOf(hers);
        }
        return skills;
    }

    /** 她用得了的这一个技能,连正文;"能不能用"问这里。 */
    public Optional<SkillInfo> get(String name) {
        return Optional.ofNullable(skills().get(name));
    }

    /**
     * 她能列出来的技能:有描述的(模型对一份什么都不知道的技能挑不出来,同 opencode)。系统提示里的技能表、点错名字时列出的"有哪些"、
     * 斜杠命令都是这一份。
     */
    public List<SkillInfo> available() {
        return skills().values().stream()
                .filter(info -> info.description() != null && !info.description().isBlank())
                .toList();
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
     * @throws IllegalArgumentException 技能不在她身上、路径越界、文件缺失或超限
     */
    public String readSupportFile(String skillName, String relPath) {
        SkillInfo skill = skills().get(skillName);
        if (skill == null) {
            throw new IllegalArgumentException("unknown skill: " + skillName);
        }
        return SkillFiles.read(skill.location().getParent(), skillName, relPath);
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
