package com.capdi.backend.domain.payment.repository;
import com.capdi.backend.domain.payment.entity.PaymentRefundRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
public interface PaymentRefundRequestRepository extends JpaRepository<PaymentRefundRequest,Long>, JpaSpecificationExecutor<PaymentRefundRequest> {
    java.util.Optional<PaymentRefundRequest> findByPaymentIdAndRequestKeyHash(Long payment,String key);
    java.util.List<PaymentRefundRequest> findByPaymentId(Long payment);
    List<PaymentRefundRequest> findByPaymentIdIn(Collection<Long> paymentIds);

    @Query("select r.paymentId as paymentId, r.state as state, count(r.id) as requestCount, sum(r.amount) as amount " +
            "from PaymentRefundRequest r where r.paymentId in :paymentIds group by r.paymentId, r.state")
    List<RefundAggregate> summarizeByPaymentIds(@Param("paymentIds") Collection<Long> paymentIds);

    interface RefundAggregate {
        Long getPaymentId();
        PaymentRefundRequest.State getState();
        Long getRequestCount();
        BigDecimal getAmount();
    }
}
