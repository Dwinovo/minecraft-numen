package com.dwinovo.numen.api.client.picture;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 剪贴板的 DIB 补上文件头成一张读得回来的 BMP。 */
class WindowsClipboardTest {

    private static final int W = 3, H = 2;

    /** 自底向上存的 DIB:一行三个像素,下面一行红绿蓝、上面一行白黑灰。 */
    private static final int[][] ROWS_BOTTOM_UP = {{0xFF0000, 0x00FF00, 0x0000FF}, {0xFFFFFF, 0x000000, 0x808080}};

    private static byte[] dib(int bitCount, int compression, int infoSize, boolean masks) {
        int bytesPerPixel = bitCount / 8;
        int stride = (W * bytesPerPixel + 3) & ~3;
        int maskBytes = masks ? 12 : 0;
        ByteBuffer b = ByteBuffer.allocate(infoSize + maskBytes + stride * H).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(infoSize).putInt(W).putInt(H).putShort((short) 1).putShort((short) bitCount).putInt(compression)
                .putInt(stride * H).putInt(0).putInt(0).putInt(0).putInt(0);
        if (masks) {
            b.putInt(0x00FF0000).putInt(0x0000FF00).putInt(0x000000FF);
        }
        for (int[] row : ROWS_BOTTOM_UP) {
            int start = b.position();
            for (int rgb : row) {
                b.put((byte) rgb).put((byte) (rgb >> 8)).put((byte) (rgb >> 16));
                if (bytesPerPixel == 4) b.put((byte) 0xFF);
            }
            b.position(start + stride);
        }
        return b.array();
    }

    private static void assertReadsBack(byte[] dib) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(WindowsClipboard.bmpOf(dib)));

        assertEquals(W, image.getWidth());
        assertEquals(H, image.getHeight());
        for (int x = 0; x < W; x++) {
            assertEquals(ROWS_BOTTOM_UP[1][x], image.getRGB(x, 0) & 0xFFFFFF, "top row, x=" + x);
            assertEquals(ROWS_BOTTOM_UP[0][x], image.getRGB(x, 1) & 0xFFFFFF, "bottom row, x=" + x);
        }
    }

    @Test
    void a24BitDibBecomesABmp() throws IOException {
        assertReadsBack(dib(24, 0, 40, false));
    }

    @Test
    void a32BitDibBecomesABmp() throws IOException {
        assertReadsBack(dib(32, 0, 40, false));
    }

    @Test
    void a32BitDibWithColourMasksAfterTheHeaderBecomesABmp() throws IOException {
        assertReadsBack(dib(32, 3, 40, true));
    }
}
