package com.atharva.erp_telecom.receivables;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<PaymentEntity, Long> {

    Optional<PaymentEntity> findByActiveReference(String activeReference);

    Optional<PaymentEntity> findByPaymentNumber(String paymentNumber);

    /** Without loading the payment, so that it can be read after the lock on its billing account. */
    @Query("SELECT p.financeProfileId FROM PaymentEntity p WHERE p.paymentNumber = :paymentNumber")
    Optional<Long> findBillingAccountId(String paymentNumber);

    List<PaymentEntity> findByFinanceProfileIdOrderById(Long financeProfileId);
}
