package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.receivables.PaymentMatcher.Match;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocationEntity, Long> {

    /** What every payment of a billing account pays now, per invoice. */
    @Query("""
        SELECT new com.atharva.erp_telecom.receivables.PaymentMatcher$Match(a.paymentId, a.invoiceId, SUM(a.amount))
        FROM PaymentAllocationEntity a
        WHERE a.paymentId IN (SELECT p.id FROM PaymentEntity p WHERE p.financeProfileId = :billingAccountId)
        GROUP BY a.paymentId, a.invoiceId
        HAVING SUM(a.amount) <> 0
    """)
    List<Match> findMatched(Long billingAccountId);

    @Query("""
        SELECT new com.atharva.erp_telecom.receivables.PaymentResponse$PaidInvoice(i.invoiceNumber, SUM(a.amount))
        FROM PaymentAllocationEntity a JOIN InvoiceEntity i ON i.invoiceId = a.invoiceId
        WHERE a.paymentId = :paymentId
        GROUP BY i.invoiceId, i.invoiceNumber
        HAVING SUM(a.amount) <> 0
        ORDER BY i.invoiceId
    """)
    List<PaymentResponse.PaidInvoice> findPaidBy(Long paymentId);

    @Query("SELECT COALESCE(SUM(a.amount), 0) FROM PaymentAllocationEntity a WHERE a.invoiceId = :invoiceId")
    BigDecimal sumPaid(Long invoiceId);

    /** Billing accounts with unused money next to an open invoice. Normally none: it is matched right away. */
    @Query(value = """
        SELECT p.finance_profile_id
        FROM payment p
        LEFT JOIN (SELECT payment_id, SUM(amount) AS used FROM payment_allocation GROUP BY payment_id) a ON a.payment_id = p.id
        WHERE p.reversed_on IS NULL AND p.amount > COALESCE(a.used, 0)
          AND EXISTS (SELECT 1 FROM invoice i
                      WHERE i.finance_profile_id = p.finance_profile_id AND i.status = 'POSTED'
                        AND i.total_amount > (SELECT COALESCE(SUM(c.total_amount), 0) FROM credit_note c WHERE c.invoice_id = i.invoice_id)
                                           + (SELECT COALESCE(SUM(x.amount), 0) FROM payment_allocation x WHERE x.invoice_id = i.invoice_id))
        GROUP BY p.finance_profile_id
        ORDER BY p.finance_profile_id
    """, nativeQuery = true)
    List<Long> findAccountsToMatch();
}
