package com.gunasotrack.complaint.ticket;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a year's counter row in its own short transaction. A separate bean so that Spring's proxy applies
 * REQUIRES_NEW (a call from inside the same class would bypass it).
 */
@Component
public class TicketYearInitializer {

    private final TicketSequenceRepository sequences;

    public TicketYearInitializer(TicketSequenceRepository sequences) {
        this.sequences = sequences;
    }

    /**
     * Throws DataIntegrityViolationException if another request created the row first. Only this inner
     * transaction is rolled back then; the caller carries on.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void create(int year) {
        sequences.saveAndFlush(new TicketSequence(year));
    }
}
