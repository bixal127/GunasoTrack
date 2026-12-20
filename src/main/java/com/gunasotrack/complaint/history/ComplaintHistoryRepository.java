package com.gunasotrack.complaint.history;

import com.gunasotrack.complaint.domain.ComplaintAction;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;

import java.util.List;

/**
 * Deliberately not a JpaRepository: it can add and read history rows, but has no update or delete methods.
 */
public interface ComplaintHistoryRepository extends Repository<ComplaintHistory, Long> {

    ComplaintHistory save(ComplaintHistory entry);

    /** A complaint's history, oldest first, with who did each step (one query). */
    @EntityGraph(attributePaths = "actor")
    List<ComplaintHistory> findByComplaintIdOrderByCreatedAtAscIdAsc(Long complaintId);

    boolean existsByComplaintIdAndAction(Long complaintId, ComplaintAction action);
}
