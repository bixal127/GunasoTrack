package com.gunasotrack.sla;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HolidayRepository extends JpaRepository<Holiday, Long> {

    boolean existsByDate(LocalDate date);

    List<Holiday> findByDateBetweenOrderByDateAsc(LocalDate from, LocalDate to);

    List<Holiday> findAllByOrderByDateAsc();
}
