package com.gunasotrack.sla.api;

import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.Holiday;
import com.gunasotrack.sla.OfficeHours;
import com.gunasotrack.sla.SlaRule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/** Request and response bodies of the categories, SLA rules, office hours and holidays admin API. */
public final class SlaDtos {

    /** One year in minutes: no deadline may be longer. */
    public static final int MAX_MINUTES = 525_600;

    private SlaDtos() {
    }

    /** The deadlines of one SLA rule version. Minutes are working minutes when useBusinessHours is true. */
    public record SlaTerms(
            @NotNull(message = "Choose a priority.") Priority priority,
            @NotNull(message = "Enter the first-response time.") @Min(value = 1, message = "Must be at least 1 minute.")
            @Max(value = MAX_MINUTES, message = "Must be at most one year.") Integer firstResponseMinutes,
            @NotNull(message = "Enter the resolution time.") @Min(value = 1, message = "Must be at least 1 minute.")
            @Max(value = MAX_MINUTES, message = "Must be at most one year.") Integer resolutionMinutes,
            @NotNull Boolean useBusinessHours) {
    }

    /** A new category always comes with version 1 of its SLA rule: a category without deadlines can't be used. */
    public record CategoryRequest(
            @NotBlank(message = "Enter the category name.") @Size(max = 100) String name,
            @NotNull(message = "Choose a department.") Long departmentId,
            @NotNull(message = "Choose a default priority.") Priority defaultPriority,
            @NotNull(message = "Enter the deadlines.") @Valid SlaTerms sla) {
    }

    /** Deadlines are not part of an update: they change only through a new SLA rule version. */
    public record CategoryUpdate(
            @NotBlank(message = "Enter the category name.") @Size(max = 100) String name,
            @NotNull(message = "Choose a department.") Long departmentId,
            @NotNull(message = "Choose a default priority.") Priority defaultPriority,
            @NotNull Boolean active) {
    }

    public record CategoryResponse(Long id, String name, Long departmentId, String departmentName,
                                   Priority defaultPriority, boolean active, SlaRuleResponse currentRule) {
        public static CategoryResponse from(Category c, SlaRule current) {
            return new CategoryResponse(c.getId(), c.getName(), c.getDepartment().getId(), c.getDepartment().getName(),
                    c.getDefaultPriority(), c.isActive(), current == null ? null : SlaRuleResponse.from(current));
        }
    }

    public record SlaRuleRequest(
            @NotNull(message = "Choose a category.") Long categoryId,
            @NotNull(message = "Enter the deadlines.") @Valid SlaTerms sla) {
    }

    public record SlaRuleResponse(Long id, Long categoryId, int version, Priority priority, int firstResponseMinutes,
                                  int resolutionMinutes, boolean useBusinessHours, Instant effectiveFrom,
                                  String createdByName, Instant createdAt) {
        public static SlaRuleResponse from(SlaRule r) {
            return new SlaRuleResponse(r.getId(), r.getCategory().getId(), r.getVersion(), r.getPriority(),
                    (int) r.getFirstResponse().toMinutes(), (int) r.getResolution().toMinutes(),
                    r.isUseBusinessHours(), r.getEffectiveFrom(),
                    r.getCreatedBy() == null ? "System" : r.getCreatedBy().getFullName(), r.getCreatedAt());
        }
    }

    /** dayOfWeek uses ISO numbering: 1 = Monday ... 7 = Sunday. Times are ignored on a closed day. */
    public record OfficeDayRequest(
            @NotNull @Min(1) @Max(7) Integer dayOfWeek,
            @NotNull Boolean working,
            LocalTime openTime,
            LocalTime closeTime) {
    }

    public record OfficeHoursUpdate(
            @NotNull @Size(min = 7, max = 7, message = "Send all seven days of the week.") List<@Valid @NotNull OfficeDayRequest> days) {
    }

    public record OfficeDayResponse(int dayOfWeek, String dayName, boolean working, LocalTime openTime,
                                    LocalTime closeTime) {
        public static OfficeDayResponse from(OfficeHours h) {
            return new OfficeDayResponse(h.getDay().getValue(), h.getDay().getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                    h.isWorking(), h.getOpenTime(), h.getCloseTime());
        }
    }

    public record HolidayRequest(
            @NotNull(message = "Choose a date.") LocalDate date,
            @NotBlank(message = "Enter the holiday name.") @Size(max = 100) String name) {
    }

    public record HolidayResponse(Long id, LocalDate date, String name) {
        public static HolidayResponse from(Holiday h) {
            return new HolidayResponse(h.getId(), h.getDate(), h.getName());
        }
    }
}
