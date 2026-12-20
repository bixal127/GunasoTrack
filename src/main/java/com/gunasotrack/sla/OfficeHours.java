package com.gunasotrack.sla;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.LocalTime;

/** Office hours for one weekday, in the municipality's time zone (app.time-zone). */
@Entity
@Table(name = "office_hours")
public class OfficeHours {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ISO numbering: 1 = Monday ... 7 = Sunday. */
    @Column(nullable = false, unique = true)
    private int dayOfWeek;

    private LocalTime openTime;

    private LocalTime closeTime;

    @Column(nullable = false)
    private boolean working;

    protected OfficeHours() {
    }

    public Long getId() { return id; }
    public DayOfWeek getDay() { return DayOfWeek.of(dayOfWeek); }
    public LocalTime getOpenTime() { return openTime; }
    public LocalTime getCloseTime() { return closeTime; }
    public boolean isWorking() { return working; }
}
