package com.mytechbytes.starterkit.files.service;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.Semaphore;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;

import org.springframework.stereotype.Service;

/**
 * Turns an uploaded picture into the one the application keeps. Pictures are decoded and written anew, so that nothing
 * else in the file, such as where a photograph was taken, is kept or served.
 */
@Service
public class Pictures {

    /** Why a file cannot be used. */
    public static final class Refused extends Exception {
        private final boolean tooLarge;

        Refused(boolean tooLarge) {
            super(tooLarge ? "the picture has too many pixels" : "the file is not a JPEG, PNG or WebP picture");
            this.tooLarge = tooLarge;
        }

        public boolean tooLarge() {
            return tooLarge;
        }
    }

    /** Bounds the memory decoding takes: a small file can describe an enormous picture. */
    private static final long MAX_PIXELS = 40_000_000L;
    private static final Set<String> ACCEPTED = Set.of("jpeg", "png", "webp");
    /** Decoding is heavy, so only a few run at once. */
    private final Semaphore slots = new Semaphore(4);

    /** The middle square of a picture, upright, {@code size} pixels each way, as a JPEG. */
    public byte[] square(byte[] data, int size) throws Refused {
        slots.acquireUninterruptibly();
        try {
            return jpeg(turned(scaled(decode(data), size), orientation(data)));
        } finally {
            slots.release();
        }
    }

    private static BufferedImage decode(byte[] data) throws Refused {
        try (var in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new Refused(false);
            }
            var reader = readers.next();
            try {
                if (!ACCEPTED.contains(reader.getFormatName().toLowerCase(java.util.Locale.ROOT))) {
                    throw new Refused(false);
                }
                reader.setInput(in, true, true);
                long width = reader.getWidth(0);
                long height = reader.getHeight(0);
                if (width < 1 || height < 1 || width * height > MAX_PIXELS) {
                    throw new Refused(true);
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            // Readers fail in their own ways on what is damaged.
            throw new Refused(false);
        }
    }

    private static BufferedImage drawn(BufferedImage source, int x, int y, int side, int size) {
        var out = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        var graphics = out.createGraphics();
        try {
            // See-through parts become white, as JPEG has no transparency.
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, size, size);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, size, size, x, y, x + side, y + side, null);
        } finally {
            graphics.dispose();
        }
        return out;
    }

    private static BufferedImage scaled(BufferedImage source, int size) {
        var side = Math.min(source.getWidth(), source.getHeight());
        var x = (source.getWidth() - side) / 2;
        var y = (source.getHeight() - side) / 2;
        // Shrunk by halves, as one step from far larger would skip most pixels.
        var current = source;
        while (side / 2 >= size) {
            current = drawn(current, x, y, side, side / 2);
            side /= 2;
            x = 0;
            y = 0;
        }
        return drawn(current, x, y, side, size);
    }

    /**
     * Applies an EXIF orientation to a square picture. Turning after cropping gives the same result, as the middle
     * square stays the middle square.
     */
    private static BufferedImage turned(BufferedImage image, int orientation) {
        if (orientation < 2 || orientation > 8) {
            return image;
        }
        var n = image.getWidth();
        var out = new BufferedImage(n, n, BufferedImage.TYPE_INT_RGB);
        for (var y = 0; y < n; y++) {
            for (var x = 0; x < n; x++) {
                // Where in the stored picture the pixel shown at (x, y) is.
                var from = switch (orientation) {
                    case 2 -> new int[] {n - 1 - x, y}; // mirrored
                    case 3 -> new int[] {n - 1 - x, n - 1 - y}; // upside down
                    case 4 -> new int[] {x, n - 1 - y};
                    case 5 -> new int[] {y, x};
                    case 6 -> new int[] {y, n - 1 - x}; // stored turned left: shown turned right
                    case 7 -> new int[] {n - 1 - y, n - 1 - x};
                    default -> new int[] {n - 1 - y, x}; // stored turned right
                };
                out.setRGB(x, y, image.getRGB(from[0], from[1]));
            }
        }
        return out;
    }

    private static int unsigned(byte[] data, long at, int bytes, boolean little) {
        long value = 0;
        for (var i = 0; i < bytes; i++) {
            value |= (long) (data[(int) at + i] & 0xff) << 8 * (little ? i : bytes - 1 - i);
        }
        return (int) Math.min(value, Integer.MAX_VALUE);
    }

    /** How a camera held a JPEG, from its EXIF block; 1, upright, if it does not say. */
    static int orientation(byte[] data) {
        if (data.length < 4 || (data[0] & 0xff) != 0xff || (data[1] & 0xff) != 0xd8) {
            return 1;
        }
        for (var at = 2; at + 4 <= data.length && (data[at] & 0xff) == 0xff; ) {
            var marker = data[at + 1] & 0xff;
            var length = unsigned(data, at + 2, 2, false);
            if (length < 2 || at + 2 + length > data.length || marker == 0xda) {
                break;
            }
            var block = at + 4;
            if (marker == 0xe1 && length - 2 >= 14
                    && new String(data, block, 6, java.nio.charset.StandardCharsets.ISO_8859_1).equals("Exif\0\0")) {
                return tiffOrientation(java.util.Arrays.copyOfRange(data, block + 6, at + 2 + length));
            }
            at += 2 + length;
        }
        return 1;
    }

    private static int tiffOrientation(byte[] tiff) {
        var little = tiff[0] == 'I' && tiff[1] == 'I';
        if (!little && !(tiff[0] == 'M' && tiff[1] == 'M')) {
            return 1;
        }
        long start = unsigned(tiff, 4, 4, little);
        if (start + 2 > tiff.length) {
            return 1;
        }
        var count = unsigned(tiff, start, 2, little);
        for (var i = 0; i < count; i++) {
            var entry = start + 2 + i * 12L;
            if (entry + 12 > tiff.length) {
                break;
            }
            if (unsigned(tiff, entry, 2, little) == 0x0112) {
                var value = unsigned(tiff, entry + 8, 2, little);
                if (value >= 1 && value <= 8) {
                    return value;
                }
            }
        }
        return 1;
    }

    private static byte[] jpeg(BufferedImage image) {
        var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        var out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            var settings = writer.getDefaultWriteParam();
            settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            settings.setCompressionQuality(0.85f);
            writer.write(null, new IIOImage(image, null, null), settings);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
