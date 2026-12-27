/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.core.v1.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The 4-bit RLE bitmaps of the FS format: what is written, and what is read back.
 *
 * <p><strong>Specifications.</strong> The images use sixteen colours or fewer, so quantization has
 * nothing to approximate and every pixel must come back exactly. The decoder is this project's own;
 * it was checked once against ffmpeg's, on the same kind of images.
 */
class ImageConversionTest {

    private static final int[] COLOURS = {0x000000, 0xffffff, 0xff0000, 0x00ff00, 0x0000ff, 0xffff00};

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static BufferedImage blank(int width, int height) {
        return new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    }

    private static void assertSamePixels(BufferedImage expected, BufferedImage actual) {
        assertEquals(expected.getWidth(), actual.getWidth());
        assertEquals(expected.getHeight(), actual.getHeight());
        for (int y = 0; y < expected.getHeight(); y++) {
            for (int x = 0; x < expected.getWidth(); x++) {
                assertEquals(expected.getRGB(x, y) & 0xffffff, actual.getRGB(x, y) & 0xffffff,
                        "pixel " + x + "," + y);
            }
        }
    }

    @Test
    @DisplayName("detailed images survive the round trip, pixel for pixel")
    void detailedImagesRoundTrip() throws IOException {
        Random random = new Random(42);
        for (int n = 0; n < 30; n++) {
            BufferedImage image = blank(320, 240);
            for (int y = 0; y < 240; y++) {
                int x = 0;
                while (x < 320) {
                    int colour = COLOURS[random.nextInt(COLOURS.length)];
                    for (int run = 1 + random.nextInt(1 + n); run > 0 && x < 320; run--) {
                        image.setRGB(x++, y, colour);
                    }
                }
            }
            byte[] bitmap = ImageConversion.anyToRLECompressedBitmap(png(image));
            assertSamePixels(image, Rle4Bitmap.decode(bitmap));
        }
    }

    @Test
    @DisplayName("a row ending with 255 pixels without repetition is written whole")
    void longestAbsoluteRun() throws IOException {
        // Such a run takes 128 bytes, which overflowed a signed byte: from there on the bitmap was
        // damaged. Several starting points, because how the JDK splits a row is its own business.
        for (int start = 60; start < 72; start++) {
            BufferedImage image = blank(320, 240);
            for (int y = 100; y < 104; y++) {
                for (int x = start; x < 320; x++) {
                    image.setRGB(x, y, COLOURS[1 + (x + y) % 5]);
                }
            }
            assertSamePixels(image, Rle4Bitmap.decode(ImageConversion.anyToRLECompressedBitmap(png(image))));
        }
    }

    @Test
    @DisplayName("a bitmap from an FS pack converts to the 24-bit bitmap of a raw pack")
    void deviceBitmapToPlainBitmap() throws IOException {
        BufferedImage image = blank(320, 240);
        Random random = new Random(7);
        for (int y = 0; y < 240; y++) {
            for (int x = 0; x < 320; x++) {
                image.setRGB(x, y, COLOURS[random.nextInt(COLOURS.length)]);
            }
        }
        byte[] plain = ImageConversion.anyToBitmap(ImageConversion.anyToRLECompressedBitmap(png(image)));
        assertFalse(Rle4Bitmap.isRle4(plain));
        assertSamePixels(image, ImageIO.read(new ByteArrayInputStream(plain)));
    }

    @Test
    @DisplayName("an image of another size is fitted to the screen, keeping its proportions")
    void otherSizesAreFitted() throws IOException {
        BufferedImage square = blank(1000, 1000);
        Graphics2D g = square.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, 1000, 1000);
        g.dispose();

        byte[] bitmap = ImageConversion.anyToDeviceBitmap(png(square));

        assertTrue(ImageConversion.isDeviceBitmap(bitmap));
        BufferedImage fitted = Rle4Bitmap.decode(bitmap);
        assertEquals(0x000000, fitted.getRGB(20, 120) & 0xffffff, "side band");
        assertEquals(0xff0000, fitted.getRGB(160, 120) & 0xffffff, "centre");
        assertEquals(0xff0000, fitted.getRGB(160, 2) & 0xffffff, "the full height is used");
    }

    @Test
    @DisplayName("an image already at the right size is not resampled")
    void rightSizeIsLeftAlone() throws IOException {
        BufferedImage image = blank(320, 240);
        image.setRGB(17, 33, 0xffffff);
        assertSamePixels(image, Rle4Bitmap.decode(ImageConversion.anyToDeviceBitmap(png(image))));
    }

    @Test
    @DisplayName("something that is not an image is refused in words")
    void notAnImage() {
        IOException refused = assertThrows(IOException.class,
                () -> ImageConversion.anyToDeviceBitmap("RIFF....WEBP".getBytes()));
        assertTrue(refused.getMessage().contains("PNG"), refused.getMessage());
    }

    @Test
    @DisplayName("a truncated bitmap is an error, not a partly black image nobody asked for")
    void truncatedHeader() {
        assertThrows(IOException.class, () -> {
            byte[] bitmap = ImageConversion.anyToRLECompressedBitmap(png(blank(320, 240)));
            Rle4Bitmap.decode(java.util.Arrays.copyOf(bitmap, 80));
        });
    }

    @Test
    @DisplayName("a bitmap cut in its pixels is an error too, wherever it is cut")
    void truncatedPixels() throws IOException {
        BufferedImage detailed = blank(320, 240);
        java.util.Random random = new java.util.Random(1);
        int[] colors = {0xffffff, 0xff0000, 0x00ff00, 0x0000ff};
        for (int y = 0; y < 240; y++) {
            for (int x = 0; x < 320; x++) {
                detailed.setRGB(x, y, colors[random.nextInt(colors.length)]);
            }
        }
        byte[] bitmap = ImageConversion.anyToRLECompressedBitmap(png(detailed));

        Rle4Bitmap.decode(bitmap);
        for (int length = bitmap.length / 2; length < bitmap.length / 2 + 200; length++) {
            byte[] cut = java.util.Arrays.copyOf(bitmap, length);
            assertThrows(IOException.class, () -> Rle4Bitmap.decode(cut), length + " bytes");
        }
    }
}
