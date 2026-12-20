package com.gunasotrack.report;

import com.gunasotrack.report.ReportDtos.CategoryRow;
import com.gunasotrack.report.ReportDtos.ComplianceRow;
import com.gunasotrack.report.ReportDtos.MonthlyReport;
import com.gunasotrack.report.ReportDtos.RatingRow;
import com.gunasotrack.report.ReportDtos.ResolutionRow;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Draws the monthly report as an A4 PDF with Apache PDFBox (brief §12.5): totals, SLA compliance, time to fix,
 * top categories and citizen ratings. Plain tables, the built-in Helvetica font, a new page when one is full.
 */
@Component
public class MonthlyPdfReport {

    private static final float MARGIN = 50;
    private static final float LINE = 16;
    private static final PDType1Font REGULAR = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDType1Font BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private final ZoneId zone;
    private final Clock clock;

    public MonthlyPdfReport(ZoneId zone, Clock clock) {
        this.zone = zone;
        this.clock = clock;
    }

    public byte[] render(MonthlyReport r) {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle(r.title());
            info.setCreator("GunasoTrack");
            Writer w = new Writer(doc);
            try {
                w.text(BOLD, 18, "GunasoTrack");
                w.text(BOLD, 14, r.title());
                w.text(REGULAR, 10, r.scope());
                w.text(REGULAR, 10, "Period: " + r.period());
                w.gap();

                w.heading("Summary");
                w.row(List.of("Complaints received", String.valueOf(r.received())), false);
                w.row(List.of("Complaints resolved", String.valueOf(r.resolved())), false);
                w.row(List.of("Fixed on time", percent(r.compliance())), false);
                w.row(List.of("Average time to fix", hours(r.resolution().averageHours())), false);
                w.row(List.of("Average citizen rating", rating(r.rating())), false);
                w.gap();

                String by = "By " + r.groupedBy();
                w.heading("Fixed on time (" + by.toLowerCase(Locale.ROOT) + ")");
                w.row(List.of(capital(r.groupedBy()), "On time", "Resolved", "Share"), true);
                for (ComplianceRow c : r.complianceRows()) {
                    w.row(List.of(c.name(), String.valueOf(c.met()), String.valueOf(c.total()), percent(c)), false);
                }
                w.emptyNote(r.complianceRows(), "Nothing was resolved this month.");

                w.heading("Average time to fix (" + by.toLowerCase(Locale.ROOT) + ")");
                w.row(List.of(capital(r.groupedBy()), "Resolved", "Average", ""), true);
                for (ResolutionRow x : r.resolutionRows()) {
                    w.row(List.of(x.name(), String.valueOf(x.resolved()), hours(x.averageHours()), ""), false);
                }
                w.emptyNote(r.resolutionRows(), "Nothing was resolved this month.");

                w.heading("Top categories");
                w.row(List.of("Category", "Complaints", "", ""), true);
                for (CategoryRow c : r.topCategories()) {
                    w.row(List.of(c.name(), String.valueOf(c.complaints()), "", ""), false);
                }
                w.emptyNote(r.topCategories(), "No complaints were filed this month.");

                w.heading("Citizen ratings (" + by.toLowerCase(Locale.ROOT) + ")");
                w.row(List.of(capital(r.groupedBy()), "Ratings", "Average", ""), true);
                for (RatingRow x : r.ratingRows()) {
                    w.row(List.of(x.name(), String.valueOf(x.ratings()), rating(x), ""), false);
                }
                w.emptyNote(r.ratingRows(), "No ratings were given this month.");

                w.gap();
                w.text(REGULAR, 8, "Fixed on time: complaints resolved this month that met their deadline. Time to fix: "
                        + "calendar time from filing to resolved.");
                w.text(REGULAR, 8, "Generated " + DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
                        .format(ZonedDateTime.now(clock.withZone(zone))) + " (Nepal time).");
            } finally {
                w.close();
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not build the PDF report", e);
        }
    }

    private static String percent(ComplianceRow c) {
        return c.percent() == null ? "-" : c.percent() + "%";
    }

    private static String hours(Double h) {
        if (h == null) {
            return "-";
        }
        return h < 48 ? h + " hours" : Math.round(h / 24 * 10) / 10.0 + " days";
    }

    private static String rating(RatingRow r) {
        return r.averageRating() == null ? "-" : r.averageRating() + " / 5";
    }

    private static String capital(String s) {
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    /**
     * Helvetica only knows the WinAnsi characters (Latin). Anything else, such as Devanagari in a ward name,
     * becomes "?" instead of making PDFBox throw.
     */
    static String printable(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                REGULAR.encode(ch);
                sb.append(ch);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    /** Writes lines top to bottom and starts a new page when the current one is full. */
    private static final class Writer {

        private static final float[] COLUMNS = {0, 250, 345, 430};

        private final PDDocument doc;
        private PDPageContentStream out;
        private float y;

        Writer(PDDocument doc) throws IOException {
            this.doc = doc;
            newPage();
        }

        void heading(String text) throws IOException {
            room(LINE * 3);
            y -= 6;
            text(BOLD, 12, text);
        }

        void text(PDType1Font font, float size, String text) throws IOException {
            room(LINE);
            write(font, size, MARGIN, text);
            y -= size + 6;
        }

        void row(List<String> cells, boolean header) throws IOException {
            room(LINE);
            for (int i = 0; i < cells.size(); i++) {
                String cell = cells.get(i);
                write(header ? BOLD : REGULAR, 10, MARGIN + COLUMNS[i],
                        i == 0 && cell.length() > 40 ? cell.substring(0, 39) + "..." : cell);
            }
            y -= LINE;
        }

        void emptyNote(List<?> rows, String text) throws IOException {
            if (rows.isEmpty()) {
                text(REGULAR, 10, text);
            }
        }

        void gap() {
            y -= LINE / 2;
        }

        private void write(PDType1Font font, float size, float x, String text) throws IOException {
            out.beginText();
            out.setFont(font, size);
            out.newLineAtOffset(x, y);
            out.showText(printable(text));
            out.endText();
        }

        private void room(float needed) throws IOException {
            if (y - needed < MARGIN) {
                newPage();
            }
        }

        private void newPage() throws IOException {
            if (out != null) {
                out.close();
            }
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            out = new PDPageContentStream(doc, page);
            y = page.getMediaBox().getHeight() - MARGIN;
        }

        void close() throws IOException {
            out.close();
        }
    }
}
