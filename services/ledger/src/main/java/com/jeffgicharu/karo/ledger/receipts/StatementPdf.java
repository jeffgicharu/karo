package com.jeffgicharu.karo.ledger.receipts;

import com.jeffgicharu.karo.ledger.billing.Statements;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** A student's statement of account on A4 pages, with the column headings repeated on each page. */
class StatementPdf {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.UK);
    private static final Color INK = new Color(0x1F, 0x2A, 0x37);
    private static final Color MUTED = new Color(0x5B, 0x67, 0x75);
    private static final float MARGIN = 48;
    private static final float BOTTOM = 70;
    private static final float ROW = 15;

    private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    /**
     * @param paybill the school's M-Pesa paybill, for the how-to-pay note; may be null
     */
    record Header(String schoolName, String studentName, String admissionNumber, String className, String paybill) {}

    byte[] render(Header header, Statements.Statement statement, Instant now) {
        try (PDDocument document = new PDDocument()) {
            var info = new PDDocumentInformation();
            info.setTitle("Statement for " + ReceiptPdf.plain(header.studentName()));
            info.setAuthor(ReceiptPdf.plain(header.schoolName()));
            info.setCreator("Karo");
            document.setDocumentInformation(info);
            document.getDocumentCatalog().setLanguage("en-KE");

            var pages = new Pages(document);
            float y = pages.top();
            PdfCanvas page = pages.current();
            y = page.paragraph(bold, 16, MARGIN, y, page.width(), INK, header.schoolName());
            y -= 20;
            page.text(regular, 11, MARGIN, y, MUTED, "Statement of account, as at " + WHEN.format(now.atZone(NAIROBI)));
            y -= 26;
            y = page.paragraph(bold, 13, MARGIN, y, page.width(), INK, header.studentName());
            y -= 16;
            page.text(
                    regular,
                    10,
                    MARGIN,
                    y,
                    MUTED,
                    "Admission number " + header.admissionNumber()
                            + (header.className() != null ? ", " + header.className() : ""));
            y -= 26;
            y = columns(page, y);

            for (Statements.Line line : statement.lines()) {
                var details = PdfCanvas.lines(regular, 9.5f, Columns.DETAILS_WIDTH, line.details());
                // An invoice lists what it was for, so its total explains itself.
                var items = line.items().isEmpty()
                        ? List.<String>of()
                        : PdfCanvas.lines(
                                regular,
                                8,
                                Columns.DETAILS_WIDTH,
                                line.items().stream()
                                        .map(item -> item.description() + " " + money(item.amountMinor()))
                                        .collect(java.util.stream.Collectors.joining(" · ")));
                float height = details.size() * ROW + items.size() * 11;
                if (y - height < BOTTOM) {
                    page = pages.next();
                    y = columns(page, pages.top());
                }
                page.text(
                        regular,
                        9.5f,
                        MARGIN,
                        y,
                        INK,
                        DAY.format(line.effectiveAt().atZone(NAIROBI)));
                float lineY = y;
                for (String row : details) {
                    page.text(regular, 9.5f, MARGIN + Columns.DATE_WIDTH, lineY, INK, row);
                    lineY -= ROW;
                }
                for (String row : items) {
                    page.text(regular, 8, MARGIN + Columns.DATE_WIDTH, lineY + 3, MUTED, row);
                    lineY -= 11;
                }
                if (line.chargedMinor() > 0) {
                    page.textRightAt(regular, 9.5f, Columns.chargedRight(page), y, INK, money(line.chargedMinor()));
                }
                if (line.paidMinor() > 0) {
                    page.textRightAt(regular, 9.5f, Columns.paidRight(page), y, INK, money(line.paidMinor()));
                }
                page.textRightAt(regular, 9.5f, Columns.balanceRight(page), y, INK, balance(line.balanceAfterMinor()));
                y -= height;
                page.rule(y + ROW - 4);
            }
            if (statement.lines().isEmpty()) {
                page.text(regular, 10, MARGIN, y, MUTED, "Nothing has been charged or paid on this account yet.");
                y -= ROW;
            }

            if (y - 70 < BOTTOM) {
                page = pages.next();
                y = pages.top();
            }
            y -= 10;
            page.ruleBetween(MARGIN, page.pageWidth() - MARGIN, y + 8, INK, 1.2f);
            page.text(bold, 11, MARGIN, y - 8, INK, closing(statement.balanceMinor()));
            page.textRight(bold, 11, y - 8, INK, "KES " + money(Math.abs(statement.balanceMinor())));
            page.ruleBetween(MARGIN, page.pageWidth() - MARGIN, y - 15, INK, 0.8f);
            page.ruleBetween(MARGIN, page.pageWidth() - MARGIN, y - 17.5f, INK, 0.8f);
            y -= 40;
            if (header.paybill() != null && statement.balanceMinor() > 0) {
                page.paragraph(
                        regular,
                        10,
                        MARGIN,
                        y,
                        page.width(),
                        INK,
                        "To pay by M-Pesa: Lipa na M-Pesa, Pay Bill, business number " + header.paybill()
                                + ", account number " + header.admissionNumber() + ".");
            }
            pages.finish(header.schoolName());
            var bytes = new ByteArrayOutputStream();
            document.save(bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private float columns(PdfCanvas page, float y) throws IOException {
        page.text(bold, 9, MARGIN, y, MUTED, "DATE");
        page.text(bold, 9, MARGIN + Columns.DATE_WIDTH, y, MUTED, "DETAILS");
        page.textRightAt(bold, 9, Columns.chargedRight(page), y, MUTED, "CHARGED");
        page.textRightAt(bold, 9, Columns.paidRight(page), y, MUTED, "PAID");
        page.textRightAt(bold, 9, Columns.balanceRight(page), y, MUTED, "BALANCE");
        page.ruleBetween(MARGIN, page.pageWidth() - MARGIN, y - 6, MUTED, 1f);
        return y - 22;
    }

    private static String closing(long balanceMinor) {
        if (balanceMinor > 0) return "Balance owed";
        return balanceMinor < 0 ? "In credit" : "Fully paid";
    }

    private static String balance(long minor) {
        return minor < 0 ? money(-minor) + " CR" : money(minor);
    }

    private static String money(long minor) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.UK)).format(minor / 100.0);
    }

    /** Column positions: details flows in the middle, figures are right-aligned at fixed edges. */
    private static final class Columns {
        static final float DATE_WIDTH = 78;
        static final float DETAILS_WIDTH = 215;

        static float balanceRight(PdfCanvas page) {
            return page.pageWidth() - MARGIN;
        }

        static float paidRight(PdfCanvas page) {
            return balanceRight(page) - 82;
        }

        static float chargedRight(PdfCanvas page) {
            return paidRight(page) - 74;
        }
    }

    /** A4 pages, each with a footer giving its number. */
    private final class Pages {
        private final PDDocument document;
        private final List<PDPageContentStream> streams = new java.util.ArrayList<>();
        private PdfCanvas current;

        Pages(PDDocument document) throws IOException {
            this.document = document;
            next();
        }

        PdfCanvas current() {
            return current;
        }

        float top() {
            return PDRectangle.A4.getHeight() - 56;
        }

        PdfCanvas next() throws IOException {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            var out = new PDPageContentStream(document, page);
            streams.add(out);
            current = new PdfCanvas(out, page.getMediaBox().getWidth(), MARGIN);
            return current;
        }

        void finish(String school) throws IOException {
            for (int i = 0; i < streams.size(); i++) {
                var canvas = new PdfCanvas(streams.get(i), PDRectangle.A4.getWidth(), MARGIN);
                canvas.text(regular, 8, MARGIN, 34, MUTED, "Generated by Karo for " + school + ".");
                canvas.textRight(regular, 8, 34, MUTED, "Page " + (i + 1) + " of " + streams.size());
                streams.get(i).close();
            }
        }
    }
}
