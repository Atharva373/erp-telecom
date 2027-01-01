package com.atharva.erp_telecom.documents;

public enum MailStatus {
    /** To be sent, now or after a failed attempt. */
    WAITING,
    SENT,
    /** All attempts failed. Someone has to look at the reason and send it again. */
    FAILED,
    /** The customer has no e-mail address. */
    NO_ADDRESS,
    /** Mail was switched off when the document was issued. Switching it on later does not send old documents. */
    OFF
}
