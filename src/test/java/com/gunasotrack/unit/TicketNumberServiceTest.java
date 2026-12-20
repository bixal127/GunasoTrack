package com.gunasotrack.unit;

import com.gunasotrack.complaint.ticket.TicketNumberService;
import com.gunasotrack.complaint.ticket.TicketSequence;
import com.gunasotrack.complaint.ticket.TicketSequenceRepository;
import com.gunasotrack.complaint.ticket.TicketYearInitializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TicketNumberServiceTest {

    @Mock
    private TicketSequenceRepository sequences;

    @Test
    void ticketNumbersHaveTheYearAndSixDigits() {
        assertThat(TicketNumberService.format(2026, 123)).isEqualTo("GRV-2026-000123");
        assertThat(TicketNumberService.format(2027, 1)).isEqualTo("GRV-2027-000001");
        assertThat(TicketNumberService.format(2027, 999_999)).isEqualTo("GRV-2027-999999");
    }

    @Test
    void numbersCountUpFromTheLockedRow() {
        TicketSequence sequence = new TicketSequence(2026);
        when(sequences.existsById(2026)).thenReturn(true);
        when(sequences.findForUpdate(2026)).thenReturn(Optional.of(sequence));
        TicketNumberService service = new TicketNumberService(sequences, new TicketYearInitializer(sequences),
                Clock.systemUTC(), ZoneId.of("Asia/Kathmandu"));

        assertThat(service.next(2026)).isEqualTo("GRV-2026-000001");
        assertThat(service.next(2026)).isEqualTo("GRV-2026-000002");
        assertThat(sequence.getLastNumber()).isEqualTo(2);
    }
}
