package com.gunasotrack.complaint;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, String> {

    @Query("select k from IdempotencyKey k join fetch k.user join fetch k.complaint where k.key = :key")
    Optional<IdempotencyKey> findWithComplaint(@Param("key") String key);
}
