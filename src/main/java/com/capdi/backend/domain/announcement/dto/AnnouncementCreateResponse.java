package com.capdi.backend.domain.announcement.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(staticName = "of")
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class AnnouncementCreateResponse {

    private String announcementCode;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String warning;

    public static AnnouncementCreateResponse of(String code) {
        return of(code, null);
    }
}
