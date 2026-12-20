package com.gunasotrack.notification;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** A user's notifications, newest first, with the complaint's ticket number. */
    @Query(value = """
            select n from Notification n left join fetch n.complaint
             where n.user.id = :userId and (:unreadOnly = false or n.read = false)
             order by n.createdAt desc, n.id desc
            """,
            countQuery = """
            select count(n) from Notification n
             where n.user.id = :userId and (:unreadOnly = false or n.read = false)
            """)
    Page<Notification> findForUser(@Param("userId") Long userId, @Param("unreadOnly") boolean unreadOnly,
                                   Pageable pageable);

    long countByUserIdAndReadFalse(Long userId);

    /** Marks one of the user's own notifications read. 0 if it isn't theirs (or doesn't exist). */
    @Modifying
    @Query("update Notification n set n.read = true where n.id = :id and n.user.id = :userId")
    int markRead(@Param("id") Long id, @Param("userId") Long userId);

    @Modifying
    @Query("update Notification n set n.read = true where n.user.id = :userId and n.read = false")
    int markAllRead(@Param("userId") Long userId);

    /** Whether this kind of notification was already sent for the complaint since a moment (reminders). */
    boolean existsByComplaintIdAndTypeAndCreatedAtAfter(Long complaintId, NotificationType type, Instant after);
}
