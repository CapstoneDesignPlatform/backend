package com.capdi.backend.domain.admin;

import com.capdi.backend.domain.expert.entity.*;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.global.jwt.JwtUtil;
import jakarta.persistence.EntityManager;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
@Transactional
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-document-verification;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=com.capdi.backend.BackendApplicationTests$TestH2Dialect"
})
class AdminDocumentVerificationTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired JwtUtil jwt;
    @Autowired ExpertFileRepository files;

    @Test
    void adminGetsCurrentBusinessRegistrationCandidatesAndComparisons() throws Exception {
        User expert = user("expert-document");
        ExpertProfile profile = ExpertProfile.createDefault(expert, "Synthetic Company");
        em.persist(profile);
        ExpertFile file = file(profile, FileTypeEnum.BUSINESS_REGISTRATION,
                "사업자등록번호: 123-45-67891\n상호: Synthetic  Demo Company\n대표자: Synthetic Owner\n개업일: 2024-02-29");
        em.persist(BusinessRegistrationInfo.builder().expertProfile(profile).file(file).businessNumber("1234567891")
                .companyName("Synthetic Demo Company").representativeName("Synthetic Owner")
                .openingDate(LocalDate.of(2024, 2, 29)).build());
        profile.applyVerification("Synthetic specialty");
        em.flush();
        org.assertj.core.api.Assertions.assertThat(profile.isReviewDocumentsCurrent()).isTrue();
        org.assertj.core.api.Assertions.assertThat(files.findSubmittedDocument(profile.getId(), file.getId(),
                FileTypeEnum.CERTIFICATE, FileTypeEnum.BUSINESS_REGISTRATION)).isPresent();

        mvc.perform(get(path(expert, file)).param("expectedVersion", "1").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentType").value("BUSINESS_REGISTRATION"))
                .andExpect(jsonPath("$.data.reviewVersion").value(1))
                .andExpect(jsonPath("$.data.ocrRevision").value(1))
                .andExpect(jsonPath("$.data.overallStatus").value("NO_DISCREPANCY_FOUND"))
                .andExpect(jsonPath("$.data.requiresHumanReview").value(true))
                .andExpect(jsonPath("$.data.fields[0].comparisonStatus").value("MATCH"));
    }

    @Test
    void certificateCandidatesExposeMismatchAndAmbiguousEvidenceWithoutAuthenticityClaim() throws Exception {
        User expert = user("certificate-document");
        ExpertProfile profile = ExpertProfile.createDefault(expert, "Synthetic Company");
        em.persist(profile);
        ExpertFile file = file(profile, FileTypeEnum.CERTIFICATE,
                "자격증명: 공인회계사 발급기관: Synthetic Board\n자격번호: CERT-001; CERT-002\n발급일: 2024.02.29");
        em.persist(ExpertCertificate.create(profile, file, "세무사", "CERT-001", LocalDate.of(2024, 2, 29),
                LocalDate.of(2030, 2, 28), "Synthetic Owner"));
        profile.applyVerification("Synthetic specialty");
        em.flush();

        mvc.perform(get(path(expert, file)).param("expectedVersion", "1").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.documentType").value("CERTIFICATE"))
                .andExpect(jsonPath("$.data.overallStatus").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.data.fields[0].comparisonStatus").value("MISMATCH"))
                .andExpect(jsonPath("$.data.fields[1].comparisonStatus").value("UNVERIFIABLE"))
                .andExpect(jsonPath("$.data.fields[4].extractionStatus").value("AMBIGUOUS"));
    }

    @Test
    void unavailableOcrAndStaleOrUnlinkedDocumentsAreNotPresentedAsVerified() throws Exception {
        User expert = user("stale-document");
        ExpertProfile profile = ExpertProfile.createDefault(expert, "Synthetic Company");
        em.persist(profile);
        ExpertFile current = file(profile, FileTypeEnum.CERTIFICATE, null);
        ExpertFile unlinked = file(profile, FileTypeEnum.CERTIFICATE, null);
        em.persist(ExpertCertificate.create(profile, current, "세무사", "CERT-100", LocalDate.now(),
                LocalDate.now().plusYears(1), "Synthetic Owner"));
        profile.applyVerification("Synthetic specialty");
        em.flush();

        mvc.perform(get(path(expert, current)).param("expectedVersion", "1").header("Authorization", admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.overallStatus").value("INSUFFICIENT_EVIDENCE"))
                .andExpect(jsonPath("$.data.fields[0].extractionStatus").value("UNAVAILABLE"));
        mvc.perform(get(path(expert, current)).param("expectedVersion", "2").header("Authorization", admin()))
                .andExpect(status().isConflict());
        mvc.perform(get(path(expert, unlinked)).param("expectedVersion", "1").header("Authorization", admin()))
                .andExpect(status().isNotFound());
        mvc.perform(get(path(expert, current)).param("expectedVersion", "1")).andExpect(status().isUnauthorized());
        mvc.perform(get(path(expert, current)).param("expectedVersion", "1")
                        .header("Authorization", "Bearer " + jwt.generateToken(expert.getId(), UserTypeEnum.EXPERT)))
                .andExpect(status().isForbidden());
    }

    private User user(String suffix) {
        User user = User.builder().name("Synthetic Expert").phone("01012345678").email(suffix + "@example.test")
                .userType(UserTypeEnum.EXPERT).build();
        em.persist(user);
        return user;
    }

    private ExpertFile file(ExpertProfile profile, FileTypeEnum type, String text) {
        return em.merge(ExpertFile.builder().expertProfile(profile).originalName("synthetic.pdf").storedName("synthetic.pdf")
                .filePath("/tmp/not-read.pdf").fileSize(100L).mimeType(MimeTypeEnum.PDF).fileType(type)
                .ocrStatus(text == null ? OcrStatusEnum.NOT_RUN : OcrStatusEnum.SUCCEEDED)
                .ocrRevision(text == null ? 0L : 1L).ocrRawText(text).build());
    }

    private String path(User user, ExpertFile file) {
        return "/admin/experts/" + user.getId() + "/files/" + file.getId() + "/document-verification";
    }

    private String admin() {
        return "Bearer " + jwt.generateToken(900L, UserTypeEnum.ADMIN);
    }
}
