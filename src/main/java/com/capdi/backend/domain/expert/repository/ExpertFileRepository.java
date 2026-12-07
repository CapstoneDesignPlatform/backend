package com.capdi.backend.domain.expert.repository;

import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.FileTypeEnum;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface ExpertFileRepository extends JpaRepository<ExpertFile, Long> {
    @Query("""
            select f from ExpertFile f
            where f.id = :fileId and f.expertProfile.id = :profileId
              and ((f.fileType = :certificate and exists (select c.id from ExpertCertificate c
                           where c.file = f and c.expertProfile = f.expertProfile))
                or (f.fileType = :business and exists (select b.id from BusinessRegistrationInfo b
                           where b.file = f and b.expertProfile = f.expertProfile
                             and b.id = (select max(latest.id) from BusinessRegistrationInfo latest
                                         where latest.expertProfile = f.expertProfile))))
            """)
    Optional<ExpertFile> findSubmittedDocument(@Param("profileId") Long profileId, @Param("fileId") Long fileId,
                                               @Param("certificate") FileTypeEnum certificate,
                                               @Param("business") FileTypeEnum business);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select f from ExpertFile f where f.id = :id")
    Optional<ExpertFile> findForOcr(@org.springframework.data.repository.query.Param("id") Long id);

}
