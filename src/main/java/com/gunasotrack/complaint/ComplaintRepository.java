package com.gunasotrack.complaint;

import com.gunasotrack.complaint.domain.Complaint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ComplaintRepository extends JpaRepository<Complaint, Long> {

    /** One complaint with everything its detail view shows, in a single query. */
    @Query("""
            select c from Complaint c
              join fetch c.ward join fetch c.category join fetch c.department
              join fetch c.reporter join fetch c.slaRule
              left join fetch c.assignedOfficer left join fetch c.assignedStaff
             where c.id = :id
            """)
    Optional<Complaint> findDetail(@Param("id") Long id);

    @Query("""
            select c from Complaint c
              join fetch c.ward join fetch c.category join fetch c.department
             where c.ticketNo = :ticketNo
            """)
    Optional<Complaint> findByTicketNo(@Param("ticketNo") String ticketNo);

    /** A citizen's own complaints, newest first. */
    @Query(value = """
            select c from Complaint c join fetch c.ward join fetch c.category
             where c.reporter.id = :reporterId
             order by c.createdAt desc, c.id desc
            """,
            countQuery = "select count(c) from Complaint c where c.reporter.id = :reporterId")
    Page<Complaint> findByReporter(@Param("reporterId") Long reporterId, Pageable pageable);
}
