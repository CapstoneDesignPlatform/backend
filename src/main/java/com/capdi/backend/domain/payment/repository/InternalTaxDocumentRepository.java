package com.capdi.backend.domain.payment.repository;
import com.capdi.backend.domain.payment.entity.InternalTaxDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.*;
public interface InternalTaxDocumentRepository extends JpaRepository<InternalTaxDocument,Long>, JpaSpecificationExecutor<InternalTaxDocument>{
 Optional<InternalTaxDocument> findByScopeKey(String scope);
 List<InternalTaxDocument> findByPaymentIdOrderByIdDesc(Long payment);
}
