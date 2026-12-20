package com.gunasotrack.sla;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcType;
import org.hibernate.type.descriptor.jdbc.LocalTimeJdbcType;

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

    // Times of day are stored exactly as written (10:00 stays 10:00). Without LocalTimeJdbcType, the UTC
    // setting for timestamps would shift them by the server's offset from UTC.
    @JdbcType(LocalTimeJdbcType.class)
    private LocalTime openTime;

    @JdbcType(LocalTimeJdbcType.class)
    private LocalTime closeTime;

    @Column(nullable = false)
    private boolean working;

    protected OfficeHours() {
    }

    /** A closed day has no times. */
    public void update(boolean working, LocalTime openTime, LocalTime closeTime) {
        this.working = working;
        this.openTime = working ? openTime : null;
        this.closeTime = working ? closeTime : null;
    }

    public Long getId() { return id; }
    public DayOfWeek getDay() { return DayOfWeek.of(dayOfWeek); }
    public LocalTime getOpenTime() { return openTime; }
    public LocalTime getCloseTime() { return closeTime; }
    public boolean isWorking() { return working; }
}
