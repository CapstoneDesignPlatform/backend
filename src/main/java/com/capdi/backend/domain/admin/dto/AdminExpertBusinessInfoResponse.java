package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.expert.entity.BusinessRegistrationInfo;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.BusinessVerification;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Admin view combining expert profile and its latest business registration information. */
@Getter
@Builder
public class AdminExpertBusinessInfoResponse {

    private Long userId;
    private Long expertProfileId;
    private String name;
    private String email;
    private String phone;
    private String expertField;
    private String businessName;
    private String membershipGrade;
    private Integer experienceYears;
    private String portfolioDescription;
    private Boolean isVerified;
    private String verificationStatus;
    private String rejectedReason;
    private Integer selectedCount;
    private LocalDateTime appliedAt;
    private LocalDateTime reviewedAt;
    private LocalDateTime verifiedAt;
    private String expertCreatedAt;
    private String expertUpdatedAt;
    private List<AdminExpertCertificateResponse> certificates;

    private Long businessRegistrationInfoId;
    private Long fileId;
    private String fileName;
    private Long fileSize;
    private String fileMimeType;
    private String fileVerificationStatus;
    private String fileRejectReason;
    private String ocrStatus;
    private String ocrErrorCode;
    private Long ocrRevision;
    private LocalDateTime ocrStartedAt;
    private LocalDateTime ocrFinishedAt;
    private String businessNumber;
    private String representativeName;
    private String companyName;
    private LocalDate openingDate;
    private Long inputRevision;
    private Long confirmedInputRevision;
    private Long confirmedFileId;
    private Long confirmedOcrRevision;
    private Boolean confirmationCurrent;
    private String createdAt;
    private String updatedAt;
    private AdminExpertNtsVerificationResponse latestNtsVerification;

    public static AdminExpertBusinessInfoResponse from(ExpertProfile profile, BusinessRegistrationInfo businessInfo,
                                                       List<AdminExpertCertificateResponse> certificates,
                                                       BusinessVerification latestVerification,
                                                       boolean ntsVerificationCurrent) {
        ExpertFile file = businessInfo.getFile();
        return AdminExpertBusinessInfoResponse.builder()
                .userId(profile.getUser().getId())
                .expertProfileId(profile.getId())
                .name(profile.getUser().getName())
                .email(profile.getUser().getEmail())
                .phone(profile.getUser().getPhone())
                .expertField(profile.getSpecialty())
                .businessName(profile.getBusinessName())
                .membershipGrade(profile.getMembershipGrade().name())
                .experienceYears(profile.getExperienceYears())
                .portfolioDescription(profile.getPortfolioDescription())
                .isVerified(profile.getIsVerified())
                .verificationStatus(profile.getVerificationStatus().name())
                .rejectedReason(profile.getRejectedReason())
                .selectedCount(profile.getSelectedCount())
                .appliedAt(profile.getAppliedAt())
                .reviewedAt(profile.getReviewedAt())
                .verifiedAt(profile.getVerifiedAt())
                .expertCreatedAt(profile.getCreatedAt() != null ? profile.getCreatedAt().toString() : null)
                .expertUpdatedAt(profile.getUpdatedAt() != null ? profile.getUpdatedAt().toString() : null)
                .certificates(certificates)
                .businessRegistrationInfoId(businessInfo.getId())
                .fileId(file.getId())
                .fileName(file.getOriginalName())
                .fileSize(file.getFileSize())
                .fileMimeType(file.getMimeType().name())
                .fileVerificationStatus(file.getVerificationStatus().name())
                .fileRejectReason(file.getRejectReason())
                .ocrStatus(file.getOcrStatus().name())
                .ocrErrorCode(file.getOcrErrorCode())
                .ocrRevision(file.getOcrRevision())
                .ocrStartedAt(file.getOcrStartedAt())
                .ocrFinishedAt(file.getOcrFinishedAt())
                .businessNumber(businessInfo.getBusinessNumber())
                .representativeName(businessInfo.getRepresentativeName())
                .companyName(businessInfo.getCompanyName())
                .openingDate(businessInfo.getOpeningDate())
                .inputRevision(businessInfo.getInputRevision())
                .confirmedInputRevision(businessInfo.getConfirmedInputRevision())
                .confirmedFileId(businessInfo.getConfirmedFileId())
                .confirmedOcrRevision(businessInfo.getConfirmedOcrRevision())
                .confirmationCurrent(businessInfo.isConfirmedFor(file.getId(), file.getOcrRevision()))
                .createdAt(businessInfo.getCreatedAt() != null ? businessInfo.getCreatedAt().toString() : null)
                .updatedAt(businessInfo.getUpdatedAt() != null ? businessInfo.getUpdatedAt().toString() : null)
                .latestNtsVerification(latestVerification == null ? null
                        : AdminExpertNtsVerificationResponse.from(latestVerification, ntsVerificationCurrent))
                .build();
    }
}
