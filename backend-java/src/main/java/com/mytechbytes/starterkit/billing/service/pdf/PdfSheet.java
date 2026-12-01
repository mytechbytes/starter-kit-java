package com.mytechbytes.starterkit.billing.service.pdf;

import java.util.ArrayList;
import java.util.List;

/**
 * A page being written from the top down: cells side by side, paragraphs that wrap, and a new page when one is full.
 * Whatever is written goes through {@link #printable} first.
 */
public final class PdfSheet {

    public static final double MARGIN = 18;
    public static final double WIDTH = PdfFile.PAGE_WIDTH - 2 * MARGIN;
    public static final double LINE = 5.2;
    private static final double PADDING = 1;
    private static final double BOTTOM = PdfFile.PAGE_HEIGHT - MARGIN - 8;
    private static final int[] INK = {20, 24, 33};
    private static final int[] QUIET = {100, 105, 115};

    public enum Align { LEFT, CENTRE, RIGHT }

    private final PdfFile file = new PdfFile();
    private boolean bold;
    private double size = 10;
    private int[] colour = INK;
    private double x = MARGIN;
    private double y = MARGIN;

    public PdfSheet() {
        file.newPage();
    }

    public static String printable(String text) {
        return PdfText.printable(text == null ? "" : text);
    }

    public void font(boolean bold, double size, boolean quiet) {
        this.bold = bold;
        this.size = size;
        this.colour = quiet ? QUIET : INK;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public void moveTo(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public void down(double height) {
        x = MARGIN;
        y += height;
    }

    public void newPage() {
        file.newPage();
        x = MARGIN;
        y = MARGIN;
    }

    /** Where the cursor goes after a cell. */
    public enum Then { RIGHT, NEXT_LINE, BELOW }

    /** One line of text in a box, with a rule under it if asked. */
    public void cell(double width, double height, String text, Align align, Then then, boolean ruled) {
        if (y + height > BOTTOM) {
            var keep = x;
            newPage();
            x = keep;
        }
        place(width, height, printable(text).replace('\n', ' '), align);
        if (ruled) {
            file.line(x, y + height, x + width, y + height);
        }
        switch (then) {
            case RIGHT -> x += width;
            case NEXT_LINE -> {
                x = MARGIN;
                y += height;
            }
            case BELOW -> y += height;
        }
    }

    private void place(double width, double height, String text, Align align) {
        if (text.isEmpty()) {
            return;
        }
        var wide = measure(text);
        var left = switch (align) {
            case RIGHT -> x + width - PADDING - wide;
            case CENTRE -> x + (width - wide) / 2;
            case LEFT -> x + PADDING;
        };
        // The size is in points; its height in millimetres places the line in the middle of the box.
        file.text(text, left, y + height / 2 + 0.3 * size * 25.4 / 72, bold, size, colour);
    }

    private double measure(String text) {
        return PdfText.width(text, bold) / 1000 * size * 25.4 / 72;
    }

    /** The lines a text takes in a box of a width: broken between words, and a word too long between its clusters. */
    public List<String> lines(String text, double width) {
        var room = width - 2 * PADDING;
        var out = new ArrayList<String>();
        for (var paragraph : printable(text).stripTrailing().split("\n", -1)) {
            var line = "";
            for (var word : paragraph.strip().split(" +")) {
                var longer = line.isEmpty() ? word : line + " " + word;
                if (measure(longer) <= room) {
                    line = longer;
                    continue;
                }
                if (!line.isEmpty()) {
                    out.add(line);
                }
                line = "";
                for (var part : PdfText.clusters(word)) {
                    if (!line.isEmpty() && measure(line + part) > room) {
                        out.add(line);
                        line = "";
                    }
                    line += part;
                }
            }
            out.add(line);
        }
        return out;
    }

    /** Text that wraps within a width, from where the cursor is. It leaves the cursor at the left margin, below. */
    public void paragraph(double width, double height, String text) {
        var left = x;
        for (var line : lines(text, width)) {
            x = left;
            cell(width, height, line, Align.LEFT, Then.BELOW, false);
        }
        x = MARGIN;
    }

    /** A rule across the page where the cursor is. */
    public void rule() {
        file.line(MARGIN, y, MARGIN + WIDTH, y);
    }

    /** The finished file, with {@code footer} and the page's number at the foot of each page. */
    public byte[] finish(String title, String author, String footer, String pageWord) {
        font(false, 8, true);
        for (var i = 0; i < file.pageCount(); i++) {
            file.turnTo(i);
            moveTo(MARGIN, PdfFile.PAGE_HEIGHT - 14);
            place(WIDTH, LINE, printable(footer + " · " + pageWord + " " + (i + 1)), Align.CENTRE);
        }
        return file.bytes(title, author);
    }
}
