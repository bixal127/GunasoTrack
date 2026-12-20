package com.gunasotrack.organisation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StaffAssignmentRepository extends JpaRepository<StaffAssignment, Long> {

    /** A user's active assignments, with ward and department loaded (no lazy loading later). */
    @Query("""
            select a from StaffAssignment a
              join fetch a.department d
              left join fetch a.ward w
             where a.user.id = :userId and a.active = true
             order by d.name, w.wardNo
            """)
    List<StaffAssignment> findActiveForUser(@Param("userId") Long userId);
}
