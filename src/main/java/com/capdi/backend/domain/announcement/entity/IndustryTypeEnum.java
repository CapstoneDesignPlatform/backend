package com.capdi.backend.domain.announcement.entity;

public enum IndustryTypeEnum {
    CONSTRUCTION("건설업"),
    ELECTRICAL("전기공사업"),
    INFORMATION_COMMUNICATION("정보통신공사업"),
    FIRE_FIGHTING("소방시설공사업"),
    PHARMACEUTICAL("의약품"),
    FORESTRY("산림"),
    NATIONAL_HERITAGE("국가유산"),
    ETC("기타");

    private final String label;

    IndustryTypeEnum(String label) {
        this.label = label;
    }

    public boolean usesCommonForm() {
        return this == CONSTRUCTION || this == ETC;
    }

    public String getLabel() {
        return label;
    }
}
