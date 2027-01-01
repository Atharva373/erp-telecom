package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.billing.DocumentIssued;
import com.atharva.erp_telecom.billing.DocumentKind;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The list of mails to send. Every method is one short transaction; the sending itself happens outside. */
@Slf4j
@Service
public class DocumentMails {

    /** How long after a failed attempt the next one comes. After the last, the mail is FAILED. */
    static final List<Duration> DELAYS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
            Duration.ofMinutes(120));
    private static final int MAX_ATTEMPTS = DELAYS.size() + 1;
    /** An attempt that has said nothing for this long has crashed, and another may start. */
    static final Duration ATTEMPT_LIMIT = Duration.ofMinutes(5);
    private static final int ERROR_LENGTH = 500;

    private final DocumentMailRepository mails;
    private final BillingAccountRepository billingAccounts;
    private final Clock clock;
    private final boolean enabled;

    public DocumentMails(DocumentMailRepository mails, BillingAccountRepository billingAccounts, Clock ledgerClock,
                         @Value("${photon.mail.enabled}") boolean enabled) {
        this.mails = mails;
        this.billingAccounts = billingAccounts;
        this.clock = ledgerClock;
        this.enabled = enabled;
    }

    /** One attempt to send a document. to is null when the customer has no address. */
    record Attempt(Long id, DocumentKind kind, String number, int sending, int attempt, String to) {
    }

    /** In the transaction that issues the document, so that no mail gets lost and none goes out for nothing. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void note(DocumentIssued issued) {
        mails.addOnce(issued.kind().name(), issued.number(), issued.financeProfileId(),
                (enabled ? MailStatus.WAITING : MailStatus.OFF).name(), clock.instant());
    }

    /** Takes the next mail that is due. Until ATTEMPT_LIMIT nobody else takes it. */
    @Transactional
    Optional<Attempt> take() {
        Instant now = clock.instant();
        int unfinished = mails.giveUpUnfinished(now, MAX_ATTEMPTS);
        if (unfinished > 0) {
            log.warn("{} mails FAILED, because their last attempt did not finish", unfinished);
        }
        return mails.findDue(now, MAX_ATTEMPTS).map(mail -> {
            mail.setAttempts(mail.getAttempts() + 1);
            mail.setNextAttemptOn(now.plus(ATTEMPT_LIMIT));
            String to = billingAccounts.findById(mail.getFinanceProfileId())
                    .map(account -> account.getBusinessEntity().getEmail()).filter(e -> !e.isBlank()).orElse(null);
            return new Attempt(mail.getId(), mail.getKind(), mail.getNumber(), mail.getSending(), mail.getAttempts(), to);
        });
    }

    @Transactional
    void sent(Attempt a) {
        mails.sent(a.id(), a.sending(), a.to(), clock.instant());
    }

    @Transactional
    void noAddress(Attempt a) {
        mails.notSent(a.id(), a.sending(), a.attempt(), MailStatus.NO_ADDRESS, null, clock.instant());
    }

    @Transactional
    void failed(Attempt a, String reason) {
        boolean last = a.attempt() >= MAX_ATTEMPTS;
        Instant next = last ? clock.instant() : clock.instant().plus(DELAYS.get(a.attempt() - 1));
        String error = reason == null ? "Unknown" : reason.substring(0, Math.min(reason.length(), ERROR_LENGTH));
        mails.notSent(a.id(), a.sending(), a.attempt(), last ? MailStatus.FAILED : MailStatus.WAITING, error, next);
    }

    /** Someone asks for it, also for a document from before there was any mail. */
    @Transactional
    public DocumentMailEntity sendAgain(DocumentKind kind, String number, Long financeProfileId) {
        if (!enabled) {
            throw new ConflictException("Mail is switched off (photon.mail.enabled)");
        }
        mails.addOnce(kind.name(), number, financeProfileId, MailStatus.WAITING.name(), clock.instant());
        DocumentMailEntity mail = mails.findForUpdate(kind, number).orElseThrow();
        // A second click changes nothing while the first one still waits.
        if (mail.getStatus() != MailStatus.WAITING || mail.getAttempts() > 0) {
            mail.setStatus(MailStatus.WAITING);
            mail.setSending(mail.getSending() + 1);
            mail.setAttempts(0);
            mail.setNextAttemptOn(clock.instant());
            mail.setLastError(null);
        }
        return mail;
    }
}
