package com.gunasotrack.complaint.attachment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    List<Attachment> findByComplaintIdOrderByIdAsc(Long complaintId);

    /** The attachment with its complaint and the complaint's parts the access check needs. */
    @Query("""
            select a from Attachment a
              join fetch a.complaint c join fetch c.reporter join fetch c.ward join fetch c.department
              left join fetch c.assignedStaff
             where a.id = :id
            """)
    Optional<Attachment> findWithComplaint(@Param("id") Long id);
}
