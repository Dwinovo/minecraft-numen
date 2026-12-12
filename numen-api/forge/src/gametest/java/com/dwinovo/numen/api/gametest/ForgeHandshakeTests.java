package com.dwinovo.numen.api.gametest;

import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import net.minecraftforge.network.NetworkRegistry;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 客户端必装,由 Forge 的频道协商问。连上来的客户端没有我们的频道(没装我们的客户端、原版客户端)就被拒绝,装着的进得来。
 * Forge 在登录阶段对"不是 Forge 的客户端"问的是 {@link NetworkRegistry#acceptsVanillaClientConnections()},对 Forge 客户端按它报上来的
 * 频道表问 {@link NetworkRegistry#validateChannels}——这里对着本进程里登记的全部频道原样问一遍。
 *
 * <p>用例经生成器交出:这样测试名与模板名与套件里的用例同一个写法({@code numen:floor16}),不经 Forge 按类给模板加的前缀。
 */
public final class ForgeHandshakeTests {

    private static final ResourceLocation CHANNEL = new ResourceLocation("numen", "main");

    private ForgeHandshakeTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> tests() {
        return List.of(
                new TestFunction("numen_client_required",
                        "numen_gametest.forgehandshaketests.a_client_without_numen_is_refused_by_the_negotiation",
                        "numen:floor16", Rotation.NONE, 100, 0, true, 1, 1, helper -> {
                            helper.assertFalse(NetworkRegistry.acceptsVanillaClientConnections(),
                                    "a vanilla client would be let in by every registered channel");
                            var mismatch = NetworkRegistry.validateChannels(Map.of(), true);
                            helper.assertTrue(mismatch != null && mismatch.missing().contains(CHANNEL),
                                    "a Forge client without our channel was not refused for it: " + mismatch);
                            helper.succeed();
                        }),
                new TestFunction("numen_client_required",
                        "numen_gametest.forgehandshaketests.a_client_with_numen_is_let_in",
                        "numen:floor16", Rotation.NONE, 100, 0, true, 1, 1, helper -> {
                            var mismatch = NetworkRegistry.validateChannels(Map.of(CHANNEL, 1), true);
                            helper.assertTrue(mismatch == null
                                            || (!mismatch.missing().contains(CHANNEL) && !mismatch.mismatched().containsKey(CHANNEL)),
                                    "a client with our channel was refused for it: " + mismatch);
                            helper.succeed();
                        }));
    }
}
