package com.dwinovo.numen.api.platform.services;

public interface IPlatformHelper {

    String getPlatformName();

    /** The game's config directory ({@code <gameDir>/config}); used for the user-editable models file. */
    java.nio.file.Path getConfigDir();

    boolean isModLoaded(String modId);

    boolean isDevelopmentEnvironment();

    /** 模组 {@code modId} 的版本号(成品里就是 gradle.properties 的 {@code version});没有这个模组是 {@code null}。 */
    String modVersion(String modId);

    /**
     * 装着的模组 {@code modId} 是不是 {@code version} 或更高;没有这个模组是否。版本号怎么比大小照加载器自己的规矩,
     * 和它检查模组依赖时用的是同一套。
     */
    boolean modAtLeast(String modId, String version);

    /** 模组 {@code modId} 的显示名;没有这个模组是 {@code null}。 */
    String modName(String modId);

    /** 模组 {@code modId} 的作者;没有这个模组或没写是空表。 */
    java.util.List<String> modAuthors(String modId);

    /**
     * 模组 {@code modId} 的 jar(开发期是它的目录)里 {@code path} 处的文件;没有这个模组或没有这个文件是 {@code null}。
     * jar 内路径怎么映射成 {@link java.nio.file.Path} 只有加载器知道。
     */
    java.nio.file.Path modResource(String modId, String path);

    default String getEnvironmentName() {

        return isDevelopmentEnvironment() ? "development" : "production";
    }
}
