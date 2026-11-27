package com.storage.payment.repository;

import com.storage.payment.entity.RefundDeduction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface RefundDeductionRepository extends JpaRepository<RefundDeduction, Long> {

    List<RefundDeduction> findByRefundRequestIdOrderByIdAsc(Long refundRequestId);

    List<RefundDeduction> findByRefundRequestIdInOrderByIdAsc(Collection<Long> refundRequestIds);
}
