package com.dwinovo.numen.api.client.picture;

import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.sun.jna.Function;
import com.sun.jna.Pointer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Windows 的剪贴板:直接问系统要图。先要注册的 {@code PNG} 格式(浏览器、截图工具放的就是它),字节原样交出;
 * 没有就要 {@code CF_DIB}(系统会把任何位图合成给它),补上 BMP 文件头当一张 BMP 交出,由收图的门重新编码。
 */
final class WindowsClipboard implements ClipboardPicture {

    private static final int CF_DIB = 8;
    private static final int BI_BITFIELDS = 3;
    private static final int FILE_HEADER = 14;
    private static final int INFO_HEADER = 40;

    @Override
    public Picture read() {
        Win win = Win.INSTANCE;
        if (!win.openClipboard()) {
            throw new IllegalStateException("the clipboard is held by another program");
        }
        try {
            int png = win.registerFormat("PNG");
            byte[] bytes = png != 0 && win.available(png) ? win.bytes(png) : null;
            if (bytes != null) return new Picture("image/png", bytes);
            bytes = win.available(CF_DIB) ? win.bytes(CF_DIB) : null;
            return bytes == null ? null : new Picture("image/bmp", bmpOf(bytes));
        } finally {
            win.closeClipboard();
        }
    }

    /**
     * 剪贴板的 DIB(信息头、调色板、像素,没有文件头)补上 14 字节的 BMP 文件头。像素从哪开始:信息头、
     * 40 字节信息头配 {@code BI_BITFIELDS} 时跟在后面的三个颜色掩码(12 字节)、调色板(每项 4 字节)。
     */
    static byte[] bmpOf(byte[] dib) {
        ByteBuffer in = ByteBuffer.wrap(dib).order(ByteOrder.LITTLE_ENDIAN);
        int infoSize = in.getInt(0);
        int bitCount = in.getShort(14);
        int compression = in.getInt(16);
        int colorsUsed = in.getInt(32);
        int palette = colorsUsed != 0 ? colorsUsed : bitCount <= 8 ? 1 << bitCount : 0;
        int masks = compression == BI_BITFIELDS && infoSize == INFO_HEADER ? 12 : 0;
        ByteBuffer out = ByteBuffer.allocate(FILE_HEADER + dib.length).order(ByteOrder.LITTLE_ENDIAN);
        out.put((byte) 'B').put((byte) 'M').putInt(FILE_HEADER + dib.length).putInt(0)
                .putInt(FILE_HEADER + infoSize + masks + palette * 4).put(dib);
        return out.array();
    }

    /** user32、kernel32 的调用:只在第一次真正读剪贴板时加载,非 Windows 上这个类一次都不会进来。 */
    private static final class Win {
        static final Win INSTANCE = new Win();

        private final Function open = fn("user32", "OpenClipboard");
        private final Function close = fn("user32", "CloseClipboard");
        private final Function register = fn("user32", "RegisterClipboardFormatA");
        private final Function isAvailable = fn("user32", "IsClipboardFormatAvailable");
        private final Function get = fn("user32", "GetClipboardData");
        private final Function lock = fn("kernel32", "GlobalLock");
        private final Function unlock = fn("kernel32", "GlobalUnlock");
        private final Function size = fn("kernel32", "GlobalSize");

        private static Function fn(String library, String name) {
            return Function.getFunction(library, name, Function.ALT_CONVENTION);
        }

        boolean openClipboard() {
            return open.invokeInt(new Object[]{Pointer.NULL}) != 0;
        }

        void closeClipboard() {
            close.invokeInt(new Object[0]);
        }

        int registerFormat(String name) {
            return register.invokeInt(new Object[]{name});
        }

        boolean available(int format) {
            return isAvailable.invokeInt(new Object[]{format}) != 0;
        }

        /** 这个格式的数据;读不出来或长得离谱是 {@code null}。 */
        byte[] bytes(int format) {
            Pointer handle = get.invokePointer(new Object[]{format});
            if (handle == null) return null;
            long length = size.invokeLong(new Object[]{handle});
            if (length <= 0 || length > PictureGate.MAX_INPUT_BYTES) return null;
            Pointer data = lock.invokePointer(new Object[]{handle});
            if (data == null) return null;
            try {
                return data.getByteArray(0, (int) length);
            } finally {
                unlock.invokeInt(new Object[]{handle});
            }
        }
    }
}
