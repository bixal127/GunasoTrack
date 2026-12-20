package com.gunasotrack.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Locale;

/**
 * Sends notification emails (brief §11): off unless {@code MAIL_ENABLED=true}. {@link #send} runs on another
 * thread ({@code @Async}) and is only called after the change has committed, so a slow or broken mail server can
 * never hold up or undo a change. A failure is logged (ticket number only, no addresses) and otherwise ignored:
 * the in-app notification is already saved.
 */
@Component
public class MailNotifier {

    private static final Logger log = LoggerFactory.getLogger(MailNotifier.class);

    /** Everything one email needs, read from the database before the transaction ended. */
    public record Mail(String to, String recipientName, String subject, String message, String link,
                       String linkLabel) {
    }

    private final ObjectProvider<JavaMailSender> sender;
    private final TemplateEngine templates;
    private final boolean enabled;
    private final String from;

    public MailNotifier(ObjectProvider<JavaMailSender> sender, TemplateEngine templates,
                        @Value("${app.mail.enabled}") boolean enabled, @Value("${app.mail.from}") String from) {
        this.sender = sender;
        this.templates = templates;
        this.enabled = enabled;
        this.from = from;
    }

    public boolean isEnabled() {
        return enabled && sender.getIfAvailable() != null;
    }

    @Async
    public void send(Mail mail) {
        JavaMailSender mailSender = sender.getIfAvailable();
        if (!enabled || mailSender == null) {
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(mail.to());
            helper.setSubject(mail.subject());
            helper.setText(plainText(mail), html(mail));
            mailSender.send(message);
        } catch (MailException | MessagingException e) {
            log.warn("Email \"{}\" was not sent: {}", mail.subject(), e.getMessage());
        }
    }

    private String html(Mail mail) {
        Context context = new Context(Locale.ENGLISH);
        context.setVariable("mail", mail);
        return templates.process("mail/notification", context);
    }

    private static String plainText(Mail mail) {
        return "Hello " + mail.recipientName() + ",\n\n" + mail.message() + "\n\n" + mail.linkLabel() + ": "
                + mail.link() + "\n\n-- \nGunasoTrack. You get this email because of your complaint or your work on it.\n";
    }
}
