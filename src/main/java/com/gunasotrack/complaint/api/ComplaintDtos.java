package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.attachment.AttachmentKind;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.feedback.FeedbackDtos.FeedbackView;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.sla.SlaStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** Request and response bodies of the complaint API. Entities never leave the service layer. */
public final class ComplaintDtos {

    private ComplaintDtos() {
    }

    /** The JSON part of the multipart filing request; photos come as separate "photos" parts. */
    public record FileComplaintRequest(
            @NotNull(message = "Choose a category.") Long categoryId,
            @NotNull(message = "Choose your ward.") Long wardId,
            @NotBlank(message = "Give the complaint a short title.")
            @Size(min = 5, max = 150, message = "Use 5 to 150 characters.") String title,
            @NotBlank(message = "Describe the problem.")
            @Size(min = 10, max = 4000, message = "Use 10 to 4000 characters.") String description,
            @NotBlank(message = "Say where the problem is.")
            @Size(min = 3, max = 255, message = "Use 3 to 255 characters.") String locationText) {
    }

    /** A row in "my complaints". */
    public record ComplaintSummary(Long id, String ticketNo, String title, String categoryName, int wardNo,
                                   ComplaintStatus status, String statusLabel, SlaStatus slaStatus,
                                   String slaStatusLabel, Instant createdAt) {
    }

    /**
     * One complaint as its reporter or a staff member sees it. {@code staff} is filled only for municipal users:
     * citizens never see staff names, and nobody but staff sees the reporter's contact details.
     */
    public record ComplaintDetail(Long id, String ticketNo, String title, String description, String locationText,
                                  String categoryName, String departmentName, int wardNo, String wardName,
                                  Priority priority, ComplaintStatus status, String statusLabel,
                                  SlaStatus slaStatus, String slaStatusLabel, int slaRuleVersion,
                                  Instant firstResponseDueAt, Instant resolutionDueAt, Instant createdAt,
                                  long version, String parentTicketNo, List<PhotoResponse> photos,
                                  List<TimelineEntry> timeline, StaffView staff, SlaView sla, int escalationLevel,
                                  FeedbackView feedback, boolean canGiveFeedback) {
    }

    /**
     * The SLA clock now, for the countdown. Null in {@link ComplaintDetail} when no deadline is running.
     * {@code workingMinutesLeft} is negative when overdue; {@code officeHoursOnly} is false for a 24/7 rule.
     */
    public record SlaView(String deadline, Instant dueAt, int percentUsed, long workingMinutesLeft, boolean paused,
                          boolean officeHoursOnly) {
    }

    public record StaffView(String reporterName, String reporterEmail, String reporterPhone,
                            String assignedOfficerName, String assignedStaffName) {
    }

    public record PhotoResponse(Long id, AttachmentKind kind, String name, String url) {
    }

    /**
     * One history step. {@code by} is a name for staff viewers; citizens see "You", "Municipality staff" or
     * "System". {@code details} (who it was assigned to, and so on) is for staff only.
     */
    public record TimelineEntry(Instant at, String actionLabel, ComplaintStatus status, String statusLabel,
                                String note, String by, String details) {
    }

    /** What the filing call returns: 201 with the new complaint (or 200 with the earlier one for a repeated key). */
    public record FiledResponse(Long id, String ticketNo, boolean repeated, ComplaintDetail complaint) {
    }
}
