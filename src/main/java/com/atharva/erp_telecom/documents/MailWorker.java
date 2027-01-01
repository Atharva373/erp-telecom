package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import jakarta.annotation.PreDestroy;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sends the waiting mails, one after the other. A crash after the mail server took a mail and before it is marked SENT
 * sends it twice; both carry the same Message-ID, so many mail programs show one.
 *
 * <p>It has a thread of its own: on the one that the nightly jobs share, a long queue would hold up the next bill run.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "photon.mail.enabled", havingValue = "true")
public class MailWorker {

    private final DocumentMails mails;
    private final DocumentFiles files;
    private final MailTexts texts;
    private final JavaMailSender sender;
    private final String from;
    private final Duration every;
    private final ScheduledExecutorService thread =
            Executors.newSingleThreadScheduledExecutor(task -> new Thread(task, "mail"));

    public MailWorker(DocumentMails mails, DocumentFiles files, MailTexts texts, JavaMailSender sender,
                      @Value("${photon.mail.from}") String from, @Value("${photon.mail.every}") Duration every) {
        if (!from.matches("[^@\\s]+@[^@\\s]+")) {
            throw new IllegalStateException("photon.mail.enabled=true needs photon.mail.from, the address that mails come from");
        }
        this.mails = mails;
        this.files = files;
        this.texts = texts;
        this.sender = sender;
        this.from = from;
        this.every = every;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        thread.scheduleWithFixedDelay(this::sendAllDue, every.toMillis(), every.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Lets the mail that is on its way arrive, so that it is not sent again after the restart. */
    @PreDestroy
    public void stop() throws InterruptedException {
        thread.shutdown();
        thread.awaitTermination(20, TimeUnit.SECONDS);
    }

    public void sendAllDue() {
        try {
            Optional<DocumentMails.Attempt> next;
            while (!thread.isShutdown() && (next = mails.take()).isPresent()) {
                send(next.get());
            }
        } catch (RuntimeException e) {
            // An exception here would end the schedule. The database may be back at the next turn.
            log.error("The mail worker stopped early; it goes on in {}", every, e);
        }
    }

    private void send(DocumentMails.Attempt attempt) {
        if (attempt.to() == null) {
            mails.noAddress(attempt);
            log.warn("{} not mailed: the customer has no e-mail address", attempt.number());
            return;
        }
        try {
            sender.send(message(attempt));
        } catch (Exception e) {
            mails.failed(attempt, reason(e));
            log.warn("{} not mailed in attempt {}: {}", attempt.number(), attempt.attempt(), reason(e));
            return;
        }
        mails.sent(attempt);
        log.info("{} mailed", attempt.number());   // the address is personal and stays out of the log
    }

    private MimeMessage message(DocumentMails.Attempt attempt) throws MessagingException, UnsupportedEncodingException {
        MailTexts.Text text = texts.of(attempt.kind(), attempt.number());
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(from, text.sender());
        helper.setTo(attempt.to());
        helper.setSubject(text.subject());
        helper.setText(text.body());
        helper.addAttachment(attempt.number() + ".pdf", new ByteArrayResource(files.pdf(attempt.kind(), attempt.number())),
                "application/pdf");
        message.setHeader("Message-ID", messageId(attempt.kind(), attempt.number(), attempt.sending()));
        return message;
    }

    /** The same for every attempt, and a new one when someone sends the document again. */
    private String messageId(DocumentKind kind, String number, int sending) {
        return "<%s.%s.%d@%s>".formatted(kind.name().toLowerCase(Locale.ROOT), number, sending, from.substring(from.indexOf('@') + 1));
    }

    private static String reason(Exception e) {
        Throwable cause = e;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }
}
