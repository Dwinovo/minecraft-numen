package com.dwinovo.numen.api.client.picture;

import com.dwinovo.numen.api.agent.provider.Picture;
import com.sun.jna.Function;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * macOS 的剪贴板:直接问 NSPasteboard 要图,不碰 AWT。
 *
 * <p>不能走 AWT:原版在 {@code Main} 的静态块里把 {@code java.awt.headless} 定成 {@code true};把它改回非 headless
 * 会拉起 AppKit 的事件循环,和 GLFW 抢同一个主线程(实测剪贴板读完 {@code glfwPollEvents} 就挂住)。
 * Windows/Linux 上仍走 AWT,见输入行。
 */
public final class MacPasteboard {

    /** 这份剪贴板图的上限:比收图的门松一档,先在这里挡住离谱的长度。 */
    private static final long MAX_BYTES = 64L << 20;

    private MacPasteboard() {}

    /** 这台机器是不是 macOS;不是就别碰下面的 ObjC。 */
    public static boolean supported() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac");
    }

    /**
     * 剪贴板上作为图片的那份数据:优先 {@code public.png},没有再取 {@code public.tiff};没有图是 {@code null}。
     * TIFF 交给调用方在后台转成 PNG。
     */
    public static Picture image() {
        Pointer pasteboard = ObjC.send(ObjC.cls("NSPasteboard"), "generalPasteboard");
        if (pasteboard == null) return null;
        byte[] png = data(pasteboard, "public.png");
        if (png != null) return new Picture("image/png", png);
        byte[] tiff = data(pasteboard, "public.tiff");
        if (tiff != null) return new Picture("image/tiff", tiff);
        return null;
    }

    private static byte[] data(Pointer pasteboard, String type) {
        Pointer data = ObjC.send(pasteboard, "dataForType:", ObjC.text(type));
        if (data == null) return null;
        long length = ObjC.sendLong(data, "length");
        if (length <= 0 || length > MAX_BYTES) return null;
        Pointer bytes = ObjC.send(data, "bytes");
        return bytes == null ? null : bytes.getByteArray(0, (int) length);
    }

    /** ObjC 运行时只在第一次真正读剪贴板时加载:非 macOS 上这个类一次都不会进来。 */
    private static final class ObjC {
        private static final Function GET_CLASS = Function.getFunction("objc", "objc_getClass");
        private static final Function SELECTOR = Function.getFunction("objc", "sel_registerName");
        private static final Function SEND = Function.getFunction("objc", "objc_msgSend");

        private static Pointer cls(String name) {
            return GET_CLASS.invokePointer(new Object[]{name});
        }

        private static Pointer selector(String name) {
            return SELECTOR.invokePointer(new Object[]{name});
        }

        private static Object[] call(Pointer receiver, String name, Object[] args) {
            Object[] all = new Object[args.length + 2];
            all[0] = receiver;
            all[1] = selector(name);
            System.arraycopy(args, 0, all, 2, args.length);
            return all;
        }

        private static Pointer send(Pointer receiver, String name, Object... args) {
            return SEND.invokePointer(call(receiver, name, args));
        }

        private static long sendLong(Pointer receiver, String name, Object... args) {
            return SEND.invokeLong(call(receiver, name, args));
        }

        /** {@code [NSString stringWithUTF8String:]}。 */
        private static Pointer text(String value) {
            byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
            Memory c = new Memory(utf8.length + 1L);
            c.write(0, utf8, 0, utf8.length);
            c.setByte(utf8.length, (byte) 0);
            return send(cls("NSString"), "stringWithUTF8String:", c);
        }
    }
}
