package com.gunasotrack.report;

import com.gunasotrack.complaint.search.StaffComplaintRow;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Writes the staff list as CSV (brief §12.5). Quoted per RFC 4180, and safe to open in Excel: a cell that starts
 * with = + - @ or a tab/carriage return gets a leading apostrophe, so it is shown as text and never run as a
 * formula (CSV injection). No reporter contact details are exported.
 */
public final class CsvExporter {

    static final List<String> HEADER = List.of("Ticket", "Title", "Category", "Department", "Ward", "Priority",
            "Status", "Deadline status", "Escalation level", "Due (Nepal time)", "Field staff", "Filed (Nepal time)");

    private final Writer out;
    private final DateTimeFormatter time;

    public CsvExporter(Writer out, ZoneId zone) {
        this.out = out;
        this.time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone);
    }

    public void header() {
        line(HEADER);
    }

    public void row(StaffComplaintRow r) {
        line(List.of(r.ticketNo(), r.title(), r.categoryName(), r.departmentName(), String.valueOf(r.wardNo()),
                r.priority().name(), r.statusLabel(), r.slaStatusLabel() == null ? "" : r.slaStatusLabel(),
                String.valueOf(r.escalationLevel()), r.dueAt() == null ? "" : time.format(r.dueAt()),
                r.assignedStaffName() == null ? "" : r.assignedStaffName(), time.format(r.createdAt())));
    }

    private void line(List<String> cells) {
        try {
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) {
                    out.write(',');
                }
                out.write(cell(cells.get(i)));
            }
            out.write("\r\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String cell(String value) {
        String v = value == null ? "" : value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
