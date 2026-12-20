package com.gunasotrack.user;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Emails are stored in lower case: pass {@link User#normaliseEmail(String)} output. */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * Admin user list. Both filters are optional (null = no filter); {@code pattern} is a lower-case LIKE pattern
     * matched against name and email.
     */
    @Query("""
            select u from User u
             where (:role is null or u.role = :role)
               and (:pattern is null or lower(u.fullName) like :pattern or u.email like :pattern)
            """)
    Page<User> search(@Param("role") Role role, @Param("pattern") String pattern, Pageable pageable);

    /**
     * Everyone a complaint's updates go to on the citizen side: its reporter and followers, and the reporters and
     * followers of complaints merged into it (brief §12: they hear about the main complaint from then on).
     */
    @Query(nativeQuery = true, value = """
            select c.reporter_id from complaints c
             where c.id = :complaintId or (c.parent_id = :complaintId and c.status = 'MERGED')
            union
            select f.user_id from complaint_followers f join complaints c on c.id = f.complaint_id
             where c.id = :complaintId or (c.parent_id = :complaintId and c.status = 'MERGED')
            """)
    List<Long> findCitizenIdsFor(@Param("complaintId") Long complaintId);

    List<User> findByRoleAndActiveTrue(Role role);
}
