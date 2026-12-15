package com.capdi.backend.domain.admin;

import static com.capdi.backend.FlywayAssertions.assertSchemaUpToDate;

import com.capdi.backend.domain.expert.client.GoogleVisionOcrClient;
import com.capdi.backend.domain.expert.client.LocalOcrProvider;
import com.capdi.backend.domain.expert.client.NtsHttpTransport;
import com.capdi.backend.domain.admin.ai.AiDocumentFieldExtractor;
import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.LinkedMultiValueMap;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.net.HttpURLConnection;
import java.net.URL;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/** Full local Chrome flow: real API/JPA/MySQL path, test-only OCR provider, no external provider calls. */
@Tag("mysql-integration")
@Testcontainers
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "server.address=127.0.0.1", "server.port=18082",
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver", "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=true", "spring.flyway.baseline-on-migrate=false", "nts.business.enabled=false",
        "capdi.ocr.ai.enabled=true", "capdi.ocr.ai.external-documents-allowed=true",
        "capdi.ocr.ai.gemini-developer.enabled=false", "capdi.ocr.ai.gemini-developer.free-tier-confirmed=false",
        "OCR_PROVIDER=VISION", "CAPDI_VISION_OCR_ENABLED=true"
})
@Import(SyntheticAiDocumentFieldExtractorConfiguration.class)
class AdminOcrVerificationChromeE2ETest {
    private static final String PLAYWRIGHT_PACKAGE = System.getenv().getOrDefault(
            "CAPDI_E2E_PLAYWRIGHT_PACKAGE", Path.of(System.getProperty("user.home"),
                    ".cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright/package.json").toString());
    private static final String ADMIN_EMAIL = "chrome-ocr-admin@example.test";
    private static final String ADMIN_PASSWORD = "Synthetic-Only-42!";
    private static final String BUSINESS_NUMBER = "1234567891";
    private static final String COMPANY = "Synthetic Review Company";
    private static final String REPRESENTATIVE = "Synthetic Review Owner";
    private static final LocalDate ISSUE_DATE = LocalDate.of(2024, 2, 29);
    private static final LocalDate EXPIRY_DATE = LocalDate.of(2030, 2, 28);

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("capdi_ocr_chrome_e2e")
            .withUsername("ocr_chrome_test")
            .withPassword(UUID.randomUUID().toString())
            .withTmpFs(Map.of("/var/lib/mysql", "rw"))
            .withLabel("capdi.test.scope", "ocr-chrome-e2e");

