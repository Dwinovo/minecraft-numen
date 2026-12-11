/**
 * <strong>Public API:</strong> {@link SkillRegistry} — one companion's skills: the entries of her owner's skill
 * library she has mounted (a mod ships skills in the {@code numen/skills/} folder it hands to
 * {@code NumenApi#bundleContent}; they are synced into the owner's library) — and {@link SkillInfo},
 * the read surface the {@code skill} tool consumes.
 *
 * <p>The frontmatter of {@code SKILL.md} is parsed by {@code com.dwinovo.numen.api.library.FrontMatter}.
 */
package com.dwinovo.numen.api.agent.skill;
