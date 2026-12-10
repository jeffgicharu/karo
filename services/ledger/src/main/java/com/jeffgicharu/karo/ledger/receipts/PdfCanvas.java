package com.jeffgicharu.karo.ledger.receipts;

import java.awt.Color;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

/** Drawing helpers over one page's content stream, inside the page's margins. Shared by receipts and statements. */
record PdfCanvas(PDPageContentStream out, float pageWidth, float margin) {

    static final Color RULE = new Color(0xC9, 0xD1, 0xDB);

    float width() {
        return pageWidth - 2 * margin;
    }

    void text(PDType1Font font, float size, float x, float y, Color color, String text) throws IOException {
        out.beginText();
        out.setFont(font, size);
        out.setNonStrokingColor(color);
        out.newLineAtOffset(x, y);
        out.showText(ReceiptPdf.plain(text));
        out.endText();
    }

    void textRight(PDType1Font font, float size, float y, Color color, String text) throws IOException {
        textRightAt(font, size, pageWidth - margin, y, color, text);
    }

    void textRightAt(PDType1Font font, float size, float right, float y, Color color, String text) throws IOException {
        float textWidth = font.getStringWidth(ReceiptPdf.plain(text)) / 1000 * size;
        text(font, size, right - textWidth, y, color, text);
    }

    /** Writes text wrapped to a width. Returns the baseline of the last line. */
    float paragraph(PDType1Font font, float size, float x, float y, float maxWidth, Color color, String text)
            throws IOException {
        float line = y;
        for (String row : lines(font, size, maxWidth, text)) {
            text(font, size, x, line, color, row);
            line -= size * 1.35f;
        }
        return line + size * 1.35f;
    }

    /** Text broken into lines that fit a width. */
    static java.util.List<String> lines(PDType1Font font, float size, float maxWidth, String text) throws IOException {
        var rows = new java.util.ArrayList<String>();
        StringBuilder current = new StringBuilder();
        for (String word : ReceiptPdf.plain(text).split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (!current.isEmpty() && font.getStringWidth(candidate) / 1000 * size > maxWidth) {
                rows.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        rows.add(current.toString());
        return rows;
    }

    void rule(float y) throws IOException {
        ruleBetween(margin, pageWidth - margin, y, RULE, 0.75f);
    }

    void ruleBetween(float left, float right, float y, Color color, float width) throws IOException {
        out.setStrokingColor(color);
        out.setLineWidth(width);
        out.moveTo(left, y);
        out.lineTo(right, y);
        out.stroke();
    }
}
