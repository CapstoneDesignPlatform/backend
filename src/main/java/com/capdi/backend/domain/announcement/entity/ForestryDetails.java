package com.capdi.backend.domain.announcement.entity;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record ForestryDetails(
        Boolean operatingBusiness,
        RegistrationStatus registrationStatus,
        @NotEmpty Set<@NotNull Sector> sectors,
        String additionalRequest
) {
    public enum RegistrationStatus { YES, NO, UNKNOWN }

    public enum Sector {
        FOREST_MANAGEMENT_PLANNING_AND_SURVEY,
        FOREST_TENDING_AND_PEST_CONTROL,
        URBAN_FOREST_CREATION_AND_MANAGEMENT,
        FOREST_CIVIL_ENGINEERING,
        RECREATIONAL_FOREST_CREATION,
        FOREST_TRAIL_CREATION_AND_MANAGEMENT
    }
}
