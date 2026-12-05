package com.capdi.backend.domain.payment.repository;
import com.capdi.backend.domain.payment.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt,Long> {
    List<PaymentAttempt> findByPayment_IdInOrderByPayment_IdAscAttemptNumberDesc(Collection<Long> paymentIds);
    List<PaymentAttempt> findByPayment_IdOrderByAttemptNumberDesc(Long paymentId);
    boolean existsByPaymentId(Long paymentId);
    Optional<PaymentAttempt> findByPaymentIdAndRequestKeyHash(Long paymentId,String hash);
    Optional<PaymentAttempt> findByAttemptKey(String key);
    Optional<PaymentAttempt> findFirstByPaymentIdOrderByAttemptNumberDesc(Long paymentId);
    List<PaymentAttempt> findByPaymentIdAndStatusIn(Long paymentId,Collection<PaymentAttemptStatus> statuses);
}
