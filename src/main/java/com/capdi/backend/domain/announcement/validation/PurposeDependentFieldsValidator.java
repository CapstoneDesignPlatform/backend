package com.capdi.backend.domain.announcement.validation;

import com.capdi.backend.domain.announcement.dto.AnnouncementCreateRequest;
import com.capdi.backend.domain.announcement.entity.AnnouncementPurposeEnum;
import com.capdi.backend.domain.announcement.entity.CurrentIndustryStatusEnum;
import com.capdi.backend.domain.announcement.entity.DiagnosisReasonEnum;
import com.capdi.backend.domain.announcement.entity.BusinessOwnerTypeEnum;
import com.capdi.backend.domain.announcement.entity.FireFightingDetails;
import com.capdi.backend.domain.announcement.entity.ForestryDetails;
import com.capdi.backend.domain.announcement.entity.IndustryTypeEnum;
import com.capdi.backend.domain.announcement.entity.InformationCommunicationDetails;
import com.capdi.backend.domain.announcement.entity.PharmaceuticalDetails;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.springframework.util.StringUtils;

public class PurposeDependentFieldsValidator
        implements ConstraintValidator<ValidPurposeDependentFields, AnnouncementCreateRequest> {

    @Override
    public boolean isValid(AnnouncementCreateRequest request, ConstraintValidatorContext context) {
        if (request == null || request.getIndustry() == null) {
            return true; // @NotNull handles a missing industry.
        }
        context.disableDefaultConstraintViolation();
        var industry = request.getIndustry();
        if (request.getElectrical() != null && industry != IndustryTypeEnum.ELECTRICAL) {
            return invalid(context, "electrical", "전기공사 진단에서만 입력할 수 있습니다.");
        }
        if (request.getInformationCommunication() != null && industry != IndustryTypeEnum.INFORMATION_COMMUNICATION) {
            return invalid(context, "informationCommunication", "정보통신 진단에서만 입력할 수 있습니다.");
        }
        if (request.getFireFighting() != null && industry != IndustryTypeEnum.FIRE_FIGHTING) {
            return invalid(context, "fireFighting", "소방 진단에서만 입력할 수 있습니다.");
        }
        if (request.getPharmaceutical() != null && industry != IndustryTypeEnum.PHARMACEUTICAL) {
            return invalid(context, "pharmaceutical", "의약품 진단에서만 입력할 수 있습니다.");
        }
        if (request.getNationalHeritage() != null && industry != IndustryTypeEnum.NATIONAL_HERITAGE) {
            return invalid(context, "nationalHeritage", "국가유산 진단에서만 입력할 수 있습니다.");
        }
        if (request.getForestry() != null && industry != IndustryTypeEnum.FORESTRY) {
            return invalid(context, "forestry", "산림 진단에서만 입력할 수 있습니다.");
        }
        if (!industry.usesCommonForm() && hasCommonDiagnosisFields(request)) {
            return invalid(context, "industry", "건설·기타 전용 입력 항목은 다른 진단 분야에 사용할 수 없습니다.");
        }
        return switch (industry) {
            case CONSTRUCTION, ETC -> validateCommonPurpose(request, context);
            case ELECTRICAL -> validateElectrical(request, context);
            case INFORMATION_COMMUNICATION -> validateInformationCommunication(request, context);
            case FIRE_FIGHTING -> validateFireFighting(request, context);
            case PHARMACEUTICAL -> validatePharmaceutical(request, context);
            case NATIONAL_HERITAGE -> validateNationalHeritage(request, context);
            case FORESTRY -> validateForestry(request, context);
        };
    }

    private boolean validateCommonPurpose(AnnouncementCreateRequest request, ConstraintValidatorContext context) {
        if (request.getPurpose() == null) {
            return invalid(context, "purpose", "의뢰 목적은 필수입니다.");
        }
        return switch (request.getPurpose()) {
            case REQUIRED_LICENSE -> validateRequiredLicense(request, context);
            case STATUS_INVESTIGATION -> validateStatusInvestigation(request, context);
            case ETC -> validateEtc(request, context);
            default -> invalid(context, "purpose", "건설·기타 분야의 의뢰 목적을 선택해 주세요.");
        };
    }

    private boolean validateElectrical(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        var details = req.getElectrical();
        var purpose = req.getPurpose();
        if (req.getBusinessOwnerType() == BusinessOwnerTypeEnum.STARTUP) {
            if (purpose != null && purpose != req.resolvePurpose()) {
                return invalid(ctx, "purpose", "창업예정자는 전기공사업 신규등록만 가능합니다.");
            }
            if (details != null && (details.operatingBusiness() != null || StringUtils.hasText(details.otherPurpose()))) {
                return invalid(ctx, "electrical", "창업예정자는 추가 전달 내용만 입력할 수 있습니다.");
            }
            return true;
        }
        if (details == null || details.operatingBusiness() == null) {
            return invalid(ctx, "electrical", "현재 사업 운영 여부를 선택해 주세요.");
        }
        if (StringUtils.hasText(details.additionalRequest())) {
            return invalid(ctx, "electrical", "추가 전달 내용은 창업예정자만 입력할 수 있습니다.");
        }
        if (purpose != AnnouncementPurposeEnum.NEW_REGISTRATION
                && purpose != AnnouncementPurposeEnum.REGISTRATION_STANDARD_REPORT
                && purpose != AnnouncementPurposeEnum.SURVEY_RESPONSE
                && purpose != AnnouncementPurposeEnum.BUSINESS_TRANSFER) {
            return invalid(ctx, "purpose", "전기공사업 진단 목적을 선택해 주세요.");
        }
        return true;
    }

    private boolean validateInformationCommunication(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        var details = req.getInformationCommunication();
        if (details == null) {
            return invalid(ctx, "informationCommunication", "정보통신 전용 진단 정보를 입력해 주세요.");
        }
        boolean startup = req.getBusinessOwnerType() == BusinessOwnerTypeEnum.STARTUP;
        if (startup && details.operatingBusiness() != null) {
            return invalid(ctx, "informationCommunication", "창업예정자는 사업 운영 여부를 입력할 수 없습니다.");
        }
        if (!startup && details.operatingBusiness() == null) {
            return invalid(ctx, "informationCommunication", "현재 사업 운영 여부를 선택해 주세요.");
        }
        var purpose = req.getPurpose();
        if (details.registrationStatus() != InformationCommunicationDetails.RegistrationStatus.YES) {
            return purpose == null || invalid(ctx, "purpose", "정보통신공사업 등록을 보유한 경우에만 의뢰 목적을 입력할 수 있습니다.");
        }
        if (purpose == AnnouncementPurposeEnum.CAPITAL_CONFIRMATION
                || purpose == AnnouncementPurposeEnum.ACQUISITION_TRANSFER
                || purpose == AnnouncementPurposeEnum.MERGER || purpose == AnnouncementPurposeEnum.ETC) {
            return true;
        }
        return invalid(ctx, "purpose", "정보통신공사업 의뢰 목적을 선택해 주세요.");
    }

    private boolean validateFireFighting(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        var details = req.getFireFighting();
        if (details == null) {
            return invalid(ctx, "fireFighting", "소방 전용 진단 정보를 입력해 주세요.");
        }
        boolean general = details.contractorType() == FireFightingDetails.ContractorType.GENERAL;
        boolean hasFields = details.fields() != null && !details.fields().isEmpty();
        if (general != hasFields) {
            return invalid(ctx, "fireFighting", "일반 소방시설공사업만 기계·전기 중 한 분야 이상 선택해야 합니다.");
        }
        var purpose = req.getPurpose();
        boolean registration = purpose == AnnouncementPurposeEnum.NEW_REGISTRATION;
        boolean survey = purpose == AnnouncementPurposeEnum.SURVEY_RESPONSE;
        boolean allowsOther = purpose == AnnouncementPurposeEnum.CHANGE_DIAGNOSIS
                || purpose == AnnouncementPurposeEnum.BUSINESS_TRANSFER;
        if (!registration && !survey && !allowsOther) {
            return invalid(ctx, "purpose", "소방 진단 목적을 선택해 주세요.");
        }
        if (survey && details.registrationStatus() == FireFightingDetails.RegistrationStatus.NO) {
            return invalid(ctx, "fireFighting", "소방시설공사업 등록을 보유하지 않으면 실태조사 대응 공고를 등록할 수 없습니다.");
        }
        if (!allowsOther && StringUtils.hasText(details.otherPurpose())) {
            return invalid(ctx, "fireFighting", "변경 관련 진단과 양도·양수에만 그 외 목적을 입력할 수 있습니다.");
        }
        if (registration && req.getBusinessOwnerType() != BusinessOwnerTypeEnum.STARTUP) {
            if (details.licenseCategory() == null || details.operatingIndustry() == null
                    || details.operatingIndustry() == CurrentIndustryStatusEnum.NONE) {
                return invalid(ctx, "fireFighting", "면허 등록 구분과 운영 중인 사업의 건설업 관련 여부를 선택해 주세요.");
            }
        } else if (details.licenseCategory() != null || details.operatingIndustry() != null
                || StringUtils.hasText(details.operatingIndustryName())) {
            return invalid(ctx, "fireFighting", "면허 등록 정보는 법인·개인사업자의 신규 등록 진단에서만 입력할 수 있습니다.");
        }
        return true;
    }

    private boolean validatePharmaceutical(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        if (req.getPharmaceutical() == null) {
            return invalid(ctx, "pharmaceutical", "의약품 전용 입력 항목을 확인해 주세요.");
        }
        var details = req.getPharmaceutical();
        var purpose = req.getPurpose();
        boolean newPermit = purpose == AnnouncementPurposeEnum.NEW_PERMIT;
        if (!newPermit && purpose != AnnouncementPurposeEnum.BUSINESS_TRANSFER
                && purpose != AnnouncementPurposeEnum.CAPITAL_CHANGE) {
            return invalid(ctx, "purpose", "의약품 진단 목적을 선택해 주세요.");
        }
        if (newPermit && StringUtils.hasText(details.otherPurpose())) {
            return invalid(ctx, "pharmaceutical", "신규 허가 취득에는 그 외 목적을 입력할 수 없습니다.");
        }
        boolean needsLicenseDetails = newPermit && req.getBusinessOwnerType() != BusinessOwnerTypeEnum.STARTUP
                && details.sector() == PharmaceuticalDetails.Sector.DRUG_WHOLESALER;
        if (needsLicenseDetails) {
            if (details.licenseCategory() == null || details.operatingIndustry() == null
                    || details.operatingIndustry() == CurrentIndustryStatusEnum.NONE) {
                return invalid(ctx, "pharmaceutical", "면허 등록 구분과 운영 중인 사업의 건설업 관련 여부를 선택해 주세요.");
            }
        } else if (details.licenseCategory() != null || details.operatingIndustry() != null
                || StringUtils.hasText(details.operatingIndustryName())) {
            return invalid(ctx, "pharmaceutical", "해당 업종과 진단 목적에는 면허 등록 세부 정보를 입력할 수 없습니다.");
        }
        return true;
    }

    private boolean validateNationalHeritage(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        var details = req.getNationalHeritage();
        if (details == null || !details.acceptsSector()) {
            return invalid(ctx, "nationalHeritage", "국가유산수리업 구분에 맞는 진단 대상 업종을 입력해 주세요.");
        }
        if (req.getPurpose() != null && req.getPurpose() != AnnouncementPurposeEnum.ETC) {
            return invalid(ctx, "purpose", "국가유산 진단은 별도의 진단 목적을 선택하지 않습니다.");
        }
        return true;
    }

    private boolean hasCommonDiagnosisFields(AnnouncementCreateRequest req) {
        return req.getCategory() != null || req.getRequiredLicense() != null || req.getHeldLicense() != null
                || req.getCurrentIndustryStatus() != null || req.getCurrentIndustryDetail() != null
                || req.getDiagnosisReason() != null || req.getDiagnosisReasonDetail() != null;
    }

    private boolean validateForestry(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        ForestryDetails details = req.getForestry();
        if (details == null) {
            return invalid(ctx, "forestry", "산림 진단 정보는 필수입니다.");
        }
        if (req.getBusinessOwnerType() == BusinessOwnerTypeEnum.STARTUP) {
            if (details.operatingBusiness() != null || details.registrationStatus() != null) {
                return invalid(ctx, "forestry", "사업 운영 여부와 등록 보유 여부는 법인사업자만 입력합니다.");
            }
        } else if (req.getBusinessOwnerType() == BusinessOwnerTypeEnum.CORPORATION) {
            if (details.operatingBusiness() == null || details.registrationStatus() == null) {
                return invalid(ctx, "forestry", "사업 운영 여부와 산림사업법인 등록 보유 여부는 필수입니다.");
            }
        } else {
            return invalid(ctx, "businessOwnerType", "산림 진단은 법인사업자와 창업예정자만 신청할 수 있습니다.");
        }

        AnnouncementPurposeEnum purpose = req.resolvePurpose();
        if (purpose == null || (req.getPurpose() != null && req.getPurpose() != purpose)) {
            return invalid(ctx, "purpose", "등록 상태에 맞는 진단 목적을 입력해 주세요.");
        }
        boolean allowed = switch (purpose) {
            case NEW_REGISTRATION -> details.registrationStatus() != ForestryDetails.RegistrationStatus.YES;
            case ADDITIONAL_REGISTRATION, CHANGE_DIAGNOSIS, SURVEY_RESPONSE -> true;
            default -> false;
        };
        return allowed || invalid(ctx, "purpose", "등록 상태에 맞는 산림 진단 목적을 선택해 주세요.");
    }

    private boolean invalid(ConstraintValidatorContext ctx, String field, String message) {
        addViolation(ctx, field, message);
        return false;
    }

    private boolean validateRequiredLicense(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        boolean valid = true;

        if (req.getCategory() == null) {
            addViolation(ctx, "category", "필요 면허 의뢰 시 신규/추가 구분은 필수입니다.");
            valid = false;
        }
        if (!StringUtils.hasText(req.getRequiredLicense())) {
            addViolation(ctx, "requiredLicense", "필요 면허 의뢰 시 필요 면허는 필수입니다.");
            valid = false;
        }
        if (req.getCurrentIndustryStatus() == null) {
            addViolation(ctx, "currentIndustryStatus", "필요 면허 의뢰 시 현재 업종은 필수입니다.");
            valid = false;
        }
        if (requiresCurrentIndustryDetail(req.getCurrentIndustryStatus())
                && !StringUtils.hasText(req.getCurrentIndustryDetail())) {
            addViolation(ctx, "currentIndustryDetail", "건설업 관련/비 건설업 관련 선택 시 상세 내용은 필수입니다.");
            valid = false;
        }
        if (req.getCurrentIndustryStatus() == CurrentIndustryStatusEnum.NONE
                && StringUtils.hasText(req.getCurrentIndustryDetail())) {
            addViolation(ctx, "currentIndustryDetail", "현재 업종이 없음인 경우 업종 상세는 입력할 수 없습니다.");
            valid = false;
        }

        if (StringUtils.hasText(req.getHeldLicense())) {
            addViolation(ctx, "heldLicense", "필요 면허 의뢰 시 보유 면허는 입력할 수 없습니다.");
            valid = false;
        }
        if (req.getDiagnosisReason() != null) {
            addViolation(ctx, "diagnosisReason", "필요 면허 의뢰 시 진단 사유는 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getDiagnosisReasonDetail())) {
            addViolation(ctx, "diagnosisReasonDetail", "필요 면허 의뢰 시 진단 사유 상세는 입력할 수 없습니다.");
            valid = false;
        }

        return valid;
    }

    private boolean validateStatusInvestigation(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        boolean valid = true;

        if (!StringUtils.hasText(req.getHeldLicense())) {
            addViolation(ctx, "heldLicense", "실태 조사 의뢰 시 보유 면허는 필수입니다.");
            valid = false;
        }

        if (req.getCategory() != null) {
            addViolation(ctx, "category", "실태 조사 의뢰 시 신규/추가 구분은 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getRequiredLicense())) {
            addViolation(ctx, "requiredLicense", "실태 조사 의뢰 시 필요 면허는 입력할 수 없습니다.");
            valid = false;
        }
        if (req.getCurrentIndustryStatus() != null
                && req.getCurrentIndustryStatus() != CurrentIndustryStatusEnum.NONE) {
            addViolation(ctx, "currentIndustryStatus", "실태 조사 의뢰 시 현재 업종은 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getCurrentIndustryDetail())) {
            addViolation(ctx, "currentIndustryDetail", "실태 조사 의뢰 시 현재 업종 상세는 입력할 수 없습니다.");
            valid = false;
        }
        if (req.getDiagnosisReason() != null) {
            addViolation(ctx, "diagnosisReason", "실태 조사 의뢰 시 진단 사유는 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getDiagnosisReasonDetail())) {
            addViolation(ctx, "diagnosisReasonDetail", "실태 조사 의뢰 시 진단 사유 상세는 입력할 수 없습니다.");
            valid = false;
        }

        return valid;
    }

    private boolean validateEtc(AnnouncementCreateRequest req, ConstraintValidatorContext ctx) {
        boolean valid = true;

        if (req.getDiagnosisReason() == null) {
            addViolation(ctx, "diagnosisReason", "기타 의뢰 시 진단 사유는 필수입니다.");
            valid = false;
        }
        if (req.getDiagnosisReason() == DiagnosisReasonEnum.ETC
                && !StringUtils.hasText(req.getDiagnosisReasonDetail())) {
            addViolation(ctx, "diagnosisReasonDetail", "진단 사유가 기타인 경우 상세 내용은 필수입니다.");
            valid = false;
        }

        if (req.getCategory() != null) {
            addViolation(ctx, "category", "기타 의뢰 시 신규/추가 구분은 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getRequiredLicense())) {
            addViolation(ctx, "requiredLicense", "기타 의뢰 시 필요 면허는 입력할 수 없습니다.");
            valid = false;
        }
        if (req.getCurrentIndustryStatus() != null
                && req.getCurrentIndustryStatus() != CurrentIndustryStatusEnum.NONE) {
            addViolation(ctx, "currentIndustryStatus", "기타 의뢰 시 현재 업종은 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getCurrentIndustryDetail())) {
            addViolation(ctx, "currentIndustryDetail", "기타 의뢰 시 현재 업종 상세는 입력할 수 없습니다.");
            valid = false;
        }
        if (StringUtils.hasText(req.getHeldLicense())) {
            addViolation(ctx, "heldLicense", "기타 의뢰 시 보유 면허는 입력할 수 없습니다.");
            valid = false;
        }

        return valid;
    }

    private void addViolation(ConstraintValidatorContext ctx, String field, String message) {
        ctx.buildConstraintViolationWithTemplate(message)
                .addPropertyNode(field)
                .addConstraintViolation();
    }

    private boolean requiresCurrentIndustryDetail(CurrentIndustryStatusEnum status) {
        return status == CurrentIndustryStatusEnum.CONSTRUCTION_RELATED
                || status == CurrentIndustryStatusEnum.NON_CONSTRUCTION_RELATED;
    }
}
