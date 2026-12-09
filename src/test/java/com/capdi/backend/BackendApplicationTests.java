package com.capdi.backend;

import com.capdi.backend.domain.announcement.entity.*;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.expert.entity.*;
import com.capdi.backend.domain.expert.repository.ExpertCertificateRepository;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.expert.repository.BusinessRegistrationInfoRepository;
import com.capdi.backend.domain.expert.repository.BusinessVerificationRepository;
import com.capdi.backend.domain.expert.dto.NtsBusinessResult;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.jwt.JwtUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hibernate.dialect.H2Dialect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:context-test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=com.capdi.backend.BackendApplicationTests$TestH2Dialect"
})
@AutoConfigureMockMvc
@Transactional
public class BackendApplicationTests {
    @TempDir static Path uploadDir;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("file.storage.upload-dir", () -> uploadDir.toString());
    }

    // JobPost and Inquiry still map placeholder enums to VARCHAR columns in the Flyway schema.
    public static class TestH2Dialect extends H2Dialect {
        @Override
        public String getEnumTypeDeclaration(String name, String[] values) {
            return values.length == 0 ? "varchar(255)" : super.getEnumTypeDeclaration(name, values);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwt;
    @Autowired UserRepository users;
    @Autowired ClientRepository clients;
    @Autowired ExpertProfileRepository experts;
    @Autowired ExpertFileRepository files;
    @Autowired ExpertCertificateRepository certificates;
    @Autowired BusinessRegistrationInfoRepository businessRegistrationInfos;
    @Autowired BusinessVerificationRepository businessVerifications;
    @Autowired AnnouncementRepository announcements;
    @Autowired BidRepository bids;

    @Test
    void contextLoads() {
    }

    @Test
    void adminListsAndWorkbooksUseSameSearchAndStatusFilters() throws Exception {
        User admin = createUser(UserTypeEnum.ADMIN, "operator");
        String authorization = bearer(admin);
        User client = createUser(UserTypeEnum.CLIENT, "target-client");
        createUser(UserTypeEnum.CLIENT, "other-client");
        ClientInfo company = clients.save(ClientInfo.builder().user(client)
                .companyName("Target Industries").representativeName("Representative")
                .contact("01012345678").email("company@example.test")
                .businessNumber("123-45-67890").address("Seoul address").build());
        createAnnouncement(company, "CAPDI-SEARCH", AnnouncementProgressStepEnum.STEP_1_REGISTERED);
        createExpert("target-expert", VerificationStatusEnum.PENDING);
        createExpert("target-approved", VerificationStatusEnum.APPROVED);

        mvc.perform(get("/admin/experts").param("keyword", " TARGET ").param("status", "PENDING")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("target-expert"));
        assertWorkbookRow("/admin/excel/experts?keyword=TARGET&status=PENDING", authorization, "target-expert");

        mvc.perform(get("/admin/clients").param("keyword", "INDUSTRIES").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].userId").value(client.getId()))
                .andExpect(jsonPath("$.data.content[0].phone").value(client.getPhone()))
                .andExpect(jsonPath("$.data.content[0].membershipType").value("회원"));
        assertWorkbookRow("/admin/excel/clients?keyword=INDUSTRIES", authorization, "target-client");
        assertWorkbookRow("/admin/excel/clients/" + client.getId(), authorization, "이름");

        mvc.perform(get("/admin/announcements").param("keyword", "industry-not-matched")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/admin/announcements").param("keyword", "industries").param("status", "ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].membershipType").value("회원"))
                .andExpect(jsonPath("$.data[0].businessNumber").value("123-45-67890"));
        mvc.perform(get("/admin/announcements/CAPDI-SEARCH")
                        .header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiredLicense").value("세무사"))
                .andExpect(jsonPath("$.data.capitalScale").value(10))
                .andExpect(jsonPath("$.data.businessNumber").value("123-45-67890"))
                .andExpect(jsonPath("$.data.address").value("Seoul address"))
                .andExpect(jsonPath("$.data.email").value("company@example.test"));
        assertWorkbookRow("/admin/excel/announcements?keyword=industries&status=ACTIVE", authorization, "CAPDI-SEARCH");

        mvc.perform(get("/admin/excel/clients").header(HttpHeaders.AUTHORIZATION, bearer(client)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/excel/clients")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/excel/experts/99999").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNotFound());
    }

    @Test
    void statusChangesAreValidatedAndRecordedOnceWithAuthenticatedAdmin() throws Exception {
        User admin = createUser(UserTypeEnum.ADMIN, "reviewer");
        String authorization = bearer(admin);
        ExpertProfile expert = createExpert("review-subject", VerificationStatusEnum.PENDING);
        String review = "/admin/experts/" + expert.getUser().getId();

        mvc.perform(patch(review + "/verification-status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"verificationStatus\":\"REJECTED\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch(review + "/verification-status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"verificationStatus\":\"REJECTED\",\"expectedVersion\":1}"))
                .andExpect(status().isBadRequest());
        String rejection = "{\"verificationStatus\":\"REJECTED\",\"rejectReason\":\"Missing certificate\",\"expectedVersion\":1}";
        mvc.perform(patch(review + "/verification-status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(rejection))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.rejectedReason").value("Missing certificate"))
                .andExpect(jsonPath("$.data.reviewedAt").isNotEmpty());
        mvc.perform(patch(review + "/verification-status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content(rejection))
                .andExpect(status().isConflict());
        mvc.perform(get("/expert/me/verification-status").header(HttpHeaders.AUTHORIZATION, bearer(expert.getUser())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.verification_request.verification_status").value("REJECTED"))
                .andExpect(jsonPath("$.data.verification_request.rejected_reason").value("Missing certificate"));
        mvc.perform(patch(review + "/verification-status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"verificationStatus\":\"APPROVED\",\"expectedVersion\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(get(review + "/verification-history").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].adminId").value(admin.getId()));

        ClientInfo company = clients.save(ClientInfo.builder().representativeName("Guest").companyName("Company")
                .businessNumber("123-45-67890").address("Seoul")
                .contact("01012345678").email("guest@example.test").build());
        createAnnouncement(company, "CAPDI-CANCEL", AnnouncementProgressStepEnum.STEP_1_REGISTERED);
        createAnnouncement(company, "CAPDI-STARTED", AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED);
        Announcement closeable = createAnnouncement(company, "CAPDI-CLOSE", AnnouncementProgressStepEnum.STEP_2_BID_CLOSED);
        Bid bid = bids.save(Bid.create(closeable, expert.getUser(), BigDecimal.TEN));

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(patch("/admin/announcements/CAPDI-CANCEL/status").header(HttpHeaders.AUTHORIZATION, authorization)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/admin/announcements/CAPDI-CANCEL/status-history").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].adminId").value(admin.getId()))
                .andExpect(jsonPath("$.data.content[0].description").value("status: ACTIVE -> CANCELLED"));
        mvc.perform(patch("/admin/announcements/CAPDI-STARTED/status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch("/admin/announcements/CAPDI-CLOSE/status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CLOSED\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/admin/announcements/CAPDI-CLOSE/status-history").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].description").value("status: ACTIVE -> CLOSED"));
        mvc.perform(get("/admin/announcements/CAPDI-CLOSE").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.bids[0].expertCompany").value("Expert Company"))
                .andExpect(jsonPath("$.data.progressStep").value("STEP_3_EXPERT_SELECTION"));
        bid.select(BigDecimal.TEN);
        mvc.perform(patch("/admin/announcements/CAPDI-CLOSE/status").header(HttpHeaders.AUTHORIZATION, authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void adminCanDownloadAnExpertsDocumentForTheMatchingProfile() throws Exception {
        User admin = createUser(UserTypeEnum.ADMIN, "document-reviewer");
        ExpertProfile expert = createExpert("document-owner", VerificationStatusEnum.PENDING);
        ExpertProfile other = createExpert("other-owner", VerificationStatusEnum.PENDING);
        Path storedFile = Files.writeString(uploadDir.resolve("document.pdf"), "%PDF-test");
        ExpertFile file = files.save(ExpertFile.builder().expertProfile(expert).originalName("자격증.pdf")
                .storedName("document.pdf").filePath(storedFile.toString()).fileSize(Files.size(storedFile))
                .mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.CERTIFICATE).build());
        var certificateType = CertificateTypeCodeEnum.MANAGEMENT_CONSULTANT;
        LocalDate expiry = LocalDate.of(2030, 5, 1);
        certificates.save(ExpertCertificate.create(expert, file, certificateType.getLabel(), "CAPDI-001",
                LocalDate.of(2025, 5, 1), expiry, expert.getUser().getName()));

        mvc.perform(get("/admin/experts").param("keyword", "document-owner").param("status", "PENDING")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].certificates[0].fileId").value(file.getId()));

        Path businessFilePath = Files.writeString(uploadDir.resolve("business-registration.pdf"), "%PDF-test");
        ExpertFile businessFile = files.save(ExpertFile.builder().expertProfile(expert)
                .originalName("사업자등록증.pdf").storedName("business-registration.pdf")
                .filePath(businessFilePath.toString()).fileSize(Files.size(businessFilePath))
                .mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.BUSINESS_REGISTRATION).build());
        businessRegistrationInfos.save(BusinessRegistrationInfo.builder().expertProfile(expert).file(businessFile)
                .businessNumber("987-65-43210").representativeName("대표자")
                .companyName("전문가 업체").openingDate(LocalDate.of(2020, 1, 2)).build());

        mvc.perform(get("/admin/experts/" + expert.getUser().getId() + "/business-registration-info")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(expert.getUser().getId()))
                .andExpect(jsonPath("$.data.name").value("document-owner"))
                .andExpect(jsonPath("$.data.expertField").value("construction"))
                .andExpect(jsonPath("$.data.certificates.length()").value(1))
                .andExpect(jsonPath("$.data.fileName").value("사업자등록증.pdf"))
                .andExpect(jsonPath("$.data.businessNumber").value("987-65-43210"))
                .andExpect(jsonPath("$.data.openingDate").value("2020-01-02"));

        String route = "/admin/experts/" + expert.getUser().getId() + "/files/" + file.getId() + "/download";
        mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andExpect(header().exists(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().bytes(Files.readAllBytes(storedFile)));
        mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, bearer(expert.getUser())))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/experts/" + other.getUser().getId() + "/files/" + file.getId() + "/download")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/admin/experts/" + expert.getUser().getId() + "/certificates")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].expiryDate").value("2030-05-01"));

        byte[] bytes = mvc.perform(get("/admin/excel/experts/" + expert.getUser().getId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getSheetAt(0)).anySatisfy(row -> {
                assertThat(row.getCell(0).getStringCellValue()).isEqualTo(expert.getUser().getName());
                assertThat(row.getCell(4).getStringCellValue()).isEqualTo("2030-05-01");
            });
        }
    }

    @Test
    void adminBusinessInfoIncludesPersistedNtsSummaryAndMarksChangedEvidenceStale() throws Exception {
        User admin = createUser(UserTypeEnum.ADMIN, "nts-reviewer");
        ExpertProfile expert = createExpert("nts-subject", VerificationStatusEnum.PENDING);
        expert.applyVerification("construction");
        Path storedFile = Files.writeString(uploadDir.resolve("nts-business.pdf"), "%PDF-synthetic");
        ExpertFile file = files.save(ExpertFile.builder().expertProfile(expert).originalName("business.pdf")
                .storedName("nts-business.pdf").filePath(storedFile.toString()).fileSize(Files.size(storedFile))
                .mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.BUSINESS_REGISTRATION)
                .ocrStatus(OcrStatusEnum.SUCCEEDED).ocrRevision(3L).build());
        BusinessRegistrationInfo info = businessRegistrationInfos.save(BusinessRegistrationInfo.builder()
                .expertProfile(expert).file(file).businessNumber("123-45-67890")
                .representativeName("Synthetic Representative").companyName("Synthetic Company")
                .inputRevision(4L).build());
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(storedFile)));
        var verification = com.capdi.backend.domain.expert.entity.BusinessVerification.start(info.getId(),
                com.capdi.backend.domain.expert.entity.BusinessVerification.Kind.VALIDATE, file.getId(), hash, 3L, 4L);
        verification.finish(new NtsBusinessResult(NtsBusinessResult.Authenticity.MATCH,
                NtsBusinessResult.BusinessState.ACTIVE, NtsBusinessResult.Failure.NONE), true, true);
        businessVerifications.save(verification);

        String path = "/admin/experts/" + expert.getUser().getId() + "/business-registration-info";
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestNtsVerification.kind").value("VALIDATE"))
                .andExpect(jsonPath("$.data.latestNtsVerification.authenticity").value("MATCH"))
                .andExpect(jsonPath("$.data.latestNtsVerification.businessState").value("ACTIVE"))
                .andExpect(jsonPath("$.data.latestNtsVerification.validity").value("CURRENT"))
                .andExpect(jsonPath("$.data.latestNtsVerification.fileId").value(file.getId()))
                .andExpect(jsonPath("$.data.latestNtsVerification.ocrRevision").value(3))
                .andExpect(jsonPath("$.data.latestNtsVerification.inputRevision").value(4))
                .andExpect(jsonPath("$.data.latestNtsVerification.fileSha256").doesNotExist());

        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(expert.getUser())))
                .andExpect(status().isForbidden());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());

        info.confirm("123-45-67890", "Synthetic Representative", "Updated Synthetic Company", null);
        expert.invalidateReviewDocuments();
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestNtsVerification.validity").value("STALE"));

        ExpertProfile withoutHistory = createExpert("nts-no-history", VerificationStatusEnum.PENDING);
        withoutHistory.applyVerification("construction");
        Path noHistoryPath = Files.writeString(uploadDir.resolve("nts-no-history.pdf"), "%PDF-no-history");
        ExpertFile noHistoryFile = files.save(ExpertFile.builder().expertProfile(withoutHistory).originalName("business.pdf")
                .storedName("nts-no-history.pdf").filePath(noHistoryPath.toString()).fileSize(Files.size(noHistoryPath))
                .mimeType(MimeTypeEnum.PDF).fileType(FileTypeEnum.BUSINESS_REGISTRATION).build());
        businessRegistrationInfos.save(BusinessRegistrationInfo.builder().expertProfile(withoutHistory).file(noHistoryFile)
                .businessNumber("123-45-67890").representativeName("Synthetic Representative")
                .companyName("No History Company").build());
        mvc.perform(get("/admin/experts/" + withoutHistory.getUser().getId() + "/business-registration-info")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.latestNtsVerification").doesNotExist());
    }

    private void assertWorkbookRow(String route, String authorization, String firstCell) throws Exception {
        byte[] bytes = mvc.perform(get(route).header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo(firstCell);
        }
    }

    private ExpertProfile createExpert(String name, VerificationStatusEnum verificationStatus) {
        return experts.save(ExpertProfile.builder().user(createUser(UserTypeEnum.EXPERT, name))
                .specialty("construction").businessName("Expert Company").experienceYears(3).verificationStatus(verificationStatus)
                .isVerified(verificationStatus == VerificationStatusEnum.APPROVED)
                .reviewVersion(verificationStatus == VerificationStatusEnum.PENDING ? 1L : 0L)
                .reviewDocumentsCurrent(verificationStatus == VerificationStatusEnum.PENDING).build());
    }

    private User createUser(UserTypeEnum type, String name) {
        return users.save(User.builder().userType(type).name(name).email(name + "@example.test")
                .phone("01012345678").build());
    }

    private Announcement createAnnouncement(ClientInfo client, String code, AnnouncementProgressStepEnum step) {
        return announcements.save(Announcement.builder().announcementCode(code).clientInfo(client).user(client.getUser())
                .industry(IndustryTypeEnum.CONSTRUCTION).purpose(AnnouncementPurposeEnum.REQUIRED_LICENSE)
                .businessOwnerType(BusinessOwnerTypeEnum.CORPORATION).jobType(JobTypeEnum.LICENSE)
                .capital(BigDecimal.ONE).capitalScale(BigDecimal.TEN).requiredLicense("세무사")
                .progressStep(step).build());
    }

    private String bearer(User user) {
        return "Bearer " + jwt.generateToken(user.getId(), user.getUserType());
    }
}
