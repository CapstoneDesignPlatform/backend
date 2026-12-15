package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.*;
import com.capdi.backend.domain.announcement.validation.ValidBusinessOwnerTypeDependentFields;
import com.capdi.backend.domain.announcement.validation.ValidPurposeDependentFields;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Getter
@NoArgsConstructor
@ValidPurposeDependentFields
@ValidBusinessOwnerTypeDependentFields
public class AnnouncementCreateRequest {

    //공통 필드
    @NotNull(message = "업종은 필수입니다.")
    private IndustryTypeEnum industry;

    private AnnouncementPurposeEnum purpose;

    @jakarta.validation.Valid
    private ForestryDetails forestry;

    @jakarta.validation.Valid
    private NationalHeritageDetails nationalHeritage;

    @jakarta.validation.Valid
    private PharmaceuticalDetails pharmaceutical;

    @jakarta.validation.Valid
    private FireFightingDetails fireFighting;

    @jakarta.validation.Valid
    private InformationCommunicationDetails informationCommunication;

    private ElectricalDetails electrical;

    public AnnouncementPurposeEnum resolvePurpose() {
        if (industry == IndustryTypeEnum.ELECTRICAL && businessOwnerType == BusinessOwnerTypeEnum.STARTUP) {
            return AnnouncementPurposeEnum.NEW_REGISTRATION;
        }
        if (industry == IndustryTypeEnum.NATIONAL_HERITAGE) {
            return AnnouncementPurposeEnum.ETC;
        }
        if (industry == IndustryTypeEnum.FORESTRY && (businessOwnerType == BusinessOwnerTypeEnum.STARTUP
                || (forestry != null && forestry.registrationStatus() == ForestryDetails.RegistrationStatus.NO))) {
            return AnnouncementPurposeEnum.NEW_REGISTRATION;
        }
        return purpose;
    }

    @NotNull(message = "사업자 유형은 필수입니다.")
    private BusinessOwnerTypeEnum businessOwnerType;

    @NotNull(message = "자본금은 필수입니다.")
    @PositiveOrZero(message = "자본금은 0 이상이어야 합니다.")
    @Digits(integer = 13, fraction = 2, message = "자본금은 정수 13자리, 소수 2자리까지 입력할 수 있습니다.")
    private BigDecimal capital;  // 자본금 (억원 단위, 항상 필수)

    @PositiveOrZero(message = "자본규모는 0 이상이어야 합니다.")
    @Digits(integer = 13, fraction = 2, message = "자본규모는 정수 13자리, 소수 2자리까지 입력할 수 있습니다.")
    private BigDecimal capitalScale;  // 자본규모 (억원 단위, 창업예정이면 null)

    //필요 면허 탭 전용 (purpose = REQUIRED_LICENSE)
    private AnnouncementCategoryEnum category;              // 신규 | 추가
    private String requiredLicense;                         // 필요한 면허
    private CurrentIndustryStatusEnum currentIndustryStatus; // 현재 업종
    private String currentIndustryDetail;                   // 건설업관련/비건설업관련 선택 시 상세 내용

    //실태 조사 탭 전용 (purpose = STATUS_INVESTIGATION)
    @Size(max = 100, message = "보유 면허는 100자까지 입력할 수 있습니다.")
    private String heldLicense;                      // 보유 면허

    //기타 탭 전용 (purpose = ETC)
    private DiagnosisReasonEnum diagnosisReason;     // 진단 사유
    private String diagnosisReasonDetail;            // 진단 사유 기타 선택 시 상세 내용

    /** IDs returned by POST /client/announcement-files; optional for backward compatibility. */
    @Size(max = 5)
    private List<Long> attachmentFileIds;
}
