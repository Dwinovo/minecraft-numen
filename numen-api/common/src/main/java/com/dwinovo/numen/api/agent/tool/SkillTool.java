package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.skill.SkillInfo;
import com.dwinovo.numen.api.agent.skill.SkillInjection;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 装技能的工具,照 Claude Code 的 Skill 工具:她在系统提示里看到一份技能表合用,调它,技能正文就是这次
 * 调用的结果。技能表是她挂着的那一份({@link SkillRegistry#of}),工具当场答;外接大脑(MCP)调的是同一个工具。
 *
 * <p>正文成型交给 {@link SkillInjection},和主人打斜杠命令进上下文的是同一个样子。技能与附属文件是文件,按输出预算一页一页给
 * ({@link Listing}),和 pi、Claude Code 读文件一样。
 */
public final class SkillTool implements NumenTool {

    /** 工具名;技能表的引导语({@link SkillRegistry#formatList})写着它。 */
    public static final String NAME = "Skill";


    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        // 照 Claude Code 的 Skill 工具写:动词起头,说清什么时候用、结果是什么
        return "Reads a skill — reference knowledge on one topic: how the game or a mod works, its numbers and ids — "
                + "and returns its text as this call's result.\n"
                + "- The system prompt lists each skill and what it covers. When a skill fits what you are about to "
                + "do, read it before you start.\n"
                + "- A read skill is a <skill_content name=\"…\"> block in the conversation, whether this tool or "
                + "your owner's slash command put it there; while it is in the conversation, it is there to look up.\n"
                + "- A skill's text may name a supporting file by relative path; load that with file when the text "
                + "sends you there.\n"
                + "- A long text comes a page at a time; its last line says which page to ask for next.";
    }

    @Override
    public ToolHints hints() {
        return ToolHints.reads("Read skill");
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return Schema.object()
                .string("skill", "The skill's name, as the system prompt lists it.")
                .optionalString("file", "Relative path of a supporting file the skill's text names, e.g. "
                        + "references/baroque.md. Omit to load the skill's own text.")
                .optionalInteger("page", "Which page of a long text. Omit for the first.", 1, 99)
                .build();
    }

    /** 读的是哪个技能(与附属文件)。 */
    @Override
    public String summary(JsonObject args) {
        String name = text(args, "skill");
        String file = text(args, "file");
        return name == null ? "" : file == null ? name : name + " " + file;
    }

    @Override
    public void invoke(ToolCall call) {
        SkillRegistry registry = call.ctx().skills();
        JsonObject args;
        try {
            args = call.args();
        } catch (IllegalArgumentException bad) {
            call.complete(ToolOutcome.failure(bad.getMessage()));
            return;
        }
        String name = text(args, "skill");
        if (name == null) {
            call.complete(ToolOutcome.failure("argument 'skill' is missing: the skill's name"));
            return;
        }
        String file = text(args, "file");
        String shown;
        if (registry.get(name).isEmpty()) {
            String known = registry.available().stream().map(SkillInfo::name).collect(Collectors.joining(", "));
            call.complete(ToolOutcome.failure("unknown skill: " + name + "; the skills are: "
                    + (known.isEmpty() ? "(none available)" : known)));
            return;
        } else if (file != null) {
            try {
                shown = SkillInjection.supportFile(name, file, registry.readSupportFile(name, file));
            } catch (IllegalArgumentException refused) {
                call.complete(ToolOutcome.failure(refused.getMessage()));
                return;
            }
        } else {
            shown = SkillInjection.body(registry.get(name).get(), null);
        }
        JsonElement page = args.get("page");
        int wanted = page == null || page.isJsonNull() ? 1 : page.getAsInt();
        call.complete(new Listing(List.of(shown.split("\n", -1))).page(wanted));
    }

    private static String text(JsonObject args, String key) {
        JsonElement value = args.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
