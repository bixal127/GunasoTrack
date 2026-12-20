package com.gunasotrack.organisation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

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

    /** Every assignment of a user, active or not, for the admin screen. */
    @Query("""
            select a from StaffAssignment a
              join fetch a.department d
              left join fetch a.ward w
             where a.user.id = :userId
             order by a.active desc, d.name, w.wardNo
            """)
    List<StaffAssignment> findAllForUser(@Param("userId") Long userId);

    /** The existing row for this combination, if any (wardId null = department head row). */
    @Query("""
            select a from StaffAssignment a left join a.ward w
             where a.user.id = :userId and a.department.id = :departmentId
               and ((:wardId is null and w is null) or w.id = :wardId)
            """)
    Optional<StaffAssignment> findExisting(@Param("userId") Long userId, @Param("wardId") Long wardId,
                                          @Param("departmentId") Long departmentId);

    /** The active department head, if there is one. */
    @Query("""
            select a from StaffAssignment a join fetch a.user
             where a.department.id = :departmentId and a.role = com.gunasotrack.organisation.AssignmentRole.HEAD
               and a.active = true
            """)
    Optional<StaffAssignment> findActiveHead(@Param("departmentId") Long departmentId);

    /** The active ward officer for a department in a ward, if there is one. */
    @Query("""
            select a from StaffAssignment a join fetch a.user
             where a.ward.id = :wardId and a.department.id = :departmentId
               and a.role = com.gunasotrack.organisation.AssignmentRole.OFFICER and a.active = true
            """)
    Optional<StaffAssignment> findActiveOfficer(@Param("wardId") Long wardId, @Param("departmentId") Long departmentId);

    /** Is this user the active head of the department? */
    boolean existsByUserIdAndDepartmentIdAndRoleAndActiveTrue(Long userId, Long departmentId, AssignmentRole role);

    /** Does this user have an active assignment of this kind for the ward and department? */
    boolean existsByUserIdAndWardIdAndDepartmentIdAndRoleAndActiveTrue(Long userId, Long wardId, Long departmentId,
                                                                     AssignmentRole role);

    /** Active field staff for a department in a ward: who a complaint there may be assigned to. */
    @Query("""
            select a from StaffAssignment a join fetch a.user u
             where a.ward.id = :wardId and a.department.id = :departmentId
               and a.role = com.gunasotrack.organisation.AssignmentRole.FIELD_STAFF and a.active = true
               and u.active = true
             order by u.fullName
            """)
    List<StaffAssignment> findActiveFieldStaff(@Param("wardId") Long wardId, @Param("departmentId") Long departmentId);
}
