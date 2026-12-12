package com.capdi.backend.domain.user.repository;

import com.capdi.backend.domain.user.entity.SocialProviderEnum;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    Optional<User> findBySocialProviderAndSocialId(SocialProviderEnum socialProvider, String socialId);

    boolean existsBySocialProviderAndSocialId(SocialProviderEnum socialProvider, String socialId);

    Page<User> findAllByUserType(UserTypeEnum userType, Pageable pageable);

    @Query("""
            select u from User u left join ClientInfo ci on ci.user = u
            where u.userType = :userType
              and (:keyword is null or trim(:keyword) = ''
                or lower(u.name) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.email) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.phone) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.companyName) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.businessNumber) like lower(concat('%', trim(:keyword), '%')))
            """)
    Page<User> findClientsForAdmin(@Param("userType") UserTypeEnum userType,
                                   @Param("keyword") String keyword, Pageable pageable);
}
