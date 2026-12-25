package com.atharva.erp_telecom.receivables;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<PaymentEntity, Long> {

    Optional<PaymentEntity> findByActiveReference(String activeReference);

    Optional<PaymentEntity> findByPaymentNumber(String paymentNumber);

    List<PaymentEntity> findByFinanceProfileIdOrderById(Long financeProfileId);
}
