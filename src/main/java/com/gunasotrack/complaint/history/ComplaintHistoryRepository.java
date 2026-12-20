package com.gunasotrack.complaint.history;

import org.springframework.data.repository.Repository;

import java.util.List;

/**
 * Deliberately not a JpaRepository: it can add and read history rows, but has no update or delete methods.
 */
public interface ComplaintHistoryRepository extends Repository<ComplaintHistory, Long> {

    ComplaintHistory save(ComplaintHistory entry);

    List<ComplaintHistory> findByComplaintIdOrderByCreatedAtAscIdAsc(Long complaintId);
}
