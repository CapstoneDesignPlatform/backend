package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.admin.dto.AdminExpertBusinessInfoResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertCertificateResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertDetailResponse;
import com.capdi.backend.domain.admin.dto.AdminExpertSummaryResponse;
import com.capdi.backend.domain.admin.entity.AdminActionTypeEnum;
import com.capdi.backend.domain.admin.entity.AdminLog;
import com.capdi.backend.domain.admin.entity.AdminTargetTypeEnum;
import com.capdi.backend.domain.admin.repository.AdminLogRepository;
import com.capdi.backend.domain.expert.entity.BusinessRegistrationInfo;
import com.capdi.backend.domain.expert.entity.ExpertCertificate;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;
import com.capdi.backend.domain.expert.repository.BusinessRegistrationInfoRepository;
import com.capdi.backend.domain.expert.repository.ExpertCertificateRepository;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 관리자용 전문가 관리 서비스
 * 전문가 조회 및 승인 상태 변경에 대한 로직을 담당한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminExpertService {

    private final ExpertProfileRepository expertProfileRepository;
    private final ExpertCertificateRepository expertCertificateRepository;
    private final BusinessRegistrationInfoRepository businessRegistrationInfoRepository;
    private final AdminLogRepository adminLogRepository;

    /**
     * 전문가 목록 조회
     * 검색 조건에 맞는 전문가를 페이지네이션으로 조회한다.
     */
    public List<AdminExpertSummaryResponse> getExperts(VerificationStatusEnum status, String keyword) {
        List<ExpertProfile> profiles = expertProfileRepository.findAllForAdmin(status, keyword);
        if (profiles.isEmpty()) {
            return List.of();
        }
        List<Long> ids = profiles.stream().map(ExpertProfile::getId).toList();
        Map<Long, BusinessRegistrationInfo> businesses = businessRegistrationInfoRepository.findLatestForProfiles(ids)
                .stream().collect(Collectors.toMap(b -> b.getExpertProfile().getId(), Function.identity()));
        Map<Long, List<ExpertCertificate>> certificates = expertCertificateRepository.findByExpertProfileIdInOrderByIdAsc(ids)
                .stream().collect(Collectors.groupingBy(c -> c.getExpertProfile().getId()));
        return profiles.stream().map(profile -> AdminExpertSummaryResponse.from(
                profile,
                businesses.get(profile.getId()),
                certificates.getOrDefault(profile.getId(), List.of())))
                .toList();
    }

    /**
     * 전문가 상세 조회
     * users.id를 기준으로 ExpertProfile을 찾는다.
     */
    public AdminExpertDetailResponse getExpert(Long userId) {
        ExpertProfile expertProfile = getExpertProfileByUserId(userId);
        return AdminExpertDetailResponse.from(expertProfile);
    }

    /**
     * 전문가 자격증 목록 조회
     * 먼저 userId로 ExpertProfile을 찾고,
     * 해당 ExpertProfile에 연결된 자격증 목록을 조회한다.
     */
    public List<AdminExpertCertificateResponse> getCertificates(Long userId) {
        ExpertProfile expertProfile = getExpertProfileByUserId(userId);
        List<ExpertCertificate> certificates =
                expertCertificateRepository.findByExpertProfileIdOrderByCreatedAtDescIdDesc(expertProfile.getId());

        return certificates.stream()
                .map(AdminExpertCertificateResponse::from)
                .toList();
    }

    /**
     * 전문가 사업자등록 정보 조회
     * 사업자등록 정보는 전문가 프로필 기준으로 조회한다.
     */
    public AdminExpertBusinessInfoResponse getBusinessRegistrationInfo(Long userId) {
        ExpertProfile expertProfile = getExpertProfileByUserId(userId);
        BusinessRegistrationInfo businessInfo =
                businessRegistrationInfoRepository.findFirstByExpertProfileIdOrderByIdDesc(expertProfile.getId())
                        .orElseThrow(() -> new CustomException(ErrorCode.BUSINESS_REGISTRATION_INFO_NOT_FOUND));

        List<AdminExpertCertificateResponse> certificates = expertCertificateRepository
                .findByExpertProfileIdOrderByCreatedAtDescIdDesc(expertProfile.getId())
                .stream()
                .map(AdminExpertCertificateResponse::from)
                .toList();

        return AdminExpertBusinessInfoResponse.from(expertProfile, businessInfo, certificates);
    }

    /**
     * 전문가 승인/반려 상태 변경
     * 쓰기 작업이므로 @Transactional을 별도로 선언한다.
     * 현재 반려 사유는 expert profile에 저장하고 상태 변경 이력은 admin log에 기록한다.
     */
    @Transactional
    public AdminExpertDetailResponse updateVerificationStatus(Long adminId, Long userId,
                                                              VerificationStatusEnum status, String rejectReason) {
        if (status != VerificationStatusEnum.APPROVED && status != VerificationStatusEnum.REJECTED) {
            throw new CustomException(ErrorCode.INVALID_ADMIN_VERIFICATION_DECISION);
        }
        String reason = null;
        if (status == VerificationStatusEnum.REJECTED) {
            if (!StringUtils.hasText(rejectReason)) {
                throw new CustomException(ErrorCode.EXPERT_VERIFICATION_REJECT_REASON_REQUIRED);
            }
            reason = rejectReason.strip();
        }

        ExpertProfile expertProfile = expertProfileRepository.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.EXPERT_PROFILE_NOT_FOUND));
        VerificationStatusEnum beforeStatus = expertProfile.getVerificationStatus();
        if (beforeStatus == status && Objects.equals(expertProfile.getRejectedReason(), reason)) {
            return AdminExpertDetailResponse.from(expertProfile);
        }
        if (beforeStatus != VerificationStatusEnum.PENDING) {
            throw new CustomException(ErrorCode.EXPERT_VERIFICATION_NOT_PENDING);
        }

        expertProfile.updateVerificationStatus(status, reason);
        String description = "verificationStatus: " + beforeStatus + " -> " + status;
        if (reason != null) {
            description += ", rejectReason: " + reason;
        }
        adminLogRepository.save(AdminLog.builder()
                .adminId(adminId)
                .actionType(AdminActionTypeEnum.EXPERT_VERIFICATION_STATUS_UPDATE)
                .targetType(AdminTargetTypeEnum.EXPERT_PROFILE)
                .targetId(expertProfile.getId())
                .description(description)
                .build());
        return AdminExpertDetailResponse.from(expertProfile);
    }

    public Page<AdminLog> getVerificationHistory(Long userId, Pageable pageable) {
        return adminLogRepository.findByTargetTypeAndTargetId(
                AdminTargetTypeEnum.EXPERT_PROFILE, getExpertProfileByUserId(userId).getId(), pageable);
    }

    /**
     * 공통 조회 메서드
     * users.id 기준으로 전문가 프로필을 조회한다.
     * 조회 결과가 없으면 CustomException을 발생시킨다.
     */
    private ExpertProfile getExpertProfileByUserId(Long userId) {
        return expertProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.EXPERT_PROFILE_NOT_FOUND));
    }

}
