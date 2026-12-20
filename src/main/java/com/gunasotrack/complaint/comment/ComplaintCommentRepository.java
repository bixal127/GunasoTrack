package com.gunasotrack.complaint.comment;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Add and read only: no update or delete methods exist. */
public interface ComplaintCommentRepository extends Repository<ComplaintComment, Long> {

    ComplaintComment save(ComplaintComment comment);

    /** All comments of a complaint, oldest first, with their authors. */
    @Query("""
            select c from ComplaintComment c join fetch c.author
             where c.complaint.id = :complaintId
             order by c.createdAt, c.id
            """)
    List<ComplaintComment> findForComplaint(@Param("complaintId") Long complaintId);
}
