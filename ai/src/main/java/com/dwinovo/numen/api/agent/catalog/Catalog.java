package com.dwinovo.numen.api.agent.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 型号目录:有哪些厂家、各有哪些型号。数据只有一份——随包带的 models.dev 快照({@link BundledSnapshot}),
 * 游戏运行时不联网更新它;玩家在档案里手填的值不在这里,它们盖在目录的结果之上({@code EndpointResolver})。
 */
public final class Catalog {

    private final Map<String, ProviderInfo> providers;

    /** @param providers 厂家 id → 厂家,保持给定的顺序 */
    public Catalog(Map<String, ProviderInfo> providers) {
        this.providers = providers;
    }

    /** 随包快照的目录。 */
    public static Catalog bundled() {
        return new Catalog(BundledSnapshot.providers());
    }

    /** 全部厂家,顺序同快照。 */
    public List<ProviderInfo> providers() {
        return List.copyOf(providers.values());
    }

    /** 某个厂家;目录里没有给 {@code null}。 */
    public ProviderInfo provider(String id) {
        return providers.get(id);
    }

    /** 某个厂家的某个型号;查不到给 {@code null}(自定义型号就是这样)。 */
    public ModelInfo model(String providerId, String modelId) {
        ProviderInfo p = providers.get(providerId);
        return p == null ? null : p.model(modelId);
    }

    /** 界面先列出的常用厂家,按 {@link VendorDefaults#POPULAR} 的顺序;目录里没有的略过。 */
    public List<ProviderInfo> popular() {
        List<ProviderInfo> out = new ArrayList<>();
        for (String id : VendorDefaults.POPULAR) {
            ProviderInfo p = provider(id);
            if (p != null) out.add(p);
        }
        return out;
    }
}
