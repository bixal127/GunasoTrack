package com.gunasotrack.sla;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OfficeHoursRepository extends JpaRepository<OfficeHours, Long> {

    List<OfficeHours> findAllByOrderByDayOfWeekAsc();
}