    @TempDir static Path uploadRoot;
    @LocalServerPort int serverPort;
    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired JwtUtil jwt;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired DataSource dataSource;
    @Autowired Flyway flyway;
    @Autowired LocalOcrProvider localOcr;
    @MockitoBean GoogleVisionOcrClient vision;
    @MockitoBean NtsHttpTransport nts;
    private final java.util.concurrent.atomic.AtomicReference<String> nextOcr = new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicBoolean delegateToLocalOcr = new java.util.concurrent.atomic.AtomicBoolean();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("file.storage.upload-dir", () -> uploadRoot.toString());
        registry.add("jwt.secret", () -> "synthetic-test-only-" + UUID.randomUUID());
    }

    @Test
    void syntheticOcrDocumentsRenderThroughLocalChromeAndIsolatedMysql() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getCatalog()).isEqualTo("capdi_ocr_chrome_e2e");
            assertSchemaUpToDate(flyway);
        }
        assertThat(serverPort).isEqualTo(18082);
        doAnswer(call -> {
            if (call.getArgument(1) != MimeTypeEnum.PDF) throw new AssertionError("Only synthetic PDF OCR is permitted");
            if (delegateToLocalOcr.get()) return localOcr.requestOcr(call.getArgument(0), call.getArgument(1));
            String result = nextOcr.getAndSet(null);
            if (result == null) throw new AssertionError("Unexpected OCR provider call");
            return result;
        }).when(vision).requestOcr(anyString(), any());

        seedAdmin();
        Session admin = adminSession();
        List<Map<String, Object>> scenarios = new ArrayList<>();
        Session staleScenarioExpert = null;
        Map<String, Object> staleScenario = null;
        List<Case> cases = List.of(
                new Case("A_MATCH", "사업자등록번호: 123-45-67891\n상호: " + COMPANY + "\n대표자: " + REPRESENTATIVE + "\n개업연월일: 2024-02-29", Set.of("MATCH"), Set.of()),
                new Case("B_NUMBER_MISMATCH", "사업자등록번호: 111-11-11119\n상호: " + COMPANY + "\n대표자: " + REPRESENTATIVE + "\n개업연월일: 2024-02-29", Set.of("MATCH", "MISMATCH"), Set.of()),
                new Case("C_NAME_MISMATCH", "사업자등록번호: 123-45-67891\n상호: Other Synthetic Company\n대표자: Other Synthetic Owner\n개업연월일: 2024-02-29", Set.of("MISMATCH"), Set.of()),
                new Case("D_AMBIGUOUS", "사업자등록번호: 123-45-67891\n상호: Candidate Alpha\n법인명: Candidate Beta\n대표자: " + REPRESENTATIVE, Set.of("MATCH", "UNVERIFIABLE"), Set.of("AMBIGUOUS", "NOT_FOUND")),
                new Case("E_MISSING", "사업자등록번호: 123-45-67891\n상호: " + COMPANY + "\n대표자: " + REPRESENTATIVE, Set.of("MATCH", "MISSING"), Set.of("NOT_FOUND"))
        );

        for (Case scenario : cases) {
            Prepared prepared = prepareExpert(scenario.label(), scenario.businessText(), certificateText(scenario.label()));
            verifyAdminHttp(prepared, scenario.expectedComparison(), scenario.expectedExtraction());
            scenarios.add(browserScenario(prepared, scenario.label(), scenario.expectedComparison(), scenario.expectedExtraction()));
            if (scenario.label().equals("A_MATCH")) { staleScenarioExpert = prepared.expert(); staleScenario = browserScenario(prepared, scenario.label(), scenario.expectedComparison(), scenario.expectedExtraction()); }
        }

        Prepared certificatePrepared = prepareExpert("F_CERTIFICATE", "사업자등록번호: 123-45-67891\n상호: " + COMPANY
                + "\n대표자: " + REPRESENTATIVE + "\n개업연월일: 2024-02-29", certificateText("F_CERTIFICATE"));
        verifyAdminHttp(certificatePrepared, Set.of("MATCH"), Set.of());
        Map<String, Object> certificateScenario = browserScenario(certificatePrepared, "F_CERTIFICATE",
                Set.of("MATCH", "UNVERIFIABLE"), Set.of());
        certificateScenario.put("targetFileId", certificatePrepared.certificateFileId());
        certificateScenario.put("targetDocument", "CERTIFICATE");
        scenarios.add(certificateScenario);

        Path frontend = Path.of(System.getProperty("user.dir")).getParent().resolve("frontend").toAbsolutePath();
        Path viteConfig = Files.createTempFile("capdi-ocr-chrome-vite-", ".mjs");
        Path browserScript = Files.createTempFile("capdi-ocr-chrome-playwright-", ".mjs");
        Path viteLog = Files.createTempFile("capdi-ocr-chrome-vite-", ".log");
        Path browserLog = Files.createTempFile("capdi-ocr-chrome-browser-", ".log");
        Process vite = null;
        try {
            Files.writeString(viteConfig, "export default { server: { host: '127.0.0.1', port: 5174, strictPort: true, proxy: { '/api': { target: 'http://127.0.0.1:18082', changeOrigin: true } } } };", StandardCharsets.UTF_8);
            Files.writeString(browserScript, browserScript(), StandardCharsets.UTF_8);
            ProcessBuilder viteBuilder = new ProcessBuilder("node", frontend.resolve("node_modules/vite/bin/vite.js").toString(),
                    "--config", viteConfig.toString(), "--host", "127.0.0.1", "--port", "5174", "--strictPort")
                    .directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(viteLog.toFile());
            viteBuilder.environment().put("VITE_API_MODE", "http");
            viteBuilder.environment().put("VITE_API_BASE_URL", "/api");
            vite = viteBuilder.start();
            awaitVite(vite);

            ProcessBuilder browserBuilder = new ProcessBuilder("node", browserScript.toString())
                    .directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(browserLog.toFile());
            browserBuilder.environment().put("CAPDI_E2E_ADMIN_TOKEN", admin.token());

            browserBuilder.environment().put("CAPDI_E2E_SCENARIOS", mapper.writeValueAsString(scenarios));
            browserBuilder.environment().put("CAPDI_E2E_STALE_USER_ID", String.valueOf(staleScenario.get("userId")));
            browserBuilder.environment().put("CAPDI_E2E_STALE_EXPERT_TOKEN", staleScenarioExpert.token());
            browserBuilder.environment().put("CAPDI_E2E_SENSITIVE_MARKERS", mapper.writeValueAsString(List.of(
                    ADMIN_EMAIL, ADMIN_PASSWORD, "01000000000", "SYNTHETIC OCR TEST ONLY", BUSINESS_NUMBER,
                    "111-11-11119", COMPANY, REPRESENTATIVE, "Other Synthetic Company", "Other Synthetic Owner",
                    "Candidate Alpha", "Candidate Beta", "Synthetic Credential Board", "SYNTH-CERT-F_CERTIFICATE")));
            browserBuilder.environment().put("CAPDI_E2E_PLAYWRIGHT_PACKAGE", PLAYWRIGHT_PACKAGE);
            Process browser = browserBuilder.start();
            assertThat(browser.waitFor(180, TimeUnit.SECONDS)).isTrue();
            String output = Files.readString(browserLog, StandardCharsets.UTF_8);
            assertThat(browser.exitValue()).as("Chrome result (details remain synthetic and token-free)").isZero();
            JsonNode summary = mapper.readTree(output.lines().filter(line -> line.startsWith("CAPDI_CHROME_RESULT=")).findFirst().orElseThrow()
                    .substring("CAPDI_CHROME_RESULT=".length()));
            assertThat(summary.path("login").asText()).isEqualTo("PASS");
            assertThat(summary.path("renderedCases").asInt()).isEqualTo(scenarios.size());
            assertThat(summary.path("externalRequests").asInt()).isZero();
            assertThat(summary.path("sensitiveConsoleExposures").asInt()).isZero();
            assertThat(summary.path("staleConflict").asText()).isEqualTo("409_RELOADED_TO_VERSION_2");
            assertThat(summary.path("automaticDecisionMutations").asInt()).isZero();
            System.out.println("CAPDI_CHROME_E2E " + summary);
        } finally {
            if (vite != null) vite.destroy();
            if (vite != null && !vite.waitFor(5, TimeUnit.SECONDS)) vite.destroyForcibly();
            deleteTemporaryFile(viteConfig);
            deleteTemporaryFile(browserScript);
            deleteTemporaryFile(viteLog);
            deleteTemporaryFile(browserLog);
        }
    }

    @Test
    void realTesseractUploadPersistsOcrAndAdminRuleAndAiApisUseCurrentRevision() throws Exception {
        String executable = System.getenv("CAPDI_TESSERACT_EXECUTABLE");
        String tessdata = System.getenv("TESSDATA_PREFIX");
        Path font = Path.of(System.getenv().getOrDefault("CAPDI_TEST_KOREAN_FONT", "C:/Windows/Fonts/malgun.ttf"));
        org.junit.jupiter.api.Assumptions.assumeTrue(executable != null && Files.isRegularFile(Path.of(executable)),
                "Real Tesseract executable is required for this integration test");
        org.junit.jupiter.api.Assumptions.assumeTrue(tessdata != null && Files.isDirectory(Path.of(tessdata)),
                "Real kor+eng tessdata is required for this integration test");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(font), "Synthetic Korean PDF font is unavailable");
        delegateToLocalOcr.set(true);
        doAnswer(call -> {
            if (call.getArgument(1) != MimeTypeEnum.PDF) throw new AssertionError("Only synthetic PDF OCR is permitted");
            return localOcr.requestOcr(call.getArgument(0), call.getArgument(1));
        }).when(vision).requestOcr(anyString(), any());
        seedAdmin();
        SyntheticAiDocumentFieldExtractorConfiguration.AVAILABILITY_CHECKS.set(0);
        SyntheticAiDocumentFieldExtractorConfiguration.RESULT_SCENARIO.set(0);

        Session expert = signupExpert("REAL_LOCAL_OCR");
        byte[] businessPdf = textPdf(List.of(
                "Business Registration Number: 123-45-67891",
                "\uC0C1\uD638: CAPDI SYNTHETIC COMPANY",
                "\uB300\uD45C\uC790: OCR OWNER",
                "2024-02-29"));
        exportSyntheticDockerFixture(businessPdf);
        long businessFile = upload(expert, "BUSINESS_REGISTRATION", businessPdf);
        json(expert, HttpMethod.POST, "/files/" + businessFile + "/ocr", null, 200);
        JsonNode persistedOcr = json(expert, HttpMethod.GET, "/files/" + businessFile + "/ocr", null, 200).path("data");
        assertThat(persistedOcr.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(persistedOcr.path("revision").asLong()).isEqualTo(1L);
        assertThat(persistedOcr.path("text").asText()).contains("123", "2024");
        String ocrText = persistedOcr.path("text").asText();

        JsonNode business = json(expert, HttpMethod.POST, "/expert/me/business-registration-info",
                Map.of("file_id", businessFile, "business_number", BUSINESS_NUMBER,
                        "representative_name", "OCR OWNER", "company_name", "CAPDI SYNTHETIC COMPANY"), 200).path("data");
        long certificateFile = upload(expert, "CERTIFICATE", textPdf(List.of(
                "Certificate name: \uC138\uBB34\uC0AC",
                "Certificate number: SYN-CERT-REAL-001",
                "Issuing authority: Synthetic Credential Board",
                "Issue date: 2024-02-29",
                "Expiry date: 2030-02-28")));
        json(expert, HttpMethod.POST, "/files/" + certificateFile + "/ocr", null, 200);
        JsonNode certificateOcr = json(expert, HttpMethod.GET, "/files/" + certificateFile + "/ocr", null, 200).path("data");
        assertThat(certificateOcr.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(certificateOcr.path("revision").asLong()).isEqualTo(1L);
        json(expert, HttpMethod.POST, "/expert/me/certificates", Map.of(
                "certificate_name", "\uC138\uBB34\uC0AC", "certificate_number", "SYN-CERT-REAL-001",
                "issue_date", "2024-02-29", "expiry_date", "2030-02-28", "owner_name", "OCR OWNER",
                "file_id", certificateFile), 200);
        json(expert, HttpMethod.POST, "/expert/me/verification-requests", Map.of("specialty", "\uC138\uBB34\uC0AC"), 200);
        JsonNode profile = json(expert, HttpMethod.GET, "/expert/me/profile", null, 200).path("data");
        long userId = profile.at("/user/id").asLong();
        Session admin = adminSession();
        JsonNode detail = json(admin, HttpMethod.GET, "/admin/experts/" + userId, null, 200).path("data");
        assertThat(detail.path("reviewVersion").asLong()).isEqualTo(1L);
        assertThat(detail.path("reviewDocumentsCurrent").asBoolean()).isTrue();

        JsonNode rules = json(admin, HttpMethod.GET, "/admin/experts/" + userId + "/files/" + businessFile
                + "/document-verification?expectedVersion=1", null, 200).path("data");
        assertThat(rules.path("ocrStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(rules.path("ocrRevision").asLong()).isEqualTo(1L);
        assertThat(rules.path("reviewVersion").asLong()).isEqualTo(1L);
        assertThat(rules.path("fileId").asLong()).isEqualTo(businessFile);
        assertThat(rules.path("fields").isArray()).isTrue();
        assertThat(rules.path("requiresHumanReview").asBoolean()).isTrue();
        assertThat(field(rules, "businessNumber").path("comparisonStatus").asText()).isEqualTo("MATCH");
        assertThat(field(rules, "companyName").path("comparisonStatus").asText()).isEqualTo("MATCH");
        assertThat(field(rules, "representativeName").path("comparisonStatus").asText()).isEqualTo("MATCH");
        assertThat(field(rules, "openingDate").path("comparisonStatus").asText()).isEqualTo("MISSING");
        assertThat(business.path("id").asLong()).isPositive();
        JsonNode certificateRules = json(admin, HttpMethod.GET, "/admin/experts/" + userId + "/files/" + certificateFile
                + "/document-verification?expectedVersion=1", null, 200).path("data");
        assertThat(certificateRules.path("ocrStatus").asText()).isEqualTo("SUCCEEDED");
        assertThat(certificateRules.path("ocrRevision").asLong()).isEqualTo(1L);

        String aiPath = "/admin/experts/" + userId + "/files/" + businessFile
                + "/document-verification/ai-assist?expectedVersion=1";
        JsonNode aiUnavailable = json(admin, HttpMethod.POST, aiPath, null, 200).path("data");
        assertThat(aiUnavailable.path("status").asText()).isEqualTo("NOT_CONFIGURED");
        JsonNode ai = json(admin, HttpMethod.POST, aiPath, null, 200).path("data");
        assertThat(ai.path("ocrRevision").asLong()).isEqualTo(1L);
        assertThat(ai.path("reviewVersion").asLong()).isEqualTo(1L);
        assertThat(ai.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(field(ai, "openingDate").path("evidenceStatus").asText()).isEqualTo("UNVERIFIABLE");
        assertThat(field(ai, "openingDate").path("value").asText()).isEqualTo("2024-02-29");
        assertThat(field(ai, "openingDate").path("evidence").asText()).isNotBlank();
        JsonNode stillPending = json(expert, HttpMethod.GET, "/expert/me/verification-status", null, 200).path("data");
        assertThat(stillPending.at("/verification_request/verification_status").asText()).isEqualTo("PENDING");
        assertThat(ocrText).doesNotContain("SYNTHETIC OCR TEST ONLY");
    }

    @Test
    void aiAssistApiAndChromeUseOnlySyntheticProviderAndIsolatedMysql() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getCatalog()).isEqualTo("capdi_ocr_chrome_e2e");
            assertSchemaUpToDate(flyway);
        }
        assertThat(serverPort).isEqualTo(18082);
        doAnswer(call -> {
            if (call.getArgument(1) != MimeTypeEnum.PDF) throw new AssertionError("Only synthetic PDF OCR is permitted");
            String result = nextOcr.getAndSet(null);
            if (result == null) throw new AssertionError("Unexpected OCR provider call");
            return result;
        }).when(vision).requestOcr(anyString(), any());
        seedAdmin();
        var admin = adminSession();
        SyntheticAiDocumentFieldExtractorConfiguration.AVAILABILITY_CHECKS.set(0);
        SyntheticAiDocumentFieldExtractorConfiguration.RESULT_SCENARIO.set(0);

        Prepared notConfigured = prepareExpert("AI_NOT_CONFIGURED", aiBusinessText("SYNTH_AI_VALID"), certificateText("AI_NOT_CONFIGURED"));
        JsonNode unavailable = aiResponse(admin, notConfigured, notConfigured.businessFileId(), notConfigured.reviewVersion(), 200);
        assertThat(unavailable.path("status").asText()).isEqualTo("NOT_CONFIGURED");

        Prepared notNeeded = prepareExpert("AI_NOT_NEEDED", "사업자등록번호: " + BUSINESS_NUMBER
                + "\n상호: " + COMPANY + "\n대표자: " + REPRESENTATIVE + "\n개업연월일: 2024-02-29", certificateText("AI_NOT_NEEDED"));
        JsonNode noFallbackNeeded = aiResponse(admin, notNeeded, notNeeded.businessFileId(), notNeeded.reviewVersion(), 200);
        assertThat(noFallbackNeeded.path("status").asText()).isEqualTo("NOT_NEEDED");

        Prepared completed = prepareExpert("AI_COMPLETED", aiBusinessText("SYNTH_AI_VALID"), certificateText("AI_COMPLETED"));
        JsonNode rule = json(admin, HttpMethod.GET, verificationPath(completed, completed.businessFileId()), null, 200).path("data");
        assertThat(rule.path("ocrRevision").asLong()).isEqualTo(1L);
        assertThat(rule.path("fields").findValue("field")).isNotNull();
        assertThat(rule.path("fields").findValuesAsText("field")).contains("openingDate");
        assertThat(rule.path("fields").findValuesAsText("extractionStatus")).contains("NOT_FOUND");
        JsonNode completedData = aiResponse(admin, completed, completed.businessFileId(), completed.reviewVersion(), 200);
        assertThat(completedData.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(completedData.path("ocrRevision").asLong()).isEqualTo(rule.path("ocrRevision").asLong());
        JsonNode validField = findField(completedData, "openingDate");
        assertThat(validField.path("value").asText()).isEqualTo("2024-02-29");
        assertThat(validField.path("evidenceStatus").asText()).isEqualTo("VERIFIED");
        assertThat(validField.path("comparisonStatus").asText()).isEqualTo("MATCH");

        Prepared rejected = prepareExpert("AI_REJECTED", aiBusinessText("SYNTH_AI_HALLUCINATION"), certificateText("AI_REJECTED"));
        JsonNode rejectedData = aiResponse(admin, rejected, rejected.businessFileId(), rejected.reviewVersion(), 200);
        JsonNode rejectedField = findField(rejectedData, "openingDate");
        assertThat(rejectedData.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(rejectedField.path("evidenceStatus").asText()).isEqualTo("REJECTED");
        assertThat(rejectedField.path("value").isNull()).isTrue();

        Prepared failed = prepareExpert("AI_FAILED", aiBusinessText("SYNTH_AI_FAILURE"), certificateText("AI_FAILED"));
        JsonNode failedData = aiResponse(admin, failed, failed.businessFileId(), failed.reviewVersion(), 200);
        assertThat(failedData.path("status").asText()).isEqualTo("FAILED");
        assertThat(failedData.path("fields").isEmpty()).isTrue();

        Prepared oversized = prepareExpert("AI_TOO_LARGE", "SYNTH_AI_VALID\n" + "x".repeat(100_001), certificateText("AI_TOO_LARGE"));
        JsonNode sizeLimited = aiResponse(admin, oversized, oversized.businessFileId(), oversized.reviewVersion(), 200);
        assertThat(sizeLimited.path("status").asText()).isEqualTo("INPUT_TOO_LARGE");
        assertThat(sizeLimited.path("ocrRevision").asLong()).isEqualTo(1L);

        assertThat(aiResponse(admin, completed, completed.businessFileId(), completed.reviewVersion() + 1, 409)).isNotNull();
        assertThat(aiResponse(completed.expert(), completed, completed.businessFileId(), completed.reviewVersion(), 403)).isNotNull();
        var anonymous = http.exchange(base() + aiPath(completed, completed.businessFileId(), completed.reviewVersion()),
                HttpMethod.POST, new HttpEntity<>(null, headers(null)), String.class);
        assertThat(anonymous.getStatusCode().value()).isEqualTo(401);
        Prepared otherExpert = prepareExpert("AI_OTHER_OWNER", aiBusinessText("SYNTH_AI_VALID"), certificateText("AI_OTHER_OWNER"));
        var foreign = http.exchange(base() + aiPath(completed, otherExpert.businessFileId(), completed.reviewVersion()),
                HttpMethod.POST, new HttpEntity<>(null, headers(admin)), String.class);
        assertThat(foreign.getStatusCode().value()).isEqualTo(404);

        JsonNode verification = json(completed.expert(), HttpMethod.GET, "/expert/me/verification-status", null, 200).path("data");
        assertThat(verification.at("/verification_request/verification_status").asText()).isEqualTo("PENDING");

        List<Map<String, Object>> aiScenarios = List.of(
                aiBrowserScenario("AI_NOT_CONFIGURED", notConfigured),
                aiBrowserScenario("AI_NOT_NEEDED", notNeeded),
                aiBrowserScenario("AI_COMPLETED", completed),
                aiBrowserScenario("AI_REJECTED", rejected),
                aiBrowserScenario("AI_FAILED", failed));
        SyntheticAiDocumentFieldExtractorConfiguration.AVAILABILITY_CHECKS.set(0);
        SyntheticAiDocumentFieldExtractorConfiguration.RESULT_SCENARIO.set(0);
        runAiChrome(aiScenarios, completed);
    }

    private JsonNode aiResponse(Session session, Prepared prepared, long fileId, long expectedVersion, int status) throws Exception {
        String path = aiPath(prepared, fileId, expectedVersion);
        var response = http.exchange(base() + path, HttpMethod.POST, new HttpEntity<>(null, headers(session)), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        if (status != 200) return mapper.createObjectNode().put("httpStatus", status);
        return mapper.readTree(response.getBody()).path("data");
    }

    private String aiPath(Prepared prepared, long fileId, long expectedVersion) {
        return "/admin/experts/" + prepared.userId() + "/files/" + fileId
                + "/document-verification/ai-assist?expectedVersion=" + expectedVersion;
    }

    private JsonNode findField(JsonNode response, String field) {
        for (JsonNode candidate : response.path("fields")) if (candidate.path("field").asText().equals(field)) return candidate;
        throw new AssertionError("Synthetic AI field result missing");
    }

    private String aiBusinessText(String marker) {
        return "사업자등록번호: " + BUSINESS_NUMBER + "\n상호: " + COMPANY + "\n대표자: " + REPRESENTATIVE
                + "\n" + marker + "\n참고 메모: 2024-02-29";
    }

    private Map<String, Object> aiBrowserScenario(String label, Prepared prepared) {
        return Map.of("label", label, "userId", prepared.userId(), "fileId", prepared.businessFileId(),
                "reviewVersion", prepared.reviewVersion());
    }

    private void runAiChrome(List<Map<String, Object>> scenarios, Prepared stale) throws Exception {
        Session admin = adminSession();
        Path frontend = Path.of(System.getProperty("user.dir")).getParent().resolve("frontend").toAbsolutePath();
        Path config = Files.createTempFile("capdi-ai-assist-vite-", ".mjs");
        Path script = Files.createTempFile("capdi-ai-assist-chrome-", ".mjs");
        Path viteLog = Files.createTempFile("capdi-ai-assist-vite-", ".log");
        Path browserLog = Files.createTempFile("capdi-ai-assist-chrome-", ".log");
        Process vite = null;
        try {
            Files.writeString(config, "export default { server: { host: '127.0.0.1', port: 5175, strictPort: true, proxy: { '/api': { target: 'http://127.0.0.1:18082', changeOrigin: true } } } };", StandardCharsets.UTF_8);
            Files.writeString(script, aiBrowserScript(), StandardCharsets.UTF_8);
            var viteBuilder = new ProcessBuilder("node", frontend.resolve("node_modules/vite/bin/vite.js").toString(), "--config", config.toString(), "--host", "127.0.0.1", "--port", "5175", "--strictPort");
            viteBuilder.directory(frontend.toFile()).redirectErrorStream(true).redirectOutput(viteLog.toFile());
            // Local-only proxy and HTTP mode; shared vite.config.ts remains untouched.
            viteBuilder.environment().put("VITE_API_MODE", "http");
            viteBuilder.environment().put("VITE_API_BASE_URL", "/api");
            vite = viteBuilder.start();
            awaitVite(vite, 5175);

            var browserBuilder = new ProcessBuilder("node", script.toString()).directory(frontend.toFile())
                    .redirectErrorStream(true).redirectOutput(browserLog.toFile());
            browserBuilder.environment().put("CAPDI_E2E_ADMIN_TOKEN", admin.token());

            browserBuilder.environment().put("CAPDI_E2E_AI_SCENARIOS", mapper.writeValueAsString(scenarios));
            browserBuilder.environment().put("CAPDI_E2E_STALE_USER_ID", String.valueOf(stale.userId()));
            browserBuilder.environment().put("CAPDI_E2E_STALE_EXPERT_TOKEN", stale.expert().token());
            browserBuilder.environment().put("CAPDI_E2E_SENSITIVE_MARKERS", mapper.writeValueAsString(List.of(
                    ADMIN_EMAIL, ADMIN_PASSWORD, "SYNTHETIC OCR TEST ONLY", BUSINESS_NUMBER, COMPANY, REPRESENTATIVE,
                    "SYNTH_AI_VALID", "SYNTH_AI_HALLUCINATION", "SYNTH_AI_FAILURE", "2099-01-01")));
            browserBuilder.environment().put("CAPDI_E2E_PLAYWRIGHT_PACKAGE", PLAYWRIGHT_PACKAGE);
            Process browser = browserBuilder.start();
            assertThat(browser.waitFor(150, TimeUnit.SECONDS)).isTrue();
            String output = Files.readString(browserLog, StandardCharsets.UTF_8);
            String safeOutput = output;
            for (String sensitive : List.of(ADMIN_EMAIL, ADMIN_PASSWORD, BUSINESS_NUMBER, COMPANY, REPRESENTATIVE,
                    "SYNTHETIC OCR TEST ONLY", "SYNTH_AI_VALID", "SYNTH_AI_HALLUCINATION", "SYNTH_AI_FAILURE", "2099-01-01", stale.expert().token())) {
                safeOutput = safeOutput.replace(sensitive, "[redacted]");
            }
            assertThat(browser.exitValue()).as("Synthetic AI Chrome E2E output: " + safeOutput.lines().skip(Math.max(0, safeOutput.lines().count() - 12)).toList()).isZero();
            JsonNode summary = mapper.readTree(output.lines().filter(line -> line.startsWith("CAPDI_AI_CHROME_RESULT=")).findFirst().orElseThrow()
                    .substring("CAPDI_AI_CHROME_RESULT=".length()));
            assertThat(summary.path("login").asText()).isEqualTo("PASS");
            assertThat(summary.path("renderedStatuses").asInt()).isEqualTo(scenarios.size());
            assertThat(summary.path("aiPostCount").asInt()).isEqualTo(7);
            assertThat(summary.path("staleConflict").asText()).isEqualTo("409_RELOADED_TO_VERSION_2");
            assertThat(summary.path("automaticDecisionMutations").asInt()).isZero();
            assertThat(summary.path("externalRequests").asInt()).isZero();
            assertThat(summary.path("sensitiveConsoleExposures").asInt()).isZero();
            System.out.println("CAPDI_AI_CHROME_E2E " + summary);
        } finally {
            if (vite != null) vite.destroy();
            if (vite != null && !vite.waitFor(5, TimeUnit.SECONDS)) vite.destroyForcibly();
            deleteTemporaryFile(config); deleteTemporaryFile(script); if (!"true".equalsIgnoreCase(System.getenv("CAPDI_KEEP_CHROME_LOGS"))) { deleteTemporaryFile(viteLog); deleteTemporaryFile(browserLog); }
        }
    }

    private void awaitVite(Process process, int port) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline && process.isAlive()) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/admin/login").openConnection();
                connection.setRequestMethod("GET"); connection.setConnectTimeout(1000); connection.setReadTimeout(1500);
                if (connection.getResponseCode() == 200) return;
            } catch (Exception ignored) { Thread.sleep(300); }
            finally { if (connection != null) connection.disconnect(); }
        }
        throw new AssertionError("Local AI test Vite did not become ready");
    }

    private String aiBrowserScript() {
        return """
                import { createRequire } from 'node:module';
                const require = createRequire(process.env.CAPDI_E2E_PLAYWRIGHT_PACKAGE);
                const { chromium } = require('playwright');
                const scenarios = JSON.parse(process.env.CAPDI_E2E_AI_SCENARIOS);
                const front = 'http://127.0.0.1:5175';
                const browser = await chromium.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: true });
                let externalRequests=0, consoleErrors=0, sensitiveConsoleExposures=0, automaticDecisionMutations=0, aiPostCount=0;
                const consoleErrorKinds=[];
                try {
                  const context=await browser.newContext();
                  await context.route('**/*', route=>{const u=new URL(route.request().url()); if(u.origin!==front){externalRequests++;return route.abort();}return route.continue();});
                  const page=await context.newPage(); const sensitive=JSON.parse(process.env.CAPDI_E2E_SENSITIVE_MARKERS); sensitive.push(process.env.CAPDI_E2E_STALE_EXPERT_TOKEN);
                  page.on('console',m=>{if(m.type()==='error'){consoleErrors++;const status=m.text().match(/(401|403|404|409|5[0-9]{2})/);consoleErrorKinds.push(status?'HTTP_'+status[1]+'_RESOURCE_FAILURE':/Failed to load resource/.test(m.text())?'HTTP_RESOURCE_FAILURE':'OTHER_CONSOLE_ERROR');}if(sensitive.some(v=>v&&m.text().includes(v)))sensitiveConsoleExposures++;});
                  page.on('pageerror',()=>{consoleErrors++;consoleErrorKinds.push('PAGE_JS_EXCEPTION');});
                  page.on('request',r=>{const u=new URL(r.url());if(u.pathname.includes('/ai-assist')&&r.method()==='POST')aiPostCount++;if(u.pathname.includes('/verification-status')&&r.method()==='PATCH')automaticDecisionMutations++;});
                  await page.goto(front,{waitUntil:'domcontentloaded'});await page.evaluate(token=>localStorage.setItem('serviceplatform.accessToken',token),process.env.CAPDI_E2E_ADMIN_TOKEN);await page.goto(front+'/admin/projects',{waitUntil:'domcontentloaded'});
                  sensitive.push(await page.evaluate(()=>localStorage.getItem('serviceplatform.accessToken')));
                  for(const scenario of scenarios){
                    await page.goto(front+'/admin/experts/detail/'+scenario.userId,{waitUntil:'domcontentloaded'});
                    const sections=page.locator('section[aria-label="OCR 문서 정보 대조"]');await sections.first().waitFor({timeout:20000});let target=null;
                    for(let i=0;i<await sections.count();i++){const section=sections.nth(i);const [r]=await Promise.all([page.waitForResponse(r=>r.url().includes('/document-verification?')&&r.request().method()==='GET',{timeout:20000}),section.getByRole('button',{name:/문서 정보 분석|최신 OCR로 다시 분석/}).click()]);const d=(await r.json()).data;if(r.ok()&&d.fileId===scenario.fileId){target=section;break;}}
                    if(!target)throw new Error('Could not locate AI scenario document');
                    const button=target.getByRole('button',{name:/AI 보조 분석 요청/});const before=aiPostCount;
                    if(scenario.label==='AI_COMPLETED') await button.evaluate(el=>{el.click();el.click();});
                    else await button.click();
                    const [aiResponse]=await Promise.all([page.waitForResponse(r=>r.url().includes('/ai-assist')&&r.request().method()==='POST',{timeout:20000})]);
                    const envelope=await aiResponse.json();const expectedStatus=scenario.label==='AI_REJECTED'?'COMPLETED':scenario.label.replace('AI_','');if(!aiResponse.ok()||envelope?.data?.status!==expectedStatus)throw new Error('AI response status mismatch for '+scenario.label);
                    await target.getByText(({NOT_CONFIGURED:'미설정 · 규칙 결과만 사용',NOT_NEEDED:'추가 추출 불필요',COMPLETED:'보조 분석 완료',REJECTED:'보조 분석 완료',FAILED:'분석 실패 · 규칙 결과 유지'})[envelope.data.status],{exact:false}).waitFor({timeout:15000});
                    const visible=await target.innerText();
                    if(scenario.label==='AI_COMPLETED'&&(!visible.includes('2024-02-29')||!visible.includes('openingDate')||!visible.includes('VERIFIED')))throw new Error('Verified AI evidence not rendered');
                    if(scenario.label==='AI_REJECTED'&&(visible.includes('2099-01-01')||!visible.includes('REJECTED')))throw new Error('Rejected hallucination was exposed');
                    if(scenario.label==='AI_FAILED'&&!await target.getByRole('button',{name:'AI 보조 분석 다시 시도'}).isVisible())throw new Error('AI retry control missing');
                    if(scenario.label==='AI_COMPLETED'&&aiPostCount-before!==1)throw new Error('Duplicate AI POST was not blocked');
                  }
                  const stale=scenarios.find(s=>s.label==='AI_COMPLETED');
                  await page.goto(front+'/admin/experts/detail/'+stale.userId,{waitUntil:'domcontentloaded'});
                  const section=page.locator('section[aria-label="OCR 문서 정보 대조"]').first();
                  // Render and retain a prior AI result, then change only the isolated synthetic submission.
                  const [ruleResponse]=await Promise.all([page.waitForResponse(r=>r.url().includes('/document-verification?')&&r.request().method()==='GET',{timeout:20000}),section.getByRole('button',{name:'문서 정보 분석'}).click()]);
                  if(!ruleResponse.ok())throw new Error('Stale setup rule analysis failed');
                  const [priorAi]=await Promise.all([page.waitForResponse(r=>r.url().includes('/ai-assist')&&r.request().method()==='POST',{timeout:20000}),section.getByRole('button',{name:'AI 보조 분석 요청'}).click()]);if(!priorAi.ok())throw new Error('Prior AI result failed');
                  const adminToken=await page.evaluate(()=>localStorage.getItem('serviceplatform.accessToken'));
                  const changed=await page.evaluate(async({userId,adminToken,expertToken})=>{const r=await fetch('/api/admin/experts/'+userId+'/verification-status',{method:'PATCH',headers:{'Content-Type':'application/json',Authorization:'Bearer '+adminToken},body:JSON.stringify({verificationStatus:'REJECTED',rejectReason:'Synthetic only',expectedVersion:1})});if(!r.ok)return r.status;const a=await fetch('/api/expert/me/verification-requests',{method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+expertToken},body:JSON.stringify({specialty:'세무사'})});return a.status;},{userId:Number(process.env.CAPDI_E2E_STALE_USER_ID),adminToken,expertToken:process.env.CAPDI_E2E_STALE_EXPERT_TOKEN});
                  if(changed!==200)throw new Error('Could not prepare synthetic stale review version');const mutationBaseline=automaticDecisionMutations;
                  const reloadedDetail=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/admin/experts/'+stale.userId&&r.request().method()==='GET'&&r.status()===200,{timeout:20000});
                  const staleResponse=page.waitForResponse(r=>r.url().includes('/ai-assist')&&r.request().method()==='POST'&&r.status()===409,{timeout:20000});await section.getByRole('button',{name:'AI 보조 분석 요청'}).click();await staleResponse;
                  await page.getByText('제출본이 변경되었습니다. 새로 조회한 서류를 확인해 주세요.',{exact:true}).waitFor({timeout:20000});const currentDetail=(await reloadedDetail).json();const currentReview=await currentDetail;if(currentReview.data.reviewVersion!==2||!currentReview.data.reviewDocumentsCurrent)throw new Error('Latest detail version was not reloaded');
                  const reloadedSection=page.locator('section[aria-label="OCR 문서 정보 대조"]').first();if(await page.getByText('AI 상태:',{exact:false}).count())throw new Error('Stale AI result was not cleared');
                  const [currentRules]=await Promise.all([page.waitForResponse(r=>r.url().includes('/document-verification?')&&r.request().method()==='GET'&&r.status()===200,{timeout:20000}),reloadedSection.getByRole('button',{name:'문서 정보 분석'}).click()]);if((await currentRules.json()).data.reviewVersion!==2)throw new Error('Current rule analysis did not use version 2');await page.getByText('신청본 version 2',{exact:false}).first().waitFor({timeout:20000});
                  if(await page.getByText('AI 상태:',{exact:false}).count())throw new Error('Stale AI result was not cleared');if(automaticDecisionMutations!==mutationBaseline)throw new Error('AI action changed review decision');
                  if(aiPostCount!==7)throw new Error('Unexpected AI POST count '+aiPostCount);
                  console.log('CAPDI_AI_CHROME_RESULT='+JSON.stringify({login:'PASS',renderedStatuses:scenarios.length,aiPostCount,staleConflict:'409_RELOADED_TO_VERSION_2',automaticDecisionMutations:automaticDecisionMutations-mutationBaseline,externalRequests,consoleErrors,consoleErrorKinds,sensitiveConsoleExposures}));await context.close();
                } finally {await browser.close();}
                """;
    }

    private void seedAdmin() {
        if (users.findByEmail(ADMIN_EMAIL).isEmpty()) {
            users.saveAndFlush(User.builder().userType(UserTypeEnum.ADMIN).name("Synthetic Review Admin")
                    .email(ADMIN_EMAIL).phone("01000000000").password(passwordEncoder.encode(ADMIN_PASSWORD)).build());
        }
    }

    private Prepared prepareExpert(String label, String businessText, String certificateOcrText) throws Exception {
        Session expert = signupExpert(label);
        long businessFile = upload(expert, "BUSINESS_REGISTRATION");
        runOcr(expert, businessFile, businessText);
        var business = Map.of("file_id", businessFile, "business_number", BUSINESS_NUMBER,
                "representative_name", REPRESENTATIVE, "company_name", COMPANY, "opening_date", "2024-02-29");
        JsonNode info = json(expert, HttpMethod.POST, "/expert/me/business-registration-info", business, 200).path("data");
        long certificateFile = upload(expert, "CERTIFICATE");
        runOcr(expert, certificateFile, certificateOcrText);
        var certificate = Map.of("certificate_name", "세무사", "certificate_number", "SYNTH-CERT-" + label,
                "issue_date", ISSUE_DATE.toString(), "expiry_date", EXPIRY_DATE.toString(),
                "owner_name", "Synthetic Review Owner", "file_id", certificateFile);
        json(expert, HttpMethod.POST, "/expert/me/certificates", certificate, 200);
        json(expert, HttpMethod.POST, "/expert/me/verification-requests", Map.of("specialty", "세무사"), 200);
        JsonNode status = json(expert, HttpMethod.GET, "/expert/me/verification-status", null, 200).path("data");
        JsonNode profile = json(expert, HttpMethod.GET, "/expert/me/profile", null, 200).path("data");
        long userId = profile.at("/user/id").asLong();
        long version = 1L;
        assertThat(status.at("/verification_request/id").asLong()).isPositive();
        assertThat(status.at("/verification_request/verification_status").asText()).isEqualTo("PENDING");
        assertThat(version).isEqualTo(1L);
        return new Prepared(label, expert, userId, businessFile, certificateFile, version, info.path("id").asLong());
    }

    private void verifyAdminHttp(Prepared prepared, Set<String> comparisons, Set<String> extraction) throws Exception {
        Session admin = adminSession();
        JsonNode detail = json(admin, HttpMethod.GET, "/admin/experts/" + prepared.userId(), null, 200).path("data");
        assertThat(detail.path("reviewVersion").asLong()).isEqualTo(prepared.reviewVersion());
        assertThat(detail.path("reviewDocumentsCurrent").asBoolean()).isTrue();
        for (long file : List.of(prepared.businessFileId(), prepared.certificateFileId())) {
            JsonNode data = json(admin, HttpMethod.GET, verificationPath(prepared, file), null, 200).path("data");
            assertThat(data.path("ocrStatus").asText()).isEqualTo("SUCCEEDED");
            assertThat(data.path("ocrRevision").asLong()).isEqualTo(1L);
            assertThat(data.path("reviewVersion").asLong()).isEqualTo(prepared.reviewVersion());
            Set<String> actual = new HashSet<>();
            data.path("fields").forEach(field -> actual.add(field.path("comparisonStatus").asText()));
            if (file == prepared.businessFileId()) {
                assertThat(actual).containsAll(comparisons);
                Set<String> actualExtraction = new HashSet<>();
                data.path("fields").forEach(field -> actualExtraction.add(field.path("extractionStatus").asText()));
                assertThat(actualExtraction).containsAll(extraction);
            } else assertThat(actual).contains("MATCH", "UNVERIFIABLE");
        }
    }

    private Map<String, Object> browserScenario(Prepared p, String name, Set<String> comparisons, Set<String> extraction) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("label", name);
        result.put("userId", p.userId());
        result.put("businessFileId", p.businessFileId());
        result.put("certificateFileId", p.certificateFileId());
        result.put("reviewVersion", p.reviewVersion());
        result.put("comparisonStatuses", comparisons);
        result.put("extractionStatuses", extraction);
        result.put("overallStatus", name.equals("A_MATCH") ? "NO_DISCREPANCY_FOUND"
                : name.equals("B_NUMBER_MISMATCH") || name.equals("C_NAME_MISMATCH") ? "REVIEW_REQUIRED" : "INSUFFICIENT_EVIDENCE");
        return result;
    }

    private Session signupExpert(String suffix) throws Exception {
        String email = "ocr-chrome-" + UUID.randomUUID() + "@example.test";
        String password = "Synthetic-Expert-49!";
        json(null, HttpMethod.POST, "/auth/signup", Map.of("userType", "EXPERT", "name", "Synthetic Review Owner",
                "email", email, "phone", "01000000000", "password", password,
                "phoneToken", jwt.generatePhoneToken("01000000000"), "businessName", "Synthetic Company"), 201);
        JsonNode login = json(null, HttpMethod.POST, "/auth/login", Map.of("email", email, "password", password), 200).path("data");
        return new Session(login.path("accessToken").asText(), email);
    }

    private Session adminSession() {
        var admin = users.findByEmail(ADMIN_EMAIL).orElseThrow();
        return new Session(jwt.generateToken(admin.getId(), UserTypeEnum.ADMIN), ADMIN_EMAIL);
    }

    private long upload(Session session, String purpose) throws Exception {
        return upload(session, purpose, syntheticPdf());
    }

    private long upload(Session session, String purpose, byte[] pdf) throws Exception {
        var body = new LinkedMultiValueMap<String, Object>();
        var resource = new ByteArrayResource(pdf) { @Override public String getFilename() { return "synthetic-e2e.pdf"; } };
        var partHeaders = new HttpHeaders(); partHeaders.setContentType(MediaType.APPLICATION_PDF);
        body.add("file", new HttpEntity<>(resource, partHeaders)); body.add("purpose", purpose);
        var headers = headers(session); headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        var response = http.exchange(base() + "/files", HttpMethod.POST, new HttpEntity<>(body, headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        return mapper.readTree(response.getBody()).at("/data/file/id").asLong();
    }

    private void runOcr(Session session, long fileId, String text) throws Exception {
        nextOcr.set("SYNTHETIC OCR TEST ONLY\n" + text);
        json(session, HttpMethod.POST, "/files/" + fileId + "/ocr", null, 200);
        JsonNode status = json(session, HttpMethod.GET, "/files/" + fileId + "/ocr", null, 200).path("data");
        assertThat(status.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(status.path("revision").asLong()).isEqualTo(1L);
        assertThat(status.path("text").asText()).isEqualTo("SYNTHETIC OCR TEST ONLY\n" + text);
    }

    private byte[] syntheticPdf() throws IOException {
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.getDocumentInformation().setTitle("SYNTHETIC TEST ONLY");
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private byte[] textPdf(List<String> lines) throws IOException {
        Path fontPath = Path.of(System.getenv().getOrDefault("CAPDI_TEST_KOREAN_FONT", "C:/Windows/Fonts/malgun.ttf"));
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.getDocumentInformation().setTitle("SYNTHETIC TEST ONLY");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            var font = PDType0Font.load(document, fontPath.toFile());
            try (var content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 18);
                content.newLineAtOffset(48, 780);
                for (int i = 0; i < lines.size(); i++) {
                    if (i > 0) content.newLineAtOffset(0, -36);
                    content.showText(lines.get(i));
                }
                content.endText();
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }

    private void exportSyntheticDockerFixture(byte[] pdf) throws IOException {
        String pdfOutput = System.getenv("CAPDI_TEST_SYNTHETIC_PDF_OUT");
        String pngOutput = System.getenv("CAPDI_TEST_SYNTHETIC_PNG_OUT");
        if (pdfOutput == null || pdfOutput.isBlank() || pngOutput == null || pngOutput.isBlank()) return;
        Path pdfPath = Path.of(pdfOutput);
        Path pngPath = Path.of(pngOutput);
        Files.createDirectories(pdfPath.getParent());
        Files.createDirectories(pngPath.getParent());
        Files.write(pdfPath, pdf);
        try (var document = Loader.loadPDF(pdf)) {
            BufferedImage image = new PDFRenderer(document).renderImageWithDPI(0, 200, ImageType.RGB);
            try { ImageIO.write(image, "png", pngPath.toFile()); }
            finally { image.flush(); }
        }
    }

    private JsonNode json(Session session, HttpMethod method, String path, Object body, int expected) throws Exception {
        var response = http.exchange(base() + path, method, new HttpEntity<>(body, headers(session)), String.class);
        assertThat(response.getStatusCode().value()).as("synthetic fixture API status for " + method + " " + path
                + " response=" + response.getBody()).isEqualTo(expected);
        return mapper.readTree(response.getBody());
    }

    private JsonNode field(JsonNode response, String name) {
        for (JsonNode item : response.path("fields")) if (name.equals(item.path("field").asText())) return item;
        throw new AssertionError("Expected field not present: " + name);
    }

    private HttpHeaders headers(Session session) {
        HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (session != null) headers.setBearerAuth(session.token());
        return headers;
    }

    private String base() { return "http://127.0.0.1:" + serverPort + "/api"; }
    private String verificationPath(Prepared p, long file) {
        return "/admin/experts/" + p.userId() + "/files/" + file + "/document-verification?expectedVersion=" + p.reviewVersion();
    }
    private String certificateText(String label) {
        return "자격증명: 세무사\n발급기관: Synthetic Credential Board\n자격번호: SYNTH-CERT-" + label
                + "\n발급일: 2024.02.29\n만료일: 2030.02.28";
    }

    private void awaitVite(Process process) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline && process.isAlive()) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL("http://127.0.0.1:5174/admin/login").openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(1000);
                connection.setReadTimeout(1500);
                if (connection.getResponseCode() == 200) return;
            } catch (Exception ignored) { Thread.sleep(300); }
            finally { if (connection != null) connection.disconnect(); }
        }
        throw new AssertionError("Local test Vite did not become ready");
    }

    private void deleteTemporaryFile(Path path) {
        try { Files.deleteIfExists(path); } catch (IOException ignored) { /* Test process may still hold a redirected log handle. */ }
    }

    private String browserScript() {
        return """
                import { createRequire } from 'node:module';
                const require = createRequire(process.env.CAPDI_E2E_PLAYWRIGHT_PACKAGE);
                const { chromium } = require('playwright');
                const scenarios = JSON.parse(process.env.CAPDI_E2E_SCENARIOS);
                const front = 'http://127.0.0.1:5174';
                const browser = await chromium.launch({ executablePath: 'C:/Program Files/Google/Chrome/Application/chrome.exe', headless: true });
                let externalRequests = 0, consoleErrors = 0, sensitiveConsoleExposures = 0, automaticDecisionMutations = 0;
                const results = [];
                try {
                  const context = await browser.newContext();
                  await context.route('**/*', route => { const u = new URL(route.request().url()); if (u.origin !== front) { externalRequests++; return route.abort(); } return route.continue(); });
                  const page = await context.newPage();
                  const sensitiveMarkers = JSON.parse(process.env.CAPDI_E2E_SENSITIVE_MARKERS);
                  sensitiveMarkers.push(process.env.CAPDI_E2E_STALE_EXPERT_TOKEN, process.env.CAPDI_E2E_ADMIN_TOKEN);
                  page.on('console', m => { const message = m.text(); if (m.type() === 'error') consoleErrors++; if (sensitiveMarkers.some(value => value && message.includes(value))) sensitiveConsoleExposures++; });
                  page.on('pageerror', () => consoleErrors++);
                  page.on('request', r => { const u = new URL(r.url()); if (u.pathname.includes('/verification-status') && r.method() === 'PATCH') automaticDecisionMutations++; });
                  await page.goto(front, { waitUntil: 'domcontentloaded' });
                  await page.evaluate(token => localStorage.setItem('serviceplatform.accessToken', token), process.env.CAPDI_E2E_ADMIN_TOKEN);
                  await page.goto(front + '/admin/projects', { waitUntil: 'domcontentloaded' });
                  sensitiveMarkers.push(process.env.CAPDI_E2E_ADMIN_TOKEN);
                  const statuses = [];
                  for (const item of scenarios) {
                    await page.goto(front + '/admin/experts/detail/' + item.userId, { waitUntil: 'domcontentloaded' });
                    const sections = page.locator('section[aria-label="OCR 문서 정보 대조"]');
                    await sections.first().waitFor({ timeout: 15000 });
                    const desired = item.targetFileId ?? item.businessFileId;
                    let matched = false;
                    for (let i = 0; i < await sections.count() && !matched; i++) {
                      const section = sections.nth(i);
                      const button = section.getByRole('button', { name: /문서 정보 분석|최신 OCR로 다시 분석/ });
                      const [response] = await Promise.all([page.waitForResponse(r => r.url().includes('/document-verification?') && r.request().method() === 'GET', { timeout: 20000 }), button.click()]);
                      const envelope = await response.json();
                      if (!response.ok() || envelope?.data?.fileId !== desired) continue;
                      const data = envelope.data;
                      const text = await section.innerText();
                      if (data.ocrStatus !== 'SUCCEEDED' || data.ocrRevision !== 1 || data.reviewVersion !== item.reviewVersion) throw new Error('OCR revision/reviewVersion mismatch');
                      if (data.overallStatus !== item.overallStatus) throw new Error('Overall status mismatch');
                      for (const s of item.comparisonStatuses) if (!data.fields.some(f => f.comparisonStatus === s)) throw new Error('Expected comparison status missing');
                      for (const s of item.extractionStatuses) if (!data.fields.some(f => f.extractionStatus === s)) throw new Error('Expected extraction status missing');
                      for (const label of item.comparisonStatuses) {
                        const ui = { MATCH: '일치', MISMATCH: '불일치 후보', MISSING: '추출값 없음', UNVERIFIABLE: '비교 불가' }[label];
                        if (ui && !text.includes(ui)) throw new Error('Comparison label missing from UI');
                      }
                      for (const label of item.extractionStatuses) {
                        const ui = { AMBIGUOUS: '여러 후보 또는 불명확', NOT_FOUND: '찾지 못함' }[label];
                        if (ui && !text.includes(ui)) throw new Error('Extraction label missing from UI');
                      }
                      if (!text.includes('OCR SUCCEEDED · revision 1') || !text.includes('신청본 version ' + item.reviewVersion) || !text.includes('자동 승인·진위 판정은 하지 않습니다')) throw new Error('Human review/revision UI missing');
                      statuses.push(item.label + ':' + data.overallStatus + ':' + [...new Set(data.fields.map(f => f.comparisonStatus))].sort().join(','));
                      matched = true;
                    }
                    if (!matched) throw new Error('Target document was not rendered in the expected review case');
                    results.push(item.label);
                  }

                  // Verify the authenticated original PDF endpoint and browser-local preview URL.
                  await page.goto(front + '/admin/experts/detail/' + scenarios[0].userId, { waitUntil: 'domcontentloaded' });
                  const download = page.waitForResponse(r => r.url().includes('/files/') && r.url().includes('/download?expectedVersion=') && r.request().method() === 'GET', { timeout: 20000 });
                  await page.getByRole('button', { name: '원본 열람' }).first().click();
                  const fileResponse = await download;
                  if (!fileResponse.ok() || !(fileResponse.headers()['content-type'] || '').includes('application/pdf')) throw new Error('PDF source response invalid');
                  const previewLink = page.getByRole('link', { name: 'PDF 미리보기' }).first();
                  const blobUrl = await previewLink.getAttribute('href');
                  if (!blobUrl?.startsWith('blob:')) throw new Error('PDF preview did not use a browser-local Blob URL');

                  // Change only the isolated Testcontainers DB through real API paths to exercise stale-page 409.
                  const stale = scenarios[0];
                  const adminToken = await page.evaluate(() => localStorage.getItem('serviceplatform.accessToken'));
                  await page.goto(front + '/admin/experts/detail/' + stale.userId, { waitUntil: 'domcontentloaded' });
                  const staleSection = page.locator('section[aria-label="OCR 문서 정보 대조"]').first();
                  await staleSection.waitFor({ timeout: 15000 });
                  const staleResult = await page.evaluate(async ({ userId, adminToken, expertToken }) => {
                    const reject = await fetch('/api/admin/experts/' + userId + '/verification-status', { method: 'PATCH', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + adminToken }, body: JSON.stringify({ verificationStatus: 'REJECTED', rejectReason: 'Synthetic isolated E2E resubmission', expectedVersion: 1 }) });
                    if (!reject.ok) return { stage: 'reject', status: reject.status };
                    const apply = await fetch('/api/expert/me/verification-requests', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + expertToken }, body: JSON.stringify({ specialty: '세무사' }) });
                    return { stage: 'apply', status: apply.status };
                  }, { userId: Number(process.env.CAPDI_E2E_STALE_USER_ID), adminToken, expertToken: process.env.CAPDI_E2E_STALE_EXPERT_TOKEN });
                  if (staleResult.stage !== 'apply' || staleResult.status !== 200) throw new Error('Could not prepare isolated stale review version');
                  const decisionMutationBaseline = automaticDecisionMutations;
                  // Simulate an already-open review screen: capture its version-1 detail, then request against that version.
                  // The page reloads current detail after the server's 409 and automatically requests version 2.
                  const staleResponse = page.waitForResponse(r => r.url().includes('/document-verification?') && r.request().method() === 'GET' && r.status() === 409, { timeout: 20000 });
                  await staleSection.getByRole('button', { name: /문서 정보 분석|최신 OCR로 다시 분석/ }).click();
                  await staleResponse;
                  await page.getByText('제출본이 변경되었습니다. 새로 조회한 서류를 확인해 주세요.', { exact: true }).waitFor({ timeout: 20000 });
                  const refreshedSection = page.locator('section[aria-label="OCR 문서 정보 대조"]').first();
                  const [refreshedResponse] = await Promise.all([page.waitForResponse(r => r.url().includes('/document-verification?') && r.request().method() === 'GET' && r.status() === 200, { timeout: 20000 }), refreshedSection.getByRole('button', { name: '문서 정보 분석' }).click()]);
                  const refreshedData = (await refreshedResponse.json()).data;
                  if (refreshedData.reviewVersion !== 2 || refreshedData.ocrStatus !== 'SUCCEEDED') throw new Error('Reloaded review API response is not current');
                  await page.getByText('신청본 version 2', { exact: false }).first().waitFor({ timeout: 20000 });
                  const afterConflict = await refreshedSection.innerText();
                  if (!afterConflict.includes('OCR SUCCEEDED · revision 1') || !afterConflict.includes('신청본 version 2')) throw new Error('409 refresh did not display current review version');
                  if (automaticDecisionMutations !== decisionMutationBaseline) throw new Error('Analysis unexpectedly called approval/rejection');
                  console.log('CAPDI_CHROME_RESULT=' + JSON.stringify({ login: 'PASS', renderedCases: results.length, statuses, pdfPreview: 'PASS', staleConflict: '409_RELOADED_TO_VERSION_2', automaticDecisionMutations: automaticDecisionMutations - decisionMutationBaseline, externalRequests, consoleErrors, sensitiveConsoleExposures }));
                  await context.close();
                } finally { await browser.close(); }
                """;
    }

    private record Session(String token, String email) { @Override public String toString() { return "SyntheticSession[redacted]"; } }
    private record Prepared(String label, Session expert, long userId, long businessFileId, long certificateFileId,
                            long reviewVersion, long businessInfoId) { }
    private record Case(String label, String businessText, Set<String> expectedComparison, Set<String> expectedExtraction) { }
}
