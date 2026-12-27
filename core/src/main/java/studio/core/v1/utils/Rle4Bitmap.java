/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package studio.core.v1.utils;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Reads the 4-bit RLE bitmaps used by the FS format.
 *
 * <p>{@code javax.imageio} claims to read them and does not: its RLE4 reader miscounts the padding
 * of absolute runs, the same mistake its writer makes and {@code ImageConversion.fixRLE4Padding}
 * corrects. On a correctly padded file it returns shifted rows or an {@code EOFException}, so any
 * detailed image coming from a device or from an FS pack was damaged by its conversion.
 */
final class Rle4Bitmap {

    private static final int HEADERS_SIZE = 54;
    private static final int BI_RLE4 = 2;

    private Rle4Bitmap() {
    }

    static boolean isRle4(byte[] data) {
        return data.length > HEADERS_SIZE && data[0] == 'B' && data[1] == 'M'
                && header(data).getShort(28) == 4 && header(data).getInt(30) == BI_RLE4;
    }

    static int width(byte[] data) {
        return header(data).getInt(18);
    }

    static int height(byte[] data) {
        return header(data).getInt(22);
    }

    private static ByteBuffer header(byte[] data) {
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    }

    static BufferedImage decode(byte[] data) throws IOException {
        try {
            ByteBuffer bb = header(data);
            int width = width(data);
            int height = height(data);
            int paletteOffset = 14 + bb.getInt(14);
            int colorsUsed = bb.getInt(46);
            int[] palette = new int[16];
            for (int i = 0; i < (colorsUsed == 0 ? 16 : Math.min(16, colorsUsed)); i++) {
                palette[i] = bb.getInt(paletteOffset + 4 * i) & 0xffffff;
            }

            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            bb.position(bb.getInt(10));
            int x = 0;
            int y = height - 1;     // Rows are stored bottom-up
            boolean ended = false;
            while (!ended && y >= 0 && bb.remaining() >= 2) {
                int count = bb.get() & 0xff;
                int value = bb.get() & 0xff;
                if (count > 0) {
                    // Encoded run: two alternating colors
                    for (int i = 0; i < count; i++) {
                        setPixel(image, x++, y, palette[i % 2 == 0 ? value >> 4 : value & 0x0f]);
                    }
                } else if (value == 0) {
                    x = 0;
                    y--;
                } else if (value == 1) {
                    ended = true;
                } else if (value == 2) {
                    x += bb.get() & 0xff;
                    y -= bb.get() & 0xff;
                } else {
                    // Absolute run: one color per half-byte, padded to an even number of bytes
                    int pair = 0;
                    for (int i = 0; i < value; i++) {
                        if (i % 2 == 0) {
                            pair = bb.get() & 0xff;
                        }
                        setPixel(image, x++, y, palette[i % 2 == 0 ? pair >> 4 : pair & 0x0f]);
                    }
                    if (((value + 1) / 2) % 2 == 1 && bb.hasRemaining()) {
                        bb.get();
                    }
                }
            }
            // Neither the end marker nor every row: the file was cut, and the rest would be black
            if (!ended && y >= 0 && !(y == 0 && x >= width)) {
                throw new IOException("Truncated RLE4 bitmap: " + (y + 1) + " rows are missing");
            }
            return image;
        } catch (RuntimeException e) {
            throw new IOException("Invalid RLE4 bitmap", e);
        }
    }

    /** A run may legitimately be padded past the end of the row. */
    private static void setPixel(BufferedImage image, int x, int y, int rgb) {
        if (x < image.getWidth()) {
            image.setRGB(x, y, rgb);
        }
    }
}
