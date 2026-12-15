package com.capdi.backend.domain.announcement.entity;

import jakarta.validation.constraints.NotNull;

public record NationalHeritageDetails(
        @NotNull RepairType repairType,
        Sector sector,
        String otherPurpose
) {
    public NationalHeritageDetails {
        if (repairType == RepairType.GENERAL && sector == null) {
            sector = Sector.REPAIR_AND_DANCHEONG;
        }
    }

    public boolean acceptsSector() {
        if (repairType == null) {
            return false;
        }
        return switch (repairType) {
            case GENERAL -> sector == Sector.REPAIR_AND_DANCHEONG;
            case SPECIALIZED -> sector != null && sector != Sector.REPAIR_AND_DANCHEONG;
            case SURVEY_DESIGN, SUPERVISION -> sector == null;
        };
    }

    public enum RepairType { GENERAL, SPECIALIZED, SURVEY_DESIGN, SUPERVISION }

    public enum Sector {
        REPAIR_AND_DANCHEONG, // 보수단청업
        LANDSCAPING,          // 조경업
        CONSERVATION_SCIENCE, // 보존과학업
        PLANT_PROTECTION,     // 식물보호업
        DANCHEONG,            // 단청공사업
        CARPENTRY,            // 목공사업
        STONEWORK,            // 석공사업
        ROOF_TILING,          // 번와공사업
        PLASTERING,           // 미장공사업
        ONDOL                 // 온돌공사업
    }
}
