package com.gunasotrack.integration;

import com.gunasotrack.complaint.ComplaintService;
import com.gunasotrack.complaint.api.ComplaintDtos.FileComplaintRequest;
import com.gunasotrack.complaint.domain.Priority;
import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.Ward;
import com.gunasotrack.sla.Category;
import com.gunasotrack.sla.CategoryRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaRuleRepository;
import com.gunasotrack.support.IntegrationTest;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Email with MAIL_ENABLED=true and the mail server replaced by a mock: sent after commit on another thread, never
 * for a rolled-back change, and a broken mail server doesn't undo the change.
 */
@TestPropertySource(properties = {"app.mail.enabled=true", "app.base-url=https://gunasotrack.example"})
class NotificationMailIntegrationTest extends IntegrationTest {

    @MockitoBean
    private JavaMailSender mailSender;
    @Autowired
    private CategoryRepository categories;
    @Autowired
    private SlaRuleRepository slaRules;
    @Autowired
    private StaffAssignmentRepository assignments;
    @Autowired
    private ComplaintService complaintService;
    @Autowired
    private ComplaintRepository complaints;
    @Autowired
    private ComplaintNotifications notifications;
    @Autowired
    private TransactionTemplate transactions;

    private Ward ward;
    private Category category;
    private User citizen;
    private User officer;

    @BeforeEach
    void setUp() {
        reset(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        ward = createWard();
        Department department = createDepartment();
        citizen = createUser(Role.CITIZEN);
        officer = createUser(Role.WARD_OFFICER);
        assignments.save(StaffAssignment.officer(officer, ward, department));
        category = categories.save(new Category("Category " + UUID.randomUUID(), department, Priority.HIGH));
        slaRules.save(new SlaRule(category, 1, Priority.HIGH, Duration.ofHours(4), Duration.ofHours(14), false,
                Instant.now(), null, Instant.now()));
    }

    private long file() {
        return complaintService.file(new FileComplaintRequest(category.getId(), ward.getId(), "Street light out",
                "The light has been off for a week.", "Main road"), List.of(), null, citizen.getId()).id();
    }

    @Test
    void afterCommitEachRecipientGetsAnEmailWithALink() throws Exception {
        long id = file();
        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(5000).times(2)).send(sent.capture());

        MimeMessage toCitizen = sent.getAllValues().stream()
                .filter(m -> recipient(m).equals(citizen.getEmail())).findFirst().orElseThrow();
        assertThat(toCitizen.getSubject()).endsWith(": complaint received");
        assertThat(sent.getAllValues()).extracting(NotificationMailIntegrationTest::recipient)
                .containsExactlyInAnyOrder(citizen.getEmail(), officer.getEmail());
        assertThat(html(toCitizen)).contains("https://gunasotrack.example/complaints/" + id)
                .contains("We received your complaint");
    }

    @Test
    void noEmailForAChangeThatIsRolledBack() {
        long id = file();
        verify(mailSender, timeout(5000).times(2)).send(any(MimeMessage.class));
        clearInvocations(mailSender);

        transactions.executeWithoutResult(tx -> {
            notifications.transition(complaints.findById(id).orElseThrow(), ComplaintAction.START_WORK, null, null);
            tx.setRollbackOnly();
        });
        verify(mailSender, after(1000).never()).send(any(MimeMessage.class));
    }

    @Test
    void aBrokenMailServerDoesNotUndoTheChange() {
        doThrow(new MailSendException("Connection refused")).when(mailSender).send(any(MimeMessage.class));
        long id = file();   // would throw if sending happened inside the filing
        verify(mailSender, timeout(5000).times(2)).send(any(MimeMessage.class));
        assertThat(complaints.findById(id)).isPresent();
    }

    private static String recipient(MimeMessage message) {
        try {
            return message.getRecipients(Message.RecipientType.TO)[0].toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The HTML part, wherever Spring nested it (mixed, then related, then alternative). */
    private static String html(MimeMessage message) throws Exception {
        message.saveChanges();   // sets each part's Content-Type header, as sending would
        String found = findHtml(message.getContent());
        if (found == null) {
            throw new AssertionError("no HTML part");
        }
        return found;
    }

    private static String findHtml(Object content) throws Exception {
        if (content instanceof jakarta.mail.Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                jakarta.mail.BodyPart part = multipart.getBodyPart(i);
                String found = part.isMimeType("text/html") ? (String) part.getContent() : findHtml(part.getContent());
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
