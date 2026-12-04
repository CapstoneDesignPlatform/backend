package com.capdi.backend.domain.expert.repository;

import com.capdi.backend.domain.expert.entity.ExpertFile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ExpertFileRepository extends JpaRepository<ExpertFile, Long> {
    @Query("""
            select f from ExpertFile f
            where f.id = :fileId and f.expertProfile.user.id = :userId
              and (exists (select c.id from ExpertCertificate c
                           where c.file = f and c.expertProfile = f.expertProfile)
                or exists (select b.id from BusinessRegistrationInfo b
                           where b.file = f and b.expertProfile = f.expertProfile))
            """)
    Optional<ExpertFile> findSubmittedDocument(@Param("userId") Long userId, @Param("fileId") Long fileId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select f from ExpertFile f where f.id = :id")
    java.util.Optional<ExpertFile> findForOcr(@org.springframework.data.repository.query.Param("id") Long id);

}
