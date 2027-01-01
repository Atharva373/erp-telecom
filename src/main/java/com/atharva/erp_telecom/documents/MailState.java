package com.atharva.erp_telecom.documents;

import java.time.Instant;

/**
 * How far the mail of a document has come.
 *
 * @param nextAttemptOn only while it waits
 * @param lastError     why the last attempt failed
 */
public record MailState(MailStatus status, int attempts, Instant nextAttemptOn, String sentTo, Instant sentOn, String lastError) {

    static MailState of(DocumentMailEntity mail) {
        return new MailState(mail.getStatus(), mail.getAttempts(),
                mail.getStatus() == MailStatus.WAITING ? mail.getNextAttemptOn() : null, mail.getSentTo(), mail.getSentOn(),
                mail.getLastError());
    }
}
