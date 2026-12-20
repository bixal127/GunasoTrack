package com.gunasotrack.report;

import com.gunasotrack.report.ReportRows.Average;
import com.gunasotrack.report.ReportRows.Compliance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReportHelpersTest {

    @ParameterizedTest
    @ValueSource(strings = {"=1+2", "+1", "-1", "@SUM(A1)", "\tx", "\rx"})
    void csvCellsThatCouldBeFormulasStartWithAnApostrophe(String value) {
        assertThat(CsvExporter.cell(value)).isEqualTo("\"'" + value + "\"");
    }

    @Test
    void csvCellsAreQuotedWithInnerQuotesDoubled() {
        assertThat(CsvExporter.cell("Tap \"dry\", again")).isEqualTo("\"Tap \"\"dry\"\", again\"");
        assertThat(CsvExporter.cell("a = b")).isEqualTo("\"a = b\"");
        assertThat(CsvExporter.cell(null)).isEqualTo("\"\"");
        assertThat(CsvExporter.cell("")).isEqualTo("\"\"");
    }

    @Test
    void pdfTextKeepsLatinAndReplacesWhatHelveticaCannotPrint() {
        assertThat(MonthlyPdfReport.printable("Ward No. 4 – Café")).isEqualTo("Ward No. 4 – Café");
        assertThat(MonthlyPdfReport.printable("वडा 4")).isEqualTo("??? 4");
        assertThat(MonthlyPdfReport.printable("Water 💧")).isEqualTo("Water ?");
    }

    @Test
    void overallPercentAddsUpTheGroupsInsteadOfAveragingTheirPercents() {
        // 1 of 1 and 1 of 3 is 2 of 4 = 50%, not the average of 100% and 33%
        assertThat(DashboardService.percent(List.of(new Compliance(1L, "A", 1L, 1L),
                new Compliance(2L, "B", 1L, 3L)))).isEqualTo("50%");
        assertThat(DashboardService.percent(List.of())).isEqualTo("–");
    }

    @Test
    void overallRatingIsWeightedByTheNumberOfRatings() {
        assertThat(DashboardService.rating(List.of(new Average(1L, "A", 5.0, 1L),
                new Average(2L, "B", 2.0, 3L)))).isEqualTo("2.8 / 5");
        assertThat(DashboardService.rating(List.of())).isEqualTo("–");
    }

    @Test
    void groupPercentIsRoundedToOneDecimalAndEmptyWhenNothingWasResolved() {
        assertThat(new Compliance(1L, "A", 2L, 3L).percent()).isEqualTo(66.7);
        assertThat(new Compliance(1L, "A", 0L, 0L).percent()).isNull();
    }
}
