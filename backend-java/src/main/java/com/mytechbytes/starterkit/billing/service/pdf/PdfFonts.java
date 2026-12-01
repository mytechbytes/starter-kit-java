package com.mytechbytes.starterkit.billing.service.pdf;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.FontRenderContext;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * The letters a document can be written in: the Go fonts for Latin and the other European scripts, and Noto Sans
 * Devanagari, which shaping needs, for Hindi. Their licences are beside them in resources/fonts.
 */
final class PdfFonts {

    /** Everything is measured at this size and scaled to the one wanted. */
    static final float UNITS = 1000f;
    static final FontRenderContext MEASURE = new FontRenderContext(null, true, true);

    /** A font as read by Java, with its file's own bytes for putting into a document. */
    record Face(Font font, byte[] file, String name) {
    }

    private static final Face REGULAR = read("Go-Regular", "GoRegular");
    private static final Face BOLD = read("Go-Bold", "GoBold");
    private static final Face HINDI = read("NotoSansDevanagari-Regular", "NotoSansDevanagari");
    private static final Face HINDI_BOLD = read("NotoSansDevanagari-Bold", "NotoSansDevanagariBold");

    private PdfFonts() {
    }

    static Face latin(boolean bold) {
        return bold ? BOLD : REGULAR;
    }

    static Face hindi(boolean bold) {
        return bold ? HINDI_BOLD : HINDI;
    }

    private static Face read(String file, String name) {
        try (var in = PdfFonts.class.getResourceAsStream("/fonts/" + file + ".ttf")) {
            var bytes = in.readAllBytes();
            var font = Font.createFont(Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(bytes)).deriveFont(UNITS);
            return new Face(font, bytes, name);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (FontFormatException e) {
            throw new IllegalStateException("the font " + file + " cannot be read", e);
        }
    }
}
