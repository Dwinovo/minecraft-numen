package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IPlatformHelper;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 单测里的加载器:装了哪些模组由用例自己放进 {@link #INSTALLED};别的问题这里答不了。 */
public final class TestPlatform implements IPlatformHelper {

    /** 此刻"装着"的模组 id。 */
    public static final Set<String> INSTALLED = ConcurrentHashMap.newKeySet();

    @Override
    public String getPlatformName() {
        return "test";
    }

    @Override
    public Path getConfigDir() {
        throw new UnsupportedOperationException("unit tests have no game directory");
    }

    @Override
    public boolean isModLoaded(String modId) {
        return INSTALLED.contains(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return true;
    }

    @Override
    public List<String> modIds() {
        return List.copyOf(INSTALLED);
    }

    @Override
    public String modVersion(String modId) {
        return INSTALLED.contains(modId) ? "0" : null;
    }

    @Override
    public String modName(String modId) {
        return INSTALLED.contains(modId) ? modId : null;
    }

    @Override
    public List<String> modAuthors(String modId) {
        return List.of();
    }

    @Override
    public Path modResource(String modId, String path) {
        return null;
    }
}
