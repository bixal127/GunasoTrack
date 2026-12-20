package com.gunasotrack.complaint.duplicate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ComplaintFollowerRepository extends JpaRepository<ComplaintFollower, ComplaintFollower.Key> {

    boolean existsByComplaintIdAndUserId(Long complaintId, Long userId);

    long countByComplaintId(Long complaintId);

    long countByUserId(Long userId);

    /** Ids of the complaints a citizen follows, most recently followed first. */
    @Query("select f.complaintId from ComplaintFollower f where f.userId = :userId order by f.createdAt desc")
    List<Long> findComplaintIdsFollowedBy(@Param("userId") Long userId);

    /** Of these complaints, the ones this citizen follows (to mark search results). */
    @Query("select f.complaintId from ComplaintFollower f where f.userId = :userId and f.complaintId in :ids")
    List<Long> findFollowedAmong(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);
}
