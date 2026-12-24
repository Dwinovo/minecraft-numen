package com.dwinovo.numen.api.plugin;

import com.dwinovo.numen.api.owner.Presence;
import com.dwinovo.numen.api.platform.TestPlatform;
import com.dwinovo.numen.api.sdk.ApiDocs;
import com.dwinovo.numen.api.sdk.ApiRegistry;
import com.dwinovo.numen.api.sdk.ApiSearch;
import com.dwinovo.numen.api.sdk.ClientCall;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.SdkFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 目标模组只在客户端的联动:模型的 API 清单与帮助里有没有它,只看主人的客户端报到时报了什么({@code Presence}),
 * 一位主人报到齐之前、没报、下线之后都没有;别的名字空间不受影响。它带的技能同步不同步进主人的库,见 {@code ClientMachineLibrariesTest}。
 */
class ClientModsTest {

    private static final UUID HER = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final String NAMESPACE = "gtcm";

    /** 一个只在客户端的联动的一组函数。 */
    public static final class Pad {

        private Pad() {}

        @Fn("Read the pad.")
        @Example("gtcm.pad.read()")
        public static String read(ClientCall call) {
            return "";
        }
    }

    @BeforeAll
    static void install() throws ClassNotFoundException {
        Class.forName(SdkFixture.class.getName());   // 夹具的初始化:引擎自己的几组登记好、模块库接好
        ApiRegistry.registerLibrary(NAMESPACE, "pad", "The pad of a client-only mod.", Pad.class);
        ClientMods.declare(NAMESPACE, TargetMod.anyVersion("gt_pad_mod"));
        ClientMods.bindOwners(companion -> OWNER);
    }

    @AfterEach
    void ownerLeaves() {
        Presence.left(OWNER);
    }

    private static boolean listed() {
        return ApiDocs.namespaces(HER).contains(NAMESPACE);
    }

    @Test
    void anOwnerWhoHasNotReportedSeesNeitherTheGroupNorItsHelp() {
        assertFalse(listed());
        assertTrue(ApiSearch.search("select:gtcm.pad,gtcm.pad.read," + NAMESPACE, 0, HER).startsWith("No match"),
                "the group, its function and the namespace are not found for an owner who has not reported");
    }

    @Test
    void aVersionWithoutTheCapabilitiesIsNotYetAClientAndNothingIsListed() {
        assertTrue(Presence.reported(OWNER, Presence.PROTOCOL));
        assertFalse(Presence.hasClient(OWNER));
        assertFalse(listed());
    }

    @Test
    void anOwnerWhoseClientProvidesItSeesTheGroupAndItsHelp() {
        Presence.reported(OWNER, Presence.PROTOCOL);
        assertTrue(Presence.ready(OWNER, Set.of(NAMESPACE)));
        assertTrue(Presence.hasClient(OWNER) && listed());
        assertTrue(ApiSearch.search("select:gtcm.pad.read", 0, HER).contains("function gtcm.pad.read("));
    }

    @Test
    void aClientThatDoesNotProvideItIsStillAClientButTheGroupStaysOut() {
        Presence.reported(OWNER, Presence.PROTOCOL);
        assertTrue(Presence.ready(OWNER, Set.of()));
        assertTrue(Presence.hasClient(OWNER));
        assertFalse(listed());
        assertTrue(ClientMods.offered(HER, "numen"), "a namespace that is not client-only is always offered");
    }

    @Test
    void theCapabilitiesAloneOrFromAnotherVersionDoNotMakeAClient() {
        assertFalse(Presence.ready(OWNER, Set.of(NAMESPACE)), "capabilities without a reported version");
        assertFalse(Presence.reported(OWNER, Presence.PROTOCOL + 1));
        assertFalse(Presence.ready(OWNER, Set.of(NAMESPACE)));
        assertFalse(Presence.hasClient(OWNER) || listed());
    }

    /** 客户端报到时只报接得上的:没装的、装了但不够新的都不报。 */
    @Test
    void aClientReportsOnlyTargetsThatAreInstalledAndNewEnough() {
        ClientMods.declare("gtcm_old", new TargetMod("gt_old_mod", String.valueOf(TestPlatform.VERSION + 1)));
        ClientMods.declare("gtcm_fits", new TargetMod("gt_fits_mod", String.valueOf(TestPlatform.VERSION)));
        assertFalse(ClientMods.provided().contains("gtcm_fits"), "not installed yet");
        TestPlatform.INSTALLED.addAll(Set.of("gt_old_mod", "gt_fits_mod"));
        try {
            assertTrue(ClientMods.provided().contains("gtcm_fits"));
            assertFalse(ClientMods.provided().contains("gtcm_old"));
            assertFalse(ClientMods.present("gtcm_old"), "its skills stay out of the owner's library too");
        } finally {
            TestPlatform.INSTALLED.clear();
        }
    }

    @Test
    void whenTheOwnerLeavesTheyAreGoneAgain() {
        Presence.reported(OWNER, Presence.PROTOCOL);
        Presence.ready(OWNER, Set.of(NAMESPACE));
        Presence.left(OWNER);
        assertFalse(Presence.hasClient(OWNER) || listed());
    }
}
