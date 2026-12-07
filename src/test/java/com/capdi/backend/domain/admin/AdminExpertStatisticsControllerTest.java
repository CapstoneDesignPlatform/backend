package com.capdi.backend.domain.admin;

import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.global.jwt.JwtUtil;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@Transactional
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-expert-statistics;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=com.capdi.backend.BackendApplicationTests$TestH2Dialect"
})
class AdminExpertStatisticsControllerTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired JwtUtil jwt;

    @Test
    void emptyDatabaseReturnsZeroCountsAndRequiresAdminRole() throws Exception {
        getStatisticsAs(jwt.generateToken(900L, UserTypeEnum.ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalExperts").value(0))
                .andExpect(jsonPath("$.data.notSubmittedCount").value(0))
                .andExpect(jsonPath("$.data.pendingCount").value(0))
                .andExpect(jsonPath("$.data.approvedCount").value(0))
                .andExpect(jsonPath("$.data.rejectedCount").value(0));

        mvc.perform(get("/admin/experts/statistics")).andExpect(status().isUnauthorized());
        for (UserTypeEnum role : new UserTypeEnum[]{UserTypeEnum.EXPERT, UserTypeEnum.CLIENT}) {
            mvc.perform(get("/admin/experts/statistics")
                            .header("Authorization", "Bearer " + jwt.generateToken(900L, role)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void groupedCountsCoverAllProfilesAndChangeWithVerificationState() throws Exception {
        Map<VerificationStatusEnum, ExpertProfile> profiles = new EnumMap<>(VerificationStatusEnum.class);
        profiles.put(VerificationStatusEnum.NOT_SUBMITTED, createProfile(1, VerificationStatusEnum.NOT_SUBMITTED));
        profiles.put(VerificationStatusEnum.PENDING, createProfile(2, VerificationStatusEnum.PENDING));
        profiles.put(VerificationStatusEnum.APPROVED, createProfile(3, VerificationStatusEnum.APPROVED));
        profiles.put(VerificationStatusEnum.REJECTED, createProfile(4, VerificationStatusEnum.REJECTED));
        em.flush();

        getStatisticsAs(jwt.generateToken(900L, UserTypeEnum.ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalExperts").value(4))
                .andExpect(jsonPath("$.data.notSubmittedCount").value(1))
                .andExpect(jsonPath("$.data.pendingCount").value(1))
                .andExpect(jsonPath("$.data.approvedCount").value(1))
                .andExpect(jsonPath("$.data.rejectedCount").value(1));

        profiles.get(VerificationStatusEnum.PENDING)
                .updateVerificationStatus(VerificationStatusEnum.REJECTED, "synthetic test rejection");
        em.flush();

        getStatisticsAs(jwt.generateToken(900L, UserTypeEnum.ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalExperts").value(4))
                .andExpect(jsonPath("$.data.notSubmittedCount").value(1))
                .andExpect(jsonPath("$.data.pendingCount").value(0))
                .andExpect(jsonPath("$.data.approvedCount").value(1))
                .andExpect(jsonPath("$.data.rejectedCount").value(2));
    }

    private org.springframework.test.web.servlet.ResultActions getStatisticsAs(String token) throws Exception {
        return mvc.perform(get("/admin/experts/statistics").header("Authorization", "Bearer " + token));
    }

    private ExpertProfile createProfile(int suffix, VerificationStatusEnum target) {
        User user = User.builder()
                .name("Synthetic Expert " + suffix)
                .phone("0101234000" + suffix)
                .email("synthetic-statistics-" + suffix + "@example.test")
                .userType(UserTypeEnum.EXPERT)
                .build();
        em.persist(user);
        ExpertProfile profile = ExpertProfile.createDefault(user, "Synthetic Company");
        em.persist(profile);
        if (target != VerificationStatusEnum.NOT_SUBMITTED) {
            profile.applyVerification("synthetic");
            if (target == VerificationStatusEnum.APPROVED || target == VerificationStatusEnum.REJECTED) {
                profile.updateVerificationStatus(target, target == VerificationStatusEnum.REJECTED ? "synthetic rejection" : null);
            }
        }
        return profile;
    }
}
