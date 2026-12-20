package com.gunasotrack.complaint.ticket;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The last ticket number handed out in a year. */
@Entity
@Table(name = "ticket_sequences")
public class TicketSequence {

    @Id
    @Column(name = "seq_year")
    private Integer year;

    @Column(nullable = false)
    private int lastNumber;

    protected TicketSequence() {
    }

    public TicketSequence(int year) {
        this.year = year;
        this.lastNumber = 0;
    }

    /** Only call this on a row read with a lock, so no other transaction can take the same number. */
    int takeNext() {
        return ++lastNumber;
    }

    public Integer getYear() { return year; }
    public int getLastNumber() { return lastNumber; }
}
