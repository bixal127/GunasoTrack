package com.gunasotrack.complaint.escalation;

import org.springframework.data.repository.Repository;

import java.util.List;

/** Add and read only, like the history. */
public interface EscalationRepository extends Repository<Escalation, Long> {

    Escalation save(Escalation escalation);

    List<Escalation> findByComplaintIdOrderByLevelAsc(Long complaintId);
}
