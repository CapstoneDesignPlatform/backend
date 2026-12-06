package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.jwt.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-mfa-api;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=com.capdi.backend.BackendApplicationTests$TestH2Dialect"
})
@AutoConfigureMockMvc
@Transactional
class AdminMfaApiTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ObjectMapper objectMapper;
    @Autowired JwtUtil jwtUtil;

    @Test
    void adminMustEnrollTotpThenVerifyOtpBeforeReceivingAccessToken() throws Exception {
        User admin = users.save(User.builder()
                .userType(UserTypeEnum.ADMIN)
                .name("otp-admin")
                .email("otp-admin@example.test")
                .phone("01012345678")
                .password(passwordEncoder.encode("test-password"))
                .build());

        String setupBody = mvc.perform(post("/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", admin.getEmail(), "password", "test-password"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SETUP_REQUIRED"))
                .andExpect(jsonPath("$.data.accessToken").doesNotExist())
                .andExpect(jsonPath("$.data.challengeToken").isNotEmpty())
                .andExpect(jsonPath("$.data.otpAuthUri").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        JsonNode setup = objectMapper.readTree(setupBody).path("data");
        String challengeToken = setup.path("challengeToken").asText();
        String otpAuthUri = setup.path("otpAuthUri").asText();
        String secret = queryParameter(URI.create(otpAuthUri), "secret");
        String currentCode = AdminTotp.codeForTimeStep(secret, Instant.now().getEpochSecond() / 30);

        String authenticatedBody = mvc.perform(post("/admin/login/otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "challengeToken", challengeToken, "code", currentCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.challengeToken").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        String accessToken = objectMapper.readTree(authenticatedBody).path("data").path("accessToken").asText();
        org.assertj.core.api.Assertions.assertThat(jwtUtil.validateToken(accessToken)).isTrue();
        org.assertj.core.api.Assertions.assertThat(jwtUtil.getRole(accessToken)).isEqualTo("ADMIN");

        mvc.perform(post("/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", admin.getEmail(), "password", "test-password"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.data.otpAuthUri").doesNotExist())
                .andExpect(jsonPath("$.data.accessToken").doesNotExist());
    }

    private String queryParameter(URI uri, String key) {
        for (String parameter : uri.getRawQuery().split("&")) {
            String[] parts = parameter.split("=", 2);
            if (parts.length == 2 && parts[0].equals(key)) {
                return URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            }
        }
        throw new IllegalArgumentException("Missing query parameter: " + key);
    }
}
