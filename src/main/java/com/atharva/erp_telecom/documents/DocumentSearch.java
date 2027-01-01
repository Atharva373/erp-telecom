package com.atharva.erp_telecom.documents;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.List;
import java.util.Optional;

/** Lists of invoices and credit notes, newest first. SQL, because each row adds up other tables. */
@Repository
@RequiredArgsConstructor
public class DocumentSearch {

    /** Invoices from before slice 15 have no name of their own. */
    private static final String NAME = """
            COALESCE(i.customer_name, CASE WHEN b.entity_type = 'ENTERPRISE' THEN b.legal_name
                                           ELSE concat_ws(' ', b.first_name, b.last_name) END)""";

    private static final String INVOICES = """
            FROM (SELECT i.invoice_id, i.invoice_number, i.invoice_date::date AS invoice_date, i.due_date,
                         i.finance_profile_id AS billing_account_id, i.business_entity_id AS customer_id, %s AS customer_name,
                         i.company_code, i.currency_code, i.total_amount, i.status,
                         (SELECT COALESCE(SUM(c.total_amount), 0) FROM credit_note c WHERE c.invoice_id = i.invoice_id) AS credited,
                         (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a WHERE a.invoice_id = i.invoice_id) AS paid,
                         m.status AS mail
                  FROM invoice i
                  JOIN business_entity b ON b.business_entity_id = i.business_entity_id
                  LEFT JOIN document_mail m ON m.kind = 'INVOICE' AND m.number = i.invoice_number
                  WHERE i.finance_profile_id IS NOT NULL) d
            WHERE (:billingAccountId::bigint IS NULL OR billing_account_id = :billingAccountId)
              AND (:search = '' OR invoice_number ILIKE :like OR customer_name ILIKE :like)
              AND (NOT :onlyOpen OR total_amount - credited - paid > 0)""".formatted(NAME);

    private static final String CREDIT_NOTES = """
            FROM (SELECT c.id, c.credit_note_number, c.posting_date::date AS credit_note_date, i.invoice_number,
                         c.finance_profile_id AS billing_account_id, i.business_entity_id AS customer_id, %s AS customer_name,
                         c.company_code, c.currency_code, c.amount, c.cgst_amount, c.sgst_amount, c.igst_amount, c.total_amount,
                         m.status AS mail
                  FROM credit_note c
                  JOIN invoice i ON i.invoice_id = c.invoice_id
                  JOIN business_entity b ON b.business_entity_id = i.business_entity_id
                  LEFT JOIN document_mail m ON m.kind = 'CREDIT_NOTE' AND m.number = c.credit_note_number) d
            WHERE (:billingAccountId::bigint IS NULL OR billing_account_id = :billingAccountId)
              AND (:search = '' OR credit_note_number ILIKE :like OR invoice_number ILIKE :like OR customer_name ILIKE :like)"""
            .formatted(NAME);

    private final JdbcClient jdbc;

    /** What to look for. search is a part of a number or of the customer's name; empty finds everything. */
    public record Filter(String search, Long billingAccountId, boolean onlyOpen, int page, int size) {
    }

    public record Found<T>(List<T> rows, long total) {
    }

    public Found<InvoiceRow> invoices(Filter filter) {
        return find("*, total_amount - credited - paid AS open", INVOICES, "invoice_date DESC, invoice_id DESC", filter, InvoiceRow.class);
    }

    public Found<CreditNoteRow> creditNotes(Filter filter) {
        return find("*", CREDIT_NOTES, "credit_note_date DESC, id DESC", filter, CreditNoteRow.class);
    }

    public Optional<InvoiceRow> invoice(String number) {
        return one("*, total_amount - credited - paid AS open", INVOICES + " AND invoice_number = :number", number, InvoiceRow.class);
    }

    public Optional<CreditNoteRow> creditNote(String number) {
        return one("*", CREDIT_NOTES + " AND credit_note_number = :number", number, CreditNoteRow.class);
    }

    public List<CreditNoteRow> creditNotesOf(String invoiceNumber) {
        return with("SELECT * " + CREDIT_NOTES + " AND invoice_number = :number ORDER BY id", everything())
                .param("number", invoiceNumber).query(CreditNoteRow.class).list();
    }

    private <T> Found<T> find(String columns, String from, String order, Filter filter, Class<T> type) {
        List<T> rows = with("SELECT " + columns + " " + from + " ORDER BY " + order + " LIMIT :size OFFSET :skip", filter)
                .param("size", filter.size()).param("skip", (long) filter.page() * filter.size()).query(type).list();
        return new Found<>(rows, with("SELECT COUNT(*) " + from, filter).query(Long.class).single());
    }

    private <T> Optional<T> one(String columns, String from, String number, Class<T> type) {
        return with("SELECT " + columns + " " + from, everything()).param("number", number).query(type).optional();
    }

    private static Filter everything() {
        return new Filter("", null, false, 0, 1);
    }

    private JdbcClient.StatementSpec with(String sql, Filter filter) {
        String search = filter.search().strip();
        // % and _ are letters here, not wildcards.
        String like = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.sql(sql).param("billingAccountId", filter.billingAccountId(), Types.BIGINT)
                .param("search", search).param("like", like).param("onlyOpen", filter.onlyOpen());
    }
}
