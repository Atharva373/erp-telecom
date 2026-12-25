package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.billing.BillingAccountService;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/** What customers owe. Worked out from invoices, credit notes and payments every time, never stored. */
@Service
@RequiredArgsConstructor
public class ReceivablesService {

    // Money that is not used for an invoice.
    private static final String UNUSED = """
            SELECT COALESCE(SUM(p.amount - COALESCE(a.used, 0)), 0)
            FROM payment p
            LEFT JOIN (SELECT payment_id, SUM(amount) AS used FROM payment_allocation GROUP BY payment_id) a ON a.payment_id = p.id
            WHERE p.finance_profile_id = :account AND p.reversed_on IS NULL
            """;

    private static final String OPEN_INVOICES = """
            SELECT * FROM (
                SELECT i.invoice_number, CAST(i.invoice_date AS date) AS invoice_date, i.due_date, i.total_amount AS total,
                       (SELECT COALESCE(SUM(c.total_amount), 0) FROM credit_note c WHERE c.invoice_id = i.invoice_id) AS credited,
                       (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a WHERE a.invoice_id = i.invoice_id) AS paid
                FROM invoice i
                WHERE i.finance_profile_id = :account AND i.status = 'POSTED'
            ) invoice
            WHERE total - credited - paid <> 0
            ORDER BY due_date, invoice_number
            """;

    private final BillingAccountService billingAccounts;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock ledgerClock;

    /** @param daysLate days after the due date, 0 until then */
    public record OpenInvoice(String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, BigDecimal total,
                              BigDecimal credited, BigDecimal paid, BigDecimal open, long daysLate) {
    }

    /** @param owes open invoices minus unused money; negative when the customer has paid too much */
    public record Balance(Long billingAccountId, String accountNumber, String currencyCode, BigDecimal owes,
                          BigDecimal overdue, BigDecimal unusedMoney, List<OpenInvoice> openInvoices) {
    }

    @Transactional(readOnly = true)
    public Balance balance(Long billingAccountId) {
        FinanceProfile account = billingAccounts.get(billingAccountId);
        LocalDate today = LocalDate.now(ledgerClock);
        List<OpenInvoice> open = jdbc.query(OPEN_INVOICES, Map.of("account", billingAccountId), (rs, n) -> {
            LocalDate due = rs.getObject("due_date", LocalDate.class);
            BigDecimal total = rs.getBigDecimal("total");
            BigDecimal credited = rs.getBigDecimal("credited");
            BigDecimal paid = rs.getBigDecimal("paid");
            return new OpenInvoice(rs.getString("invoice_number"), rs.getObject("invoice_date", LocalDate.class), due,
                    total, credited, paid, total.subtract(credited).subtract(paid),
                    Math.max(0, ChronoUnit.DAYS.between(due, today)));
        });
        BigDecimal unused = unusedMoney(billingAccountId);
        return new Balance(billingAccountId, account.getProfileCode(), account.getCurrencyCode(),
                sum(open).subtract(unused), sum(open.stream().filter(i -> i.daysLate() > 0).toList()), unused, open);
    }

    /** Also sees changes of the current transaction, as long as they are flushed. */
    public BigDecimal unusedMoney(Long billingAccountId) {
        return jdbc.queryForObject(UNUSED, Map.of("account", billingAccountId), BigDecimal.class);
    }

    private static BigDecimal sum(List<OpenInvoice> invoices) {
        return invoices.stream().map(OpenInvoice::open).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
