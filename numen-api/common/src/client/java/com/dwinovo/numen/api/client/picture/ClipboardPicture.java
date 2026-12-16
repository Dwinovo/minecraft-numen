package com.dwinovo.numen.api.client.picture;

import com.dwinovo.numen.api.agent.provider.Picture;

import java.util.Locale;

/**
 * 这台机器的剪贴板上的图:直接问系统要,不经 AWT(原版把 {@code java.awt.headless} 定成 {@code true},在模组拿到手之前就定死了,
 * 运行时改不回来;在 macOS 上拉起 AWT 还会和 GLFW 抢主线程)。每个系统一个读法;没有读法的系统读不到,照旧粘贴文字。
 * 交出的是剪贴板上编好的字节,媒体类型照实写,和选的文件一样交给收图的门。
 */
public interface ClipboardPicture {

    /** 一份剪贴板图的字节数上限:比收图的门松一档,先在这里挡住离谱的长度。 */
    long MAX_BYTES = 64L << 20;

    /** 这台机器的读法。 */
    ClipboardPicture HERE = here();

    /**
     * 剪贴板上的图;没有图是 {@code null}。要在客户端主线程上调。
     *
     * @throws RuntimeException 系统调用失败
     */
    Picture read();

    private static ClipboardPicture here() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("mac")) return new MacPasteboard();
        if (os.startsWith("windows")) return new WindowsClipboard();
        return () -> null;
    }
}
