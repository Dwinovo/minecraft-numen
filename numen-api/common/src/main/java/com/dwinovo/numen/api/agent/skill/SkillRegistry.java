package com.dwinovo.numen.api.agent.skill;

import com.dwinovo.numen.api.agent.prompt.NumenPrompts;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.FrontMatter;
import com.dwinovo.numen.api.library.Library;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.library.NotLoaded;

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
 * 技能是主人客户端上的一种库({@link #KIND},每条一个目录:{@code skills/<名字>/SKILL.md} 加它指着的其余文件):随模组与插件发布的直接从
 * 各自的 jar 里读,主人自己的在他的库目录里。她身上只有一张名单(她的绑定里挂着的 id),这里是名单上、库里也加载了的那些——挂着却在库里
 * 找不到的(删了、换了电脑、没加载)不列。哪一条加载由库在整个库上定一次({@link Library}):技能按 {@code name:} 认重名,缺 {@code name:}
 * 或 {@code description:} 的不加载({@link #check})。
 *
 * <p>她叫一个技能用全名({@link Library.Entry#fullName}):主人自己的就是 {@code name:} 那一项,插件带来的前面写着插件
 * ({@code minecraft:the-end}),所以一个名字只指一条。系统提示的清单、{@code skill} 工具、斜杠命令读的都是这一份。
 *
 * <h2>目录里的样子</h2>
 * {@code SKILL.md} 必须有,它的 {@code name:}/{@code description:} 开头是模型看到的东西;目录里可以带正文指着的其他材料。
 * 目录名只是版面,技能叫什么看 {@code name:} 这一项。
 * <pre>
 * &lt;名字&gt;/
 *   SKILL.md       (必须——YAML 开头加 markdown 正文)
 *   references/    (可选)
 * </pre>
 *
 * <h2>送进系统提示的清单</h2>
 * {@link #formatList()} 每轮生成一块 Markdown:一句引导语,接着一个技能一行 {@code - 名字: 说明}。
 *
 * <p>线程:读任何线程。技能从库的内存表里解析出来({@code SKILL.md} 的正文扫的时候已经读进内存),不碰盘;库变了(复制、重扫)或她的名单变了,
 * 下一次读自动重新解析;手改磁盘上的文件要重扫。附属文件用到时才读。
 */
public final class SkillRegistry {

    /** 每个技能目录里必须有的文件。 */
    public static final String SKILL_FILENAME = "SKILL.md";

    /** 技能这种库:一条一个目录,里面有 {@value #SKILL_FILENAME}。 */
    public static final LibraryKind KIND = LibraryKind.directories("skills", SKILL_FILENAME, SkillRegistry::check);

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

    /** 库或她的名单变了就重新解析。 */
    private synchronized Map<String, SkillInfo> skills() {
        long now = library.version();
        List<EntryId> hers = mounted.get();
        if (now != parsedAt || !hers.equals(parsedFor)) {
            Map<String, SkillInfo> next = new LinkedHashMap<>();
            for (Library.Entry entry : library.entries()) {
                if (hers.contains(entry.id())) {
                    SkillInfo info = read(entry);
                    next.put(info.name(), info);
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

    /** 她的全部技能:系统提示里的技能表、点错名字时列出的"有哪些"、斜杠命令都是这一份。 */
    public List<SkillInfo> available() {
        return List.copyOf(skills().values());
    }

    /**
     * 追加进系统提示的技能表:一句引导语,空一行,一个技能一行 {@code - 名字: 说明}(说明里的换行压成空格)。她没有技能时返回空串,
     * 调用方可以无条件追加。
     */
    public String formatList() {
        List<SkillInfo> hers = available();
        if (hers.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(256);
        sb.append(NumenPrompts.SKILLS_INTRO).append("\n\n");
        for (SkillInfo s : hers) {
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

    /** 技能库里加载了的一条的 {@code SKILL.md}:正文是扫的时候读进内存的那一份,这里不碰盘。 */
    public static SkillInfo read(Library.Entry entry) {
        FrontMatter.Parsed parsed = FrontMatter.parse(entry.text());
        return new SkillInfo(entry.fullName(), parsed.frontmatter().get("description"),
                parsed.content(), entry.path().resolve(SKILL_FILENAME).toAbsolutePath());
    }

    /** 一个技能叫 {@code name:} 这个名字;{@code name:} 与 {@code description:} 缺一样就用不了(模型对一份什么都不知道的技能挑不出来)。 */
    private static LibraryKind.Called check(EntryId id, String text) {
        Map<String, String> fields = FrontMatter.parse(text).frontmatter();
        String name = fields.get("name");
        if (name == null || name.isBlank()) {
            return new LibraryKind.Called(id.name(), NotLoaded.Reason.NO_NAME);
        }
        String description = fields.get("description");
        return new LibraryKind.Called(name.strip(),
                description == null || description.isBlank() ? NotLoaded.Reason.NO_DESCRIPTION : null);
    }
}
