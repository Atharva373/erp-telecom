package com.atharva.erp_telecom.salesorder.persistence.repository;

import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order,Long> {

    Page<Order> findByBusinessEntityBusinessEntityId(Long customerId, Pageable page);

    /** Locks the order until commit, so two actions on it run one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.orderId = :orderId")
    Optional<Order> findByIdForUpdate(Long orderId);
}
