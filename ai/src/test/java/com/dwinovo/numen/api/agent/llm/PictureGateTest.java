package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.llm.PictureGate.Admission;
import com.dwinovo.numen.api.agent.provider.Picture;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 收图的门:线内的原样放行,超边的缩边,超字节的换编码、降质量、再缩,读不成图的不收。 */
class PictureGateTest {

    /** 一张全是噪点的图:哪种编码都压不小,用来把字节数顶上去。 */
    private static BufferedImage noise(int width, int height, int type) {
        BufferedImage image = new BufferedImage(width, height, type);
        Random random = new Random(7);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt());
            }
        }
        return image;
    }

    private static Picture picture(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, bytes));
        return new Picture("image/" + format, bytes.toByteArray());
    }

    private static BufferedImage decoded(Picture picture) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(picture.data()));
    }

    private static Admission.Admitted admitted(Admission admission) {
        return assertInstanceOf(Admission.Admitted.class, admission, String.valueOf(admission));
    }

    @Test
    void aPictureWithinBothLimitsGoesThroughUntouched() throws IOException {
        Picture picture = picture(noise(PictureGate.MAX_EDGE, 40, BufferedImage.TYPE_INT_RGB), "jpeg");

        Admission.Admitted admitted = admitted(PictureGate.admit(picture));

        assertSame(picture, admitted.picture(), "the very same bytes, not a re-encoding");
        assertEquals("", admitted.note());
    }

    @Test
    void aPictureOverTheEdgeIsScaledDownKeepingItsShapeAndSaysSo() throws IOException {
        Picture picture = picture(noise(PictureGate.MAX_EDGE + 400, 120, BufferedImage.TYPE_INT_RGB), "jpeg");

        Admission.Admitted admitted = admitted(PictureGate.admit(picture));

        BufferedImage sent = decoded(admitted.picture());
        assertEquals(PictureGate.MAX_EDGE, sent.getWidth());
        assertEquals(100, sent.getHeight());
        assertEquals("[Picture: original 2400x120, shown at 2000x100.]", admitted.note());
    }

    @Test
    void aTallPictureIsHeldToTheEdgeOnItsHeight() throws IOException {
        Picture picture = picture(noise(60, PictureGate.MAX_EDGE * 2, BufferedImage.TYPE_INT_RGB), "png");

        BufferedImage sent = decoded(admitted(PictureGate.admit(picture)).picture());

        assertEquals(30, sent.getWidth());
        assertEquals(PictureGate.MAX_EDGE, sent.getHeight());
    }

    @Test
    void aPictureOverTheBytesAloneKeepsItsSizeAndTakesTheSmallerEncoding() throws IOException {
        Picture png = picture(noise(200, 200, BufferedImage.TYPE_INT_RGB), "png");

        // 噪点的 PNG 约 120 KB;线放在它之下、质量 80 的 JPEG 之上。
        Admission.Admitted admitted = admitted(PictureGate.admit(png, PictureGate.MAX_EDGE, png.data().length - 1));

        assertEquals("image/jpeg", admitted.picture().mediaType());
        assertTrue(admitted.picture().data().length < png.data().length);
        BufferedImage sent = decoded(admitted.picture());
        assertEquals(200, sent.getWidth());
        assertEquals(200, sent.getHeight());
        assertEquals("", admitted.note(), "the size did not change, so there is nothing to tell her");
    }

    @Test
    void whenNoQualityFitsThePictureShrinksUntilItDoes() throws IOException {
        Picture png = picture(noise(400, 200, BufferedImage.TYPE_INT_RGB), "png");
        int limit = 6_000;

        Admission.Admitted admitted = admitted(PictureGate.admit(png, PictureGate.MAX_EDGE, limit));

        assertTrue(admitted.picture().data().length <= limit, admitted.picture().data().length + " bytes");
        BufferedImage sent = decoded(admitted.picture());
        assertTrue(sent.getWidth() < 400, "narrower than it was: " + sent.getWidth());
        assertEquals(2.0, sent.getWidth() / (double) sent.getHeight(), 0.05, "still twice as wide as tall");
        assertEquals("[Picture: original 400x200, shown at " + sent.getWidth() + "x" + sent.getHeight() + ".]", admitted.note());
    }

    @Test
    void aPictureWithTransparencyStillComesOutReadable() throws IOException {
        Picture picture = picture(noise(PictureGate.MAX_EDGE + 200, 50, BufferedImage.TYPE_INT_ARGB), "png");

        BufferedImage sent = decoded(admitted(PictureGate.admit(picture)).picture());

        assertEquals(PictureGate.MAX_EDGE, sent.getWidth());
    }

    @Test
    void bytesThatAreNotAnImageAreRefusedWithTheReason() {
        Admission admission = PictureGate.admit(new Picture("image/jpeg", new byte[] {9, 8, 7, (byte) 200}));

        Admission.Refused refused = assertInstanceOf(Admission.Refused.class, admission);
        assertEquals("the picture is not in an image format that can be read", refused.why());
    }

    @Test
    void aPictureThatCannotGetUnderTheLimitIsRefused() throws IOException {
        Picture png = picture(noise(40, 40, BufferedImage.TYPE_INT_RGB), "png");

        Admission admission = PictureGate.admit(png, PictureGate.MAX_EDGE, 10);

        Admission.Refused refused = assertInstanceOf(Admission.Refused.class, admission);
        assertEquals("the picture could not be made small enough to send", refused.why());
    }

    @Test
    void theByteLimitIsTheMostWhoseBase64StaysUnderFourAndAHalfMebibytes() {
        int base64Limit = 9 << 19;

        assertTrue(4 * ((PictureGate.MAX_BYTES + 2) / 3) < base64Limit);
        assertEquals(base64Limit, 4 * ((PictureGate.MAX_BYTES + 1 + 2) / 3));
    }
}
