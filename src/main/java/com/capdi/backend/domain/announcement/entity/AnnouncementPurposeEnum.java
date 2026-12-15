package com.capdi.backend.domain.announcement.entity;

public enum AnnouncementPurposeEnum {
    REQUIRED_LICENSE("필요 면허"),
    STATUS_INVESTIGATION("실태 조사"),
    ETC("기타"),
    NEW_REGISTRATION("신규 등록"),
    ADDITIONAL_REGISTRATION("추가 등록"),
    CHANGE_DIAGNOSIS("변경 관련 진단"),
    SURVEY_RESPONSE("실태조사 대응"),
    NEW_PERMIT("신규 허가 취득"),
    BUSINESS_TRANSFER("양도·양수"),
    CAPITAL_CHANGE("자본금 변경"),
    CAPITAL_CONFIRMATION("자본금 확인"),
    ACQUISITION_TRANSFER("양수·양도"),
    MERGER("합병"),
    REGISTRATION_STANDARD_REPORT("등록기준 신고");

    private final String label;

    AnnouncementPurposeEnum(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public JobTypeEnum toJobType() {
        return switch (this) {
            case REQUIRED_LICENSE, NEW_REGISTRATION, ADDITIONAL_REGISTRATION, NEW_PERMIT -> JobTypeEnum.LICENSE;
            case REGISTRATION_STANDARD_REPORT -> JobTypeEnum.PERIODIC_REPORT;
            case STATUS_INVESTIGATION, SURVEY_RESPONSE -> JobTypeEnum.SURVEY;
            case ETC, CHANGE_DIAGNOSIS, BUSINESS_TRANSFER, CAPITAL_CHANGE, CAPITAL_CONFIRMATION, ACQUISITION_TRANSFER, MERGER -> JobTypeEnum.ETC;
        };
    }
}
