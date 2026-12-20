package com.gunasotrack.sla;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.ConflictException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.tx.AfterCommit;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import com.gunasotrack.sla.api.SlaDtos.HolidayRequest;
import com.gunasotrack.sla.api.SlaDtos.HolidayResponse;
import com.gunasotrack.sla.api.SlaDtos.OfficeDayRequest;
import com.gunasotrack.sla.api.SlaDtos.OfficeDayResponse;
import com.gunasotrack.sla.api.SlaDtos.OfficeHoursUpdate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The working calendar that SLA deadlines are counted in: office hours per weekday and public holidays.
 * Nothing about the week is hard-coded; everything here is edited by an administrator.
 */
@Service
@Transactional
public class CalendarService {

    private final OfficeHoursRepository officeHours;
    private final HolidayRepository holidays;
    private final BusinessCalendarProvider calendar;

    public CalendarService(OfficeHoursRepository officeHours, HolidayRepository holidays,
                           BusinessCalendarProvider calendar) {
        this.officeHours = officeHours;
        this.holidays = holidays;
        this.calendar = calendar;
    }

    @Transactional(readOnly = true)
    public List<OfficeDayResponse> officeHours() {
        return officeHours.findAllByOrderByDayOfWeekAsc().stream().map(OfficeDayResponse::from).toList();
    }

    /**
     * Replaces the whole week at once. Each of the seven days must appear exactly once, an open day needs a closing
     * time after its opening time, and at least one day must be open (with no working time at all, working-hour
     * deadlines could never be reached).
     */
    public List<OfficeDayResponse> updateOfficeHours(OfficeHoursUpdate update) {
        Map<Integer, OfficeDayRequest> byDay = update.days().stream()
                .collect(Collectors.toMap(OfficeDayRequest::dayOfWeek, Function.identity(), (a, b) -> {
                    throw new BusinessException("Each day of the week can only appear once.");
                }));
        if (byDay.size() != 7) {
            throw new BusinessException("Send all seven days of the week.");
        }
        for (OfficeDayRequest day : byDay.values()) {
            if (day.working() && (day.openTime() == null || day.closeTime() == null
                    || !day.closeTime().isAfter(day.openTime()))) {
                throw new BusinessException(dayName(day.dayOfWeek())
                        + ": an open day needs an opening time and a later closing time.");
            }
        }
        if (byDay.values().stream().noneMatch(OfficeDayRequest::working)) {
            throw new BusinessException("At least one day of the week must be a working day.");
        }

        for (OfficeHours hours : officeHours.findAll()) {
            OfficeDayRequest day = byDay.get(hours.getDay().getValue());
            hours.update(day.working(), day.openTime(), day.closeTime());
        }
        refreshCalendarAfterCommit();
        return officeHours();
    }

    /** All holidays, or only those of one year. */
    @Transactional(readOnly = true)
    public List<HolidayResponse> holidays(Integer year) {
        List<Holiday> list = year == null
                ? holidays.findAllByOrderByDateAsc()
                : holidays.findByDateBetweenOrderByDateAsc(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
        return list.stream().map(HolidayResponse::from).toList();
    }

    public HolidayResponse addHoliday(HolidayRequest request) {
        if (holidays.existsByDate(request.date())) {
            throw new ConflictException(request.date() + " is already a holiday.");
        }
        refreshCalendarAfterCommit();
        return HolidayResponse.from(holidays.save(new Holiday(request.date(), request.name().trim())));
    }

    /** Holidays are plain calendar entries (nothing refers to them), so they can really be deleted. */
    public void deleteHoliday(Long id) {
        Holiday holiday = holidays.findById(id).orElseThrow(() -> new NotFoundException("Holiday not found."));
        holidays.delete(holiday);
        refreshCalendarAfterCommit();
    }

    /** New deadlines use the change from now on; existing deadlines stay as they were calculated. */
    private void refreshCalendarAfterCommit() {
        AfterCommit.run(calendar::refresh);
    }

    private static String dayName(int isoDay) {
        return DayOfWeek.of(isoDay).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }
}
