package com.capdi.backend.domain.admin.repository;

import com.capdi.backend.domain.admin.entity.AdminMfa;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AdminMfaRepository extends JpaRepository<AdminMfa, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from AdminMfa m where m.userId = :userId")
    Optional<AdminMfa> findByUserIdForUpdate(@Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from AdminMfa m where m.challengeHash = :challengeHash")
    Optional<AdminMfa> findByChallengeHashForUpdate(@Param("challengeHash") String challengeHash);
}
