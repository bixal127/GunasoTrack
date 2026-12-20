package com.gunasotrack.complaint;

import com.gunasotrack.complaint.domain.Complaint;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ComplaintRepository extends JpaRepository<Complaint, Long> {

    /** One complaint with everything its detail view shows, in a single query. */
    @Query("""
            select c from Complaint c
              join fetch c.ward join fetch c.category join fetch c.department
              join fetch c.reporter join fetch c.slaRule
              left join fetch c.assignedOfficer left join fetch c.assignedStaff left join fetch c.parent
             where c.id = :id
            """)
    Optional<Complaint> findDetail(@Param("id") Long id);

    @Query("""
            select c from Complaint c
              join fetch c.ward join fetch c.category join fetch c.department join fetch c.slaRule
             where c.ticketNo = :ticketNo
            """)
    Optional<Complaint> findByTicketNo(@Param("ticketNo") String ticketNo);

    /** A citizen's own complaints, newest first. */
    @Query(value = """
            select c from Complaint c join fetch c.ward join fetch c.category join fetch c.slaRule
             where c.reporter.id = :reporterId
             order by c.createdAt desc, c.id desc
            """,
            countQuery = "select count(c) from Complaint c where c.reporter.id = :reporterId")
    Page<Complaint> findByReporter(@Param("reporterId") Long reporterId, Pageable pageable);

    /**
     * The complaint, with its row locked until the transaction ends ({@code SELECT ... FOR UPDATE}). Used for
     * transitions: a second person acting at the same moment waits, then sees the new version and gets 409.
     * Without the lock, both transactions held a shared lock (from inserting the history row, whose foreign key
     * points here) and then each waited for the other to update the row: a deadlock.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Complaint c where c.id = :id")
    Optional<Complaint> findForUpdate(@Param("id") Long id);

    /** Complaints merged into this one that are still waiting for it to close (design D8). */
    @Query("""
            select c from Complaint c
             where c.parent.id = :parentId and c.status = com.gunasotrack.complaint.domain.ComplaintStatus.MERGED
            """)
    List<Complaint> findMergedInto(@Param("parentId") Long parentId);
}
