package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Shipped;
import com.dwinovo.numen.api.library.Switches;
import com.dwinovo.numen.api.platform.TestPlatform;
import com.dwinovo.numen.api.plugin.ClientMods;
import com.dwinovo.numen.api.plugin.TargetMod;
import com.dwinovo.numen.api.store.Io;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 随模组与插件带来的技能和人设一样,客户端起来时同步进主人的库;目标模组只在客户端的联动,这台没装它的目标模组就不同步进来,
 * 装上了再起来就进来,卸了再起来又退出去(和"来源卸载了"同一回事)。
 */
class ClientMachineLibrariesTest {

    @TempDir
    Path dir;

    private final List<Handle> bundles = new ArrayList<>();

    @AfterEach
    void unbundle() {
        bundles.forEach(Handle::close);
        TestPlatform.INSTALLED.clear();
    }

    /** 一个来源的 {@code numen/} 目录,带一份技能。 */
    private void ships(String source, String skill) throws IOException {
        Path root = dir.resolve("jar-" + source);
        Path at = Files.createDirectories(root.resolve(SkillRegistry.KIND.dir()).resolve(source).resolve(skill));
        Files.writeString(at.resolve(SkillRegistry.SKILL_FILENAME), "---\nname: " + skill + "\ndescription: d\n---\n\n# " + skill + "\n");
        Shipped.bundle(source, root).ifPresent(bundles::add);
    }

    private List<EntryId> skillsAfterStart() {
        Home library = new Home(dir.resolve("library"), Io.direct(e -> {
            throw e;
        }));
        return ClientMachine.libraries(library, Switches.inMemory()).library(SkillRegistry.KIND).entries().stream()
                .map(e -> e.id()).toList();
    }

    @Test
    void shippedSkillsLandInTheOwnersLibraryUnlessTheirTargetModIsMissingHere() throws IOException {
        ClientMods.declare("gt_pad", TargetMod.anyVersion("gt_pad_mod"));
        ships("gt_sync", "masonry");
        ships("gt_pad", "padwork");

        assertEquals(List.of(new EntryId("gt_sync", "masonry")), skillsAfterStart(),
                "the client-only integration's target mod is not installed here: its skill does not come in");

        TestPlatform.INSTALLED.add("gt_pad_mod");
        assertEquals(List.of(new EntryId("gt_pad", "padwork"), new EntryId("gt_sync", "masonry")), skillsAfterStart());

        TestPlatform.INSTALLED.clear();
        assertEquals(List.of(new EntryId("gt_sync", "masonry")), skillsAfterStart(),
                "the target mod is gone again: the untouched skill goes with it");
    }
}
