package com.storage.payment.repository;

import com.storage.payment.entity.RefundRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefundRequest> findWithLockById(Long id);

    List<RefundRequest> findByRentalIdInOrderByCreatedAtDesc(Collection<Long> rentalIds);

    List<RefundRequest> findByRentalIdOrderByCreatedAtDesc(Long rentalId);

    List<RefundRequest> findByFacilityIdOrderByCreatedAtDesc(Long facilityId);

    boolean existsByPaymentAttemptIdAndStatusNot(Long paymentAttemptId, RefundRequest.Status status);

    boolean existsByRentalIdAndRefundTypeInAndStatusNot(
            Long rentalId,
            Collection<RefundRequest.RefundType> types,
            RefundRequest.Status status
    );

    @Query("""
            select coalesce(sum(r.netRefundAmount), 0)
            from RefundRequest r
            where r.rentalId = :rentalId
              and r.status <> com.storage.payment.entity.RefundRequest$Status.CANCELLED
            """)
    BigDecimal sumActiveRefundsByRentalId(@Param("rentalId") Long rentalId);

    @Query("""
            select coalesce(sum(r.netRefundAmount), 0)
            from RefundRequest r
            where r.paymentAttemptId = :attemptId
              and r.status = com.storage.payment.entity.RefundRequest$Status.COMPLETED
            """)
    BigDecimal sumCompletedByAttemptId(@Param("attemptId") Long attemptId);

    interface MonthlyRefund {
        int getYear();
        int getMonth();
        BigDecimal getTotal();
    }

    @Query("""
            select year(r.completedAt) as year, month(r.completedAt) as month,
                   coalesce(sum(r.netRefundAmount), 0) as total
            from RefundRequest r
            where r.status = com.storage.payment.entity.RefundRequest$Status.COMPLETED
              and r.completedAt is not null
              and r.rentalId in :rentalIds
            group by year(r.completedAt), month(r.completedAt)
            order by year(r.completedAt), month(r.completedAt)
            """)
    List<MonthlyRefund> summarizeCompletedByMonth(@Param("rentalIds") List<Long> rentalIds);
}
