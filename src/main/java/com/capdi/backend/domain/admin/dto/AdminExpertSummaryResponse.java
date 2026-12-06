package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.BusinessRegistrationInfo;
import com.capdi.backend.domain.expert.entity.ExpertCertificate;
import com.capdi.backend.domain.expert.entity.MembershipGradeEnum;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Getter;

/**
 * 관리자 전문가 목록 조회 응답 DTO
 * 목록 화면에서 필요한 최소 정보만 내려준다.
 */
@Getter
@Builder
public class AdminExpertSummaryResponse {

    private Long userId;
    private Long expertProfileId;
    private String name;
    private String email;
    private String phone;
    private String expertField;
    private String verificationStatus;
    private String createdAt;

    private String businessName;
    private BigDecimal averageRating;
    private String representativeName;
    private List<Certificate> certificates;
    private String businessNumber;
    private MembershipGradeEnum membershipGrade;
    private LocalDateTime appliedAt;
    private LocalDateTime applicationDeadlineAt;

    public record Certificate(String name, Long fileId) {}

    public static AdminExpertSummaryResponse from(ExpertProfile expertProfile, BusinessRegistrationInfo business,
                                                  List<ExpertCertificate> certificates) {
        return AdminExpertSummaryResponse.builder()
                .userId(expertProfile.getUser().getId())
                .expertProfileId(expertProfile.getId())
                .name(expertProfile.getUser().getName())
                .email(expertProfile.getUser().getEmail())
                .phone(expertProfile.getUser().getPhone())
                .businessName(expertProfile.getBusinessName())
                .representativeName(business == null ? null : business.getRepresentativeName())
                .businessNumber(business == null ? null : business.getBusinessNumber())
                .certificates(certificates.stream()
                        .map(c -> new Certificate(c.getCertificateName(), c.getFile().getId()))
                        .toList())
                .membershipGrade(expertProfile.getMembershipGrade())
                .appliedAt(expertProfile.getAppliedAt())
                .expertField(expertProfile.getSpecialty())
                .verificationStatus(expertProfile.getVerificationStatus().name())
                .createdAt(expertProfile.getCreatedAt() != null
                        ? expertProfile.getCreatedAt().toString()
                        : null)
                .build();
    }
}
