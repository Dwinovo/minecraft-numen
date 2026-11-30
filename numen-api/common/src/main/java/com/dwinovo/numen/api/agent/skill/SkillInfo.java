package com.dwinovo.numen.api.agent.skill;

import java.nio.file.Path;

/**
 * Immutable descriptor of a single loaded skill. Parsed from the text of a
 * {@code SKILL.md} the skill library holds in memory; produced by {@link SkillRegistry#read}.
 *
 * @param name        slug from the {@code name:} frontmatter key. Used both
 *                    as the lookup key in the registry and as the argument
 *                    the LLM passes to the {@code skill} tool.
 * @param description short blurb from the {@code description:} frontmatter
 *                    key, surfaced in the system prompt's skill list
 *                    list. May be {@code null} — descriptionless skills are
 *                    deliberately hidden from the listing (matching opencode
 *                    behaviour), so the model never picks them blindly.
 * @param content     markdown body (everything after the closing {@code ---}).
 *                    Injected verbatim into the conversation when the model
 *                    loads the skill.
 * @param location    absolute path to the {@code SKILL.md} file on disk; its
 *                    directory is where the skill's supporting files are read from.
 */
public record SkillInfo(String name, String description, String content, Path location) {}
