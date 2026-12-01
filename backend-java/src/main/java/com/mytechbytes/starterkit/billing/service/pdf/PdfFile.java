package com.mytechbytes.starterkit.billing.service.pdf;

import java.awt.Font;
import java.awt.geom.PathIterator;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;

/**
 * Writes a PDF file: A4 pages of text, filled shapes and lines, with the fonts put inside. Only what the invoices need.
 * Positions are in millimetres from the top left of the page.
 */
final class PdfFile {

    static final double PAGE_WIDTH = 210;
    static final double PAGE_HEIGHT = 297;
    private static final double POINTS = 72 / 25.4;

    private final List<StringBuilder> pages = new ArrayList<>();
    // Each font used, with the glyphs written in it and the character each stands for.
    private final Map<PdfFonts.Face, TreeMap<Integer, Integer>> used = new LinkedHashMap<>();
    private StringBuilder page;

    void newPage() {
        page = new StringBuilder();
        pages.add(page);
    }

    int pageCount() {
        return pages.size();
    }

    /** Goes back to an earlier page, as when footers are written. The first page is 0. */
    void turnTo(int index) {
        page = pages.get(index);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String x(double mm) {
        return number(mm * POINTS);
    }

    private static String y(double mm) {
        return number((PAGE_HEIGHT - mm) * POINTS);
    }

    /** Writes one line of text starting at {@code left}, on the line {@code baseline}; size is in points. */
    void text(String text, double left, double baseline, boolean bold, double size, int[] colour) {
        var rgb = number(colour[0] / 255.0) + " " + number(colour[1] / 255.0) + " " + number(colour[2] / 255.0);
        var at = left * POINTS;
        var line = (PAGE_HEIGHT - baseline) * POINTS;
        var scale = size / PdfFonts.UNITS;
        for (var run : PdfText.runs(text)) {
            var chars = run.text().toCharArray();
            if (run.hindi()) {
                var glyphs = PdfFonts.hindi(bold).font().layoutGlyphVector(PdfFonts.MEASURE, chars, 0, chars.length,
                        Font.LAYOUT_LEFT_TO_RIGHT);
                page.append(rgb).append(" rg\n");
                shape(glyphs.getOutline().getPathIterator(null), at, line, scale);
                at += glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX() * scale;
                continue;
            }
            var face = PdfFonts.latin(bold);
            var glyphs = face.font().createGlyphVector(PdfFonts.MEASURE, chars);
            var codes = used.computeIfAbsent(face, f -> new TreeMap<>());
            var points = run.text().codePoints().toArray();
            var hex = new StringBuilder();
            for (var i = 0; i < glyphs.getNumGlyphs(); i++) {
                var glyph = glyphs.getGlyphCode(i);
                codes.putIfAbsent(glyph, i < points.length ? points[i] : '?');
                hex.append(String.format("%04X", glyph));
            }
            var name = "F" + new ArrayList<>(used.keySet()).indexOf(face);
            page.append("BT /").append(name).append(' ').append(number(size)).append(" Tf ").append(rgb)
                    .append(" rg ").append(number(at)).append(' ').append(number(line)).append(" Td <").append(hex)
                    .append("> Tj ET\n");
            at += glyphs.getGlyphPosition(glyphs.getNumGlyphs()).getX() * scale;
        }
    }

    // A shape as Java gives it, with y growing downwards from the baseline.
    private void shape(PathIterator path, double left, double baseline, double scale) {
        var point = new double[6];
        var lastX = 0.0;
        var lastY = 0.0;
        var drawn = false;
        while (!path.isDone()) {
            var kind = path.currentSegment(point);
            var px = new double[3];
            var py = new double[3];
            for (var i = 0; i < 3; i++) {
                px[i] = left + point[2 * i] * scale;
                py[i] = baseline - point[2 * i + 1] * scale;
            }
            switch (kind) {
                case PathIterator.SEG_MOVETO, PathIterator.SEG_LINETO -> {
                    page.append(number(px[0])).append(' ').append(number(py[0]))
                            .append(kind == PathIterator.SEG_MOVETO ? " m\n" : " l\n");
                    lastX = px[0];
                    lastY = py[0];
                }
                case PathIterator.SEG_QUADTO -> {
                    // PDF has cubic curves only: a quadratic one is the same curve written with two controls.
                    curve(lastX + (px[0] - lastX) * 2 / 3, lastY + (py[0] - lastY) * 2 / 3,
                            px[1] + (px[0] - px[1]) * 2 / 3, py[1] + (py[0] - py[1]) * 2 / 3, px[1], py[1]);
                    lastX = px[1];
                    lastY = py[1];
                }
                case PathIterator.SEG_CUBICTO -> {
                    curve(px[0], py[0], px[1], py[1], px[2], py[2]);
                    lastX = px[2];
                    lastY = py[2];
                }
                default -> page.append("h\n");
            }
            drawn = true;
            path.next();
        }
        if (drawn) {
            page.append("f\n"); // by the winding rule, as fonts are drawn
        }
    }

    private void curve(double... p) {
        for (var value : p) {
            page.append(number(value)).append(' ');
        }
        page.append("c\n");
    }

    void line(double fromX, double fromY, double toX, double toY) {
        page.append("0 0 0 RG 0.567 w ").append(x(fromX)).append(' ').append(y(fromY)).append(" m ").append(x(toX))
                .append(' ').append(y(toY)).append(" l S\n");
    }

    // Text outside the page's own: UTF-16 with its mark, so that any script can be named.
    private static byte[] named(String text) {
        var units = ("﻿" + text).getBytes(StandardCharsets.UTF_16BE);
        var out = new ByteArrayOutputStream();
        out.write('(');
        for (var b : units) {
            if (b == '\\' || b == '(' || b == ')') {
                out.write('\\');
            }
            if (b == '\r') {
                out.write('\\');
                out.write('r');
            } else {
                out.write(b);
            }
        }
        out.write(')');
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] stream(String extra, byte[] content) {
        var packed = new ByteArrayOutputStream();
        try (var deflate = new DeflaterOutputStream(packed)) {
            deflate.write(content);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        var out = new ByteArrayOutputStream();
        out.writeBytes(ascii("<< /Length " + packed.size() + " /Filter /FlateDecode " + extra + ">>\nstream\n"));
        out.writeBytes(packed.toByteArray());
        out.writeBytes(ascii("\nendstream"));
        return out.toByteArray();
    }

    // Says which characters the glyphs stand for, so that text can be selected and searched.
    private static byte[] characters(TreeMap<Integer, Integer> codes) {
        var map = new StringBuilder("""
                /CIDInit /ProcSet findresource begin
                12 dict begin
                begincmap
                /CMapName /Adobe-Identity-UCS def
                /CMapType 2 def
                1 begincodespacerange
                <0000> <FFFF>
                endcodespacerange
                """);
        var all = new ArrayList<>(codes.entrySet());
        for (var from = 0; from < all.size(); from += 100) {
            var some = all.subList(from, Math.min(from + 100, all.size()));
            map.append(some.size()).append(" beginbfchar\n");
            for (var entry : some) {
                map.append(String.format("<%04X> <%04X>%n", entry.getKey(), entry.getValue()));
            }
            map.append("endbfchar\n");
        }
        map.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
        return ascii(map.toString());
    }

    byte[] bytes(String title, String author) {
        // Objects are numbered from 1: the catalogue, the page tree, the document's facts, five for each font, then two
        // for each page.
        var objects = new ArrayList<byte[]>();
        var faces = new ArrayList<>(used.keySet());
        var firstPage = 4 + faces.size() * 5;
        var kids = new StringBuilder();
        for (var i = 0; i < pages.size(); i++) {
            kids.append(firstPage + 2 * i).append(" 0 R ");
        }
        var fonts = new StringBuilder();
        for (var i = 0; i < faces.size(); i++) {
            fonts.append("/F").append(i).append(' ').append(4 + i * 5).append(" 0 R ");
        }
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        objects.add(ascii("<< /Type /Pages /Count " + pages.size() + " /Kids [" + kids + "] >>"));
        var facts = new ByteArrayOutputStream();
        facts.writeBytes(ascii("<< /Title "));
        facts.writeBytes(named(title));
        facts.writeBytes(ascii(" /Author "));
        facts.writeBytes(named(author));
        facts.writeBytes(ascii(" >>"));
        objects.add(facts.toByteArray());
        for (var i = 0; i < faces.size(); i++) {
            var face = faces.get(i);
            var codes = used.get(face);
            var base = 4 + i * 5;
            var widths = new StringBuilder();
            var each = face.font().createGlyphVector(PdfFonts.MEASURE,
                    codes.keySet().stream().mapToInt(Integer::intValue).toArray());
            var at = 0;
            for (var glyph : codes.keySet()) {
                widths.append(glyph).append(" [").append(number(each.getGlyphMetrics(at++).getAdvanceX()))
                        .append("] ");
            }
            var box = face.font().getMaxCharBounds(PdfFonts.MEASURE);
            var metrics = face.font().getLineMetrics("Hg", PdfFonts.MEASURE);
            objects.add(ascii("<< /Type /Font /Subtype /Type0 /BaseFont /" + face.name()
                    + " /Encoding /Identity-H /DescendantFonts [" + (base + 1) + " 0 R] /ToUnicode " + (base + 4)
                    + " 0 R >>"));
            objects.add(ascii("<< /Type /Font /Subtype /CIDFontType2 /BaseFont /" + face.name()
                    + " /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>"
                    + " /FontDescriptor " + (base + 2) + " 0 R /CIDToGIDMap /Identity /W [" + widths + "] >>"));
            objects.add(ascii("<< /Type /FontDescriptor /FontName /" + face.name() + " /Flags 4 /FontBBox ["
                    + number(box.getMinX()) + " " + number(-box.getMaxY()) + " " + number(box.getMaxX()) + " "
                    + number(-box.getMinY()) + "] /ItalicAngle 0 /Ascent " + number(metrics.getAscent())
                    + " /Descent " + number(-metrics.getDescent()) + " /CapHeight " + number(metrics.getAscent())
                    + " /StemV 80 /FontFile2 " + (base + 3) + " 0 R >>"));
            objects.add(stream("/Length1 " + face.file().length + " ", face.file()));
            objects.add(stream("", characters(codes)));
        }
        for (var i = 0; i < pages.size(); i++) {
            objects.add(ascii("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + x(PAGE_WIDTH) + " " + x(PAGE_HEIGHT)
                    + "] /Resources << /Font << " + fonts + ">> >> /Contents " + (firstPage + 2 * i + 1)
                    + " 0 R >>"));
            objects.add(stream("", ascii(pages.get(i).toString())));
        }
        var out = new ByteArrayOutputStream();
        out.writeBytes(ascii("%PDF-1.7\n"));
        out.writeBytes(new byte[] {'%', (byte) 0xe2, (byte) 0xe3, (byte) 0xcf, (byte) 0xd3, '\n'});
        var offsets = new int[objects.size()];
        for (var i = 0; i < objects.size(); i++) {
            offsets[i] = out.size();
            out.writeBytes(ascii((i + 1) + " 0 obj\n"));
            out.writeBytes(objects.get(i));
            out.writeBytes(ascii("\nendobj\n"));
        }
        var table = out.size();
        out.writeBytes(ascii("xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n"));
        for (var offset : offsets) {
            out.writeBytes(ascii(String.format("%010d 00000 n %n", offset)));
        }
        out.writeBytes(ascii("trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R /Info 3 0 R >>\nstartxref\n"
                + table + "\n%%EOF\n"));
        return out.toByteArray();
    }
}
