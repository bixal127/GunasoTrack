package com.gunasotrack.complaint.workflow;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;

/** The few facts about a complaint that the state machine's rules need, so the machine stays plain Java. */
public record ComplaintSnapshot(ComplaintStatus status, int reopenCount, boolean appealed,
                                boolean resolutionRequested) {

    public static ComplaintSnapshot of(Complaint complaint) {
        return new ComplaintSnapshot(complaint.getStatus(), complaint.getReopenCount(), complaint.isAppealed(),
                complaint.getResolutionRequestedAt() != null);
    }
}
