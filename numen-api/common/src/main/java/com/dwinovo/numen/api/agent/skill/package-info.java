/**
 * <strong>Public API:</strong> {@link SkillRegistry} — one companion's skills: the entries of her owner's skill
 * library she has mounted (a mod ships skills in the {@code numen/skills/} folder it hands to
 * {@code NumenApi#bundleContent}; they are read straight from its jar, and the owner's own skills
 * cover them) — and {@link SkillInfo},
 * the read surface the {@code skill} tool consumes.
 *
 * <p>The frontmatter of {@code SKILL.md} is parsed by {@code com.dwinovo.numen.api.library.FrontMatter}.
 */
package com.dwinovo.numen.api.agent.skill;
