package com.gunasotrack.complaint;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.sla.SlaStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ComplaintRepository extends JpaRepository<Complaint, Long>, JpaSpecificationExecutor<Complaint> {

    /** The staff list (Phase 9): one query for the page with what each row shows, and one to count. */
    @Override
    @EntityGraph(attributePaths = {"category", "ward", "department", "assignedStaff", "slaRule"})
    Page<Complaint> findAll(Specification<Complaint> spec, Pageable pageable);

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

    /** Open complaints of one category and ward filed since a moment: the candidates for "is this a duplicate?". */
    @Query("""
            select c from Complaint c
             where c.category.id = :categoryId and c.ward.id = :wardId and c.createdAt >= :since
               and c.status in (com.gunasotrack.complaint.domain.ComplaintStatus.NEW,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ASSIGNED,
                                com.gunasotrack.complaint.domain.ComplaintStatus.IN_PROGRESS,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ON_HOLD,
                                com.gunasotrack.complaint.domain.ComplaintStatus.REOPENED)
             order by c.createdAt desc
            """)
    List<Complaint> findRecentOpen(@Param("categoryId") Long categoryId, @Param("wardId") Long wardId,
                                   @Param("since") Instant since);

    /** Complaints with a deadline running: what the scheduler checks every few minutes. */
    @Query("""
            select c.id from Complaint c
             where c.status in (com.gunasotrack.complaint.domain.ComplaintStatus.NEW,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ASSIGNED,
                                com.gunasotrack.complaint.domain.ComplaintStatus.IN_PROGRESS,
                                com.gunasotrack.complaint.domain.ComplaintStatus.ON_HOLD,
                                com.gunasotrack.complaint.domain.ComplaintStatus.REOPENED)
             order by c.id
            """)
    List<Long> findIdsWithRunningDeadline();

    /** Resolved complaints the citizen hasn't confirmed or reopened since {@code before}: due for auto-close. */
    @Query("""
            select c.id from Complaint c
             where c.status = com.gunasotrack.complaint.domain.ComplaintStatus.RESOLVED and c.resolvedAt < :before
             order by c.id
            """)
    List<Long> findIdsResolvedBefore(@Param("before") Instant before);

    /**
     * Raises the escalation level, but only if it is still lower and nobody changed the complaint since it was read
     * ({@code version}). Returns 0 when another run or a person got there first: then nothing is escalated twice.
     * The version goes up, so a staff member's open page gets 409 instead of writing the old level back.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Complaint c
               set c.escalationLevel = :level, c.slaStatus = :slaStatus, c.version = c.version + 1
             where c.id = :id and c.version = :version and c.escalationLevel < :level
            """)
    int raiseEscalationLevel(@Param("id") Long id, @Param("version") long version, @Param("level") int level,
                             @Param("slaStatus") SlaStatus slaStatus);

    /**
     * Brings the stored SLA status up to date (design D12). The version is not raised: this is a cached reading,
     * and every transition recalculates it anyway, so open pages shouldn't get 409 because the clock moved.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Complaint c set c.slaStatus = :slaStatus where c.id = :id and c.slaStatus <> :slaStatus")
    int refreshSlaStatus(@Param("id") Long id, @Param("slaStatus") SlaStatus slaStatus);

    /** A citizen's own complaints in these statuses (their dashboard). */
    long countByReporterIdAndStatusIn(Long reporterId, Collection<ComplaintStatus> statuses);

    /** Complaints merged into this one that are still waiting for it to close (design D8). */
    @Query("""
            select c from Complaint c
             where c.parent.id = :parentId and c.status = com.gunasotrack.complaint.domain.ComplaintStatus.MERGED
            """)
    List<Complaint> findMergedInto(@Param("parentId") Long parentId);
}
