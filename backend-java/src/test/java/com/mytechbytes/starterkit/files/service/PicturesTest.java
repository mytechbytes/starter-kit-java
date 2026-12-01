package com.mytechbytes.starterkit.files.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

class PicturesTest {

    private final Pictures pictures = new Pictures();

    /** A picture red on the left and blue on the right. */
    private static byte[] halves(String format, int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (var y = 0; y < height; y++) {
            for (var x = 0; x < width; x++) {
                image.setRGB(x, y, x < width / 2 ? Color.RED.getRGB() : Color.BLUE.getRGB());
            }
        }
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    /** Puts an EXIF block at the front of a JPEG saying how the camera was held, with a note that must not survive. */
    private static byte[] held(byte[] jpeg, int orientation) {
        var note = "SECRET LOCATION".getBytes(StandardCharsets.US_ASCII);
        var tiff = ByteBuffer.allocate(26 + note.length);
        tiff.put(new byte[] {'M', 'M', 0, 42}).putInt(8).putShort((short) 1).putShort((short) 0x0112)
                .putShort((short) 3).putInt(1).putShort((short) orientation).put(new byte[6]).put(note);
        var out = ByteBuffer.allocate(jpeg.length + 4 + 6 + tiff.capacity());
        out.put(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe1})
                .putShort((short) (2 + 6 + tiff.capacity())).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII))
                .put(tiff.array()).put(jpeg, 2, jpeg.length - 2);
        return out.array();
    }

    private static boolean red(byte[] jpeg, int x, int y) throws IOException {
        var colour = new Color(ImageIO.read(new ByteArrayInputStream(jpeg)).getRGB(x, y));
        return colour.getRed() > 190 && colour.getBlue() < 70;
    }

    @Test
    void cropsScalesAndTurnsAPhotographUpright() throws Exception {
        var wide = pictures.square(halves("png", 600, 300), 64);
        assertThat(red(wide, 5, 32)).isTrue();
        assertThat(red(wide, 58, 32)).isFalse();

        var source = halves("jpeg", 100, 100);
        // Where red, stored on the left, is shown.
        for (var at : new int[][] {{1, 5, 32}, {3, 58, 32}, {6, 32, 5}, {8, 32, 58}}) {
            var out = pictures.square(held(source, at[0]), 64);
            assertThat(red(out, at[1], at[2])).as("orientation " + at[0]).isTrue();
            assertThat(new String(out, StandardCharsets.ISO_8859_1)).doesNotContain("SECRET").doesNotContain("Exif");
        }
    }

    /** The picture scripts/smoke.sh uploads. */
    @Test
    void readsTheSmokeChecksPicture() throws Exception {
        var png = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQ"
                + "DwAEhQGAhWTMWQAAAABJRU5ErkJggg==");
        assertThat(pictures.square(png, 16)).isNotEmpty();
    }

    @Test
    void readsWebP() throws Exception {
        // A single pixel in the lossless form.
        var webp = java.util.Base64.getDecoder().decode("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==");
        var out = pictures.square(webp, 16);
        assertThat(ImageIO.read(new ByteArrayInputStream(out)).getWidth()).isEqualTo(16);
    }

    @Test
    void refusesOtherFilesAndVastPictures() throws Exception {
        for (var data : new byte[][] {new byte[0], "hello".getBytes(), "GIF89a\1\0\1\0\0\0\0;".getBytes(),
                "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(), {(byte) 0xff, (byte) 0xd8, (byte) 0xff},
                halves("bmp", 10, 10)}) {
            assertThatThrownBy(() -> pictures.square(data, 64))
                    .isInstanceOfSatisfying(Pictures.Refused.class, e -> assertThat(e.tooLarge()).isFalse());
        }
        // A PNG's header claiming a vast picture.
        var header = ByteBuffer.allocate(17).put("IHDR".getBytes()).putInt(100_000).putInt(100_000)
                .put(new byte[] {8, 2, 0, 0, 0}).array();
        var crc = new CRC32();
        crc.update(header);
        var huge = ByteBuffer.allocate(8 + 4 + 17 + 4)
                .put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 26, '\n'}).putInt(13).put(header)
                .putInt((int) crc.getValue()).array();
        assertThatThrownBy(() -> pictures.square(huge, 64))
                .isInstanceOfSatisfying(Pictures.Refused.class, e -> assertThat(e.tooLarge()).isTrue());
    }
}
