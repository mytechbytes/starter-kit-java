package com.mytechbytes.starterkit.billing.service.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class PdfTextTest {

    private static final String KSHITIJ = "क्षितिज";

    @Test
    void keepsHindiAndReplacesWhatNoFontHas() {
        assertThat(PdfText.printable(KSHITIJ + " ₹ 5")).isEqualTo(KSHITIJ + " ₹ 5");
        // A joiner belongs between Hindi letters, and nowhere else.
        assertThat(PdfText.printable("क्‍ष")).isEqualTo("क्‍ष");
        assertThat(PdfText.printable("a‍b")).isEqualTo("a?b");
        assertThat(PdfText.printable("李😀\ttab\nnext")).isEqualTo("?? tab\nnext");
    }

    @Test
    void breaksHindiBetweenSyllables() {
        assertThat(PdfText.clusters(KSHITIJ))
                .containsExactly("क्षि", "ति", "ज");
        var cut = PdfText.runs("GST कर 18%");
        assertThat(cut).extracting(PdfText.Run::hindi).containsExactly(false, true, false);
        assertThat(cut.get(1).text()).isEqualTo("कर");
    }

    @Test
    void shapesHindiAsOneWordAndWritesPagesAsAFile() {
        // The sign written before its letter takes no more room than the two letters shaped together.
        assertThat(PdfText.width(KSHITIJ, false)).isPositive()
                .isLessThan(PdfText.width("कषतजिि", false) * 1.5);
        var sheet = new PdfSheet();
        sheet.paragraph(60, PdfSheet.LINE, ("A long description of work done " + KSHITIJ + " ").repeat(120));
        var file = new String(sheet.finish("A title", "An author", "INV-1", "page"), StandardCharsets.ISO_8859_1);
        assertThat(file).startsWith("%PDF-1.7").endsWith("%%EOF\n").contains("/FontFile2", "/ToUnicode");
        assertThat(file).containsPattern("/Type /Pages /Count [2-9]");
    }
}
