package com.capdi.backend.domain.expert.repository;

import com.capdi.backend.domain.expert.entity.ExpertFile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ExpertFileRepository extends JpaRepository<ExpertFile, Long> {
    Optional<ExpertFile> findByIdAndExpertProfile_User_Id(Long id, Long userId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select f from ExpertFile f where f.id = :id")
    Optional<ExpertFile> findForOcr(@org.springframework.data.repository.query.Param("id") Long id);

}
