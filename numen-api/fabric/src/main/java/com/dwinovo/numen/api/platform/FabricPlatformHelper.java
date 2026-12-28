package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IPlatformHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

public class FabricPlatformHelper implements IPlatformHelper {

    @Override
    public String getPlatformName() {
        return "Fabric";
    }

    @Override
    public java.nio.file.Path getConfigDir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    @Override
    public boolean isModLoaded(String modId) {

        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public boolean isDevelopmentEnvironment() {

        return FabricLoader.getInstance().isDevelopmentEnvironment();
    }

    @Override
    public String modVersion(String modId) {
        return FabricLoader.getInstance().getModContainer(modId)
                .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse(null);
    }

    @Override
    public boolean modAtLeast(String modId, String version) {
        VersionPredicate wanted;
        try {
            wanted = VersionPredicate.parse(">=" + version);
        } catch (VersionParsingException e) {
            throw new IllegalArgumentException("not a version Fabric can compare: " + version, e);
        }
        return FabricLoader.getInstance().getModContainer(modId)
                .map(mod -> wanted.test(mod.getMetadata().getVersion())).orElse(false);
    }

    @Override
    public String modName(String modId) {
        return FabricLoader.getInstance().getModContainer(modId).map(mod -> mod.getMetadata().getName()).orElse(null);
    }

    @Override
    public java.util.List<String> modAuthors(String modId) {
        return FabricLoader.getInstance().getModContainer(modId)
                .map(mod -> mod.getMetadata().getAuthors().stream()
                        .map(net.fabricmc.loader.api.metadata.Person::getName).toList())
                .orElse(java.util.List.of());
    }

    @Override
    public java.nio.file.Path modResource(String modId, String path) {
        return FabricLoader.getInstance().getModContainer(modId).flatMap(mod -> mod.findPath(path)).orElse(null);
    }
}
