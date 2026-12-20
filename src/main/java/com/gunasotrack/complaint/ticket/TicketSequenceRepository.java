package com.gunasotrack.complaint.ticket;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TicketSequenceRepository extends JpaRepository<TicketSequence, Integer> {

    /**
     * SELECT ... FOR UPDATE: the row stays locked until our transaction ends, so another filing waits here
     * and then sees our new number.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from TicketSequence s where s.year = :year")
    Optional<TicketSequence> findForUpdate(@Param("year") int year);
}
