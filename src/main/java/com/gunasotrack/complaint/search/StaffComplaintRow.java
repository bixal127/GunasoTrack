package com.gunasotrack.complaint.search;

import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.sla.SlaStatus;

import java.time.Instant;

/**
 * One row of the staff list. {@code dueAt} is the deadline running now: first response until someone responded,
 * then the fix (design D5). No reporter details: those are on the complaint's page.
 */
public record StaffComplaintRow(Long id, String ticketNo, String title, String categoryName, String departmentName,
                                int wardNo, Priority priority, ComplaintStatus status, String statusLabel,
                                SlaStatus slaStatus, String slaStatusLabel, int escalationLevel, Instant dueAt,
                                String assignedStaffName, Instant createdAt) {
}
