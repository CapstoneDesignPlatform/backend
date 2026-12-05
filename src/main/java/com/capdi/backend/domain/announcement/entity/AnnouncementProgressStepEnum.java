package com.capdi.backend.domain.announcement.entity;

public enum AnnouncementProgressStepEnum {
    STEP_1_REGISTERED("필요 정보 등록", 1),
    STEP_2_BID_CLOSED("마감", 2),
    STEP_3_EXPERT_SELECTION("전문가 선택", 3),
    STEP_4_DIAGNOSIS_STARTED("진단 시작", 4),
    STEP_5_SERVICE_PERFORMED("서비스 수행", 5),
    STEP_6_RECEIVED("결과물 수령", 6),

    /** Legacy database values retained so a rolling migration can safely read old rows. */
    @Deprecated STEP_5_ASSOCIATION_REVIEW("서비스 수행", 5),
    @Deprecated STEP_6_REPORT_SENT("서비스 수행", 5),
    @Deprecated STEP_7_COMPLETED("결과물 수령", 6);

    private final String label;
    private final int stepNumber;

    AnnouncementProgressStepEnum(String label, int stepNumber) {
        this.label = label;
        this.stepNumber = stepNumber;
    }

    public String getLabel() {
        return label;
    }

    public int getStepNumber() {
        return stepNumber;
    }
}
