package com.gunasotrack.complaint.ticket;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Hands out ticket numbers such as GRV-2026-000123: one counter per year, never the same number twice.
 *
 * <p>The counter row is locked (SELECT ... FOR UPDATE) inside the filing transaction, so concurrent filings queue
 * on it. If the complaint is then rolled back, so is the counter: numbers are only used by saved complaints.
 * The first filing of a new year creates the row (normally done at startup); if two try at once, one insert
 * fails and both then lock the row that exists (design D10).
 */
@Service
public class TicketNumberService {

    private static final Logger log = LoggerFactory.getLogger(TicketNumberService.class);

    private final TicketSequenceRepository sequences;
    private final TicketYearInitializer yearInitializer;
    private final Clock clock;
    private final ZoneId zone;

    public TicketNumberService(TicketSequenceRepository sequences, TicketYearInitializer yearInitializer, Clock clock,
                               ZoneId zone) {
        this.sequences = sequences;
        this.yearInitializer = yearInitializer;
        this.clock = clock;
        this.zone = zone;
    }

    /**
     * Creates this year's and next year's counters at startup, so filings almost never need the "create the row"
     * path below (which takes a second database connection while the filing holds one).
     */
    @EventListener(ApplicationReadyEvent.class)
    public void prepareYears() {
        int year = LocalDate.now(clock.withZone(zone)).getYear();
        for (int y : new int[]{year, year + 1}) {
            if (!sequences.existsById(y)) {
                try {
                    yearInitializer.create(y);
                    log.info("Created the ticket number counter for {}", y);
                } catch (DataIntegrityViolationException e) {
                    // Another instance created it at the same moment.
                }
            }
        }
    }

    /** Must run inside the transaction that saves the complaint. */
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(int year) {
        // Check with a plain read first. A locking read of a row that doesn't exist yet would lock the gap where it
        // belongs (InnoDB), and the insert below, on another connection, would then wait for us forever.
        if (!sequences.existsById(year)) {
            try {
                yearInitializer.create(year);
            } catch (DataIntegrityViolationException e) {
                // Another filing created this year's row a moment ago: use theirs.
            }
        }
        TicketSequence sequence = sequences.findForUpdate(year).orElseThrow();
        return format(year, sequence.takeNext());
    }

    public static String format(int year, int number) {
        return "GRV-%d-%06d".formatted(year, number);
    }
}
