package com.gunasotrack.unit;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.sla.CalendarService;
import com.gunasotrack.sla.Holiday;
import com.gunasotrack.sla.HolidayRepository;
import com.gunasotrack.sla.OfficeHours;
import com.gunasotrack.sla.OfficeHoursRepository;
import com.gunasotrack.sla.api.SlaDtos.HolidayRequest;
import com.gunasotrack.sla.api.SlaDtos.OfficeDayRequest;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import com.gunasotrack.sla.api.SlaDtos.OfficeHoursUpdate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CalendarServiceTest {

    private static final LocalTime TEN = LocalTime.of(10, 0);
    private static final LocalTime FIVE_PM = LocalTime.of(17, 0);

    @Mock
    private OfficeHoursRepository officeHours;
    @Mock
    private HolidayRepository holidays;
    @Mock
    private BusinessCalendarProvider calendar;

    private CalendarService service;
    private List<OfficeHours> stored;

    @BeforeEach
    void setUp() {
        service = new CalendarService(officeHours, holidays, calendar);
        stored = IntStream.rangeClosed(1, 7).mapToObj(day -> {
            OfficeHours hours = BeanUtils.instantiateClass(OfficeHours.class);
            ReflectionTestUtils.setField(hours, "dayOfWeek", day);
            return hours;
        }).toList();
        lenient().when(officeHours.findAll()).thenReturn(stored);
        lenient().when(officeHours.findAllByOrderByDayOfWeekAsc()).thenReturn(stored);
    }

    /** Sunday to Friday 10:00-17:00, Saturday closed. */
    private static List<OfficeDayRequest> nepaliWeek() {
        List<OfficeDayRequest> days = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            boolean working = day != 6;
            days.add(new OfficeDayRequest(day, working, working ? TEN : null, working ? FIVE_PM : null));
        }
        return days;
    }

    @Test
    void aValidWeekIsSaved() {
        service.updateOfficeHours(new OfficeHoursUpdate(nepaliWeek()));

        assertThat(stored.get(5).isWorking()).isFalse();            // Saturday
        assertThat(stored.get(5).getOpenTime()).isNull();
        assertThat(stored.get(6).isWorking()).isTrue();             // Sunday
        assertThat(stored.get(6).getCloseTime()).isEqualTo(FIVE_PM);
    }

    @Test
    void atLeastOneDayMustBeOpen() {
        List<OfficeDayRequest> closed = IntStream.rangeClosed(1, 7)
                .mapToObj(day -> new OfficeDayRequest(day, false, null, null)).toList();

        assertThatThrownBy(() -> service.updateOfficeHours(new OfficeHoursUpdate(closed)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("At least one day");
    }

    @Test
    void anOpenDayMustCloseAfterItOpens() {
        List<OfficeDayRequest> week = nepaliWeek();
        week.set(0, new OfficeDayRequest(1, true, FIVE_PM, TEN));

        assertThatThrownBy(() -> service.updateOfficeHours(new OfficeHoursUpdate(week)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Monday");
    }

    @Test
    void anOpenDayNeedsBothTimes() {
        List<OfficeDayRequest> week = nepaliWeek();
        week.set(2, new OfficeDayRequest(3, true, TEN, null));

        assertThatThrownBy(() -> service.updateOfficeHours(new OfficeHoursUpdate(week)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("Wednesday");
    }

    @Test
    void everyDayMustAppearExactlyOnce() {
        List<OfficeDayRequest> week = nepaliWeek();
        week.set(6, new OfficeDayRequest(1, true, TEN, FIVE_PM));   // Monday twice, no Sunday

        assertThatThrownBy(() -> service.updateOfficeHours(new OfficeHoursUpdate(week)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("only appear once");
    }

    @Test
    void aNewHolidayRefreshesTheCachedCalendar() {
        // Outside a transaction AfterCommit runs at once; in the app it runs after the commit.
        when(holidays.save(any(Holiday.class))).thenAnswer(call -> call.getArgument(0));
        service.addHoliday(new HolidayRequest(LocalDate.of(2027, 4, 14), "New Year"));
        verify(calendar).refresh();
    }
}
