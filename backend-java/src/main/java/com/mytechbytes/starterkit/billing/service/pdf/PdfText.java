package com.mytechbytes.starterkit.billing.service.pdf;

import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

/**
 * Text that may mix Hindi with other scripts. Hindi is joined and reordered by Java's layout engine and drawn as shapes;
 * the rest is written as text that can be selected and searched.
 */
final class PdfText {

    private static final int VIRAMA = 0x094D;

    private PdfText() {
    }

    /** A stretch written in one way. */
    record Run(String text, boolean hindi) {
    }

    static boolean devanagari(int c) {
        return c >= 0x0900 && c <= 0x097f || c >= 0x1cd0 && c <= 0x1cff || c >= 0xa8e0 && c <= 0xa8ff || c == 0x20b9;
    }

    /** The characters that say how two letters join. */
    private static boolean joiner(int c) {
        return c == 0x200c || c == 0x200d;
    }

    static List<Run> runs(String text) {
        var out = new ArrayList<Run>();
        var current = new StringBuilder();
        var hindi = false;
        for (var c : text.codePoints().toArray()) {
            var complex = devanagari(c) || joiner(c) && hindi && !current.isEmpty();
            if (!current.isEmpty() && complex != hindi) {
                out.add(new Run(current.toString(), hindi));
                current.setLength(0);
            }
            hindi = complex;
            current.appendCodePoint(c);
        }
        if (!current.isEmpty()) {
            out.add(new Run(current.toString(), hindi));
        }
        return out;
    }

    /** What is left of a text once whatever no font here can write is replaced by "?". Line breaks stay. */
    static String printable(String text) {
        var out = new StringBuilder();
        var before = 0;
        for (var c : text.codePoints().toArray()) {
            if (c == '\n') {
                out.append('\n');
            } else if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                out.append(' ');
            } else if (devanagari(c)) {
                out.appendCodePoint(PdfFonts.hindi(false).font().canDisplay(c) ? c : '?');
            } else if (joiner(c) && devanagari(before)) {
                out.appendCodePoint(c);
            } else {
                var writable = c <= 0xffff && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT
                        && PdfFonts.latin(false).font().canDisplay(c);
                out.appendCodePoint(writable ? c : '?');
            }
            before = c;
        }
        return out.toString();
    }

    /** The pieces a word may be broken between: a sign stays with its letter, and a joined letter with the one before. */
    static List<String> clusters(String word) {
        var out = new ArrayList<String>();
        var last = 0;
        for (var c : word.codePoints().toArray()) {
            var type = Character.getType(c);
            var mark = type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK;
            var piece = Character.toString(c);
            if (!out.isEmpty() && (mark || joiner(c) || last == VIRAMA || joiner(last))) {
                out.set(out.size() - 1, out.getLast() + piece);
            } else {
                out.add(piece);
            }
            last = c;
        }
        return out;
    }

    /** How wide a text is, in thousandths of the size it is written at. */
    static double width(String text, boolean bold) {
        var total = 0.0;
        for (var run : runs(text)) {
            var chars = run.text().toCharArray();
            var glyphs = run.hindi()
                    ? PdfFonts.hindi(bold).font().layoutGlyphVector(PdfFonts.MEASURE, chars, 0, chars.length,
                            Font.LAYOUT_LEFT_TO_RIGHT)
                    : PdfFonts.latin(bold).font().createGlyphVector(PdfFonts.MEASURE, chars);
            total += glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX();
        }
        return total;
    }
}
