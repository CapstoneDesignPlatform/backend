package com.capdi.backend.domain.admin;

import com.capdi.backend.domain.expert.entity.*;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.global.jwt.JwtUtil;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ContentDisposition;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
@Transactional
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-documents;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class AdminDocumentDownloadTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired JwtUtil jwt;
    @TempDir Path directory;

    @Test
    void adminDownloadsOnlyDocumentsSubmittedForRequestedExpert() throws Exception {
        User expert = User.builder().name("expert").phone("01012345678")
                .email("expert@example.test").userType(UserTypeEnum.EXPERT).build();
        em.persist(expert);
        ExpertProfile profile = ExpertProfile.createDefault(expert, "업체");
        em.persist(profile);
        ExpertFile certificate = file(profile, FileTypeEnum.CERTIFICATE);
        ExpertFile business = file(profile, FileTypeEnum.BUSINESS_REGISTRATION);
        ExpertFile unsubmitted = file(profile, FileTypeEnum.CERTIFICATE);
        em.persist(ExpertCertificate.create(profile, certificate, "세무사", "123", LocalDate.now(),
                LocalDate.now().plusYears(1), "expert"));
        em.persist(BusinessRegistrationInfo.builder().expertProfile(profile).file(business)
                .businessNumber("123-45-67890").representativeName("expert").companyName("업체").build());
        em.flush();

        String path = "/admin/experts/{userId}/files/{fileId}/download";
        String admin = "Bearer " + jwt.generateToken(900L, UserTypeEnum.ADMIN);
        for (var file : new ExpertFile[]{certificate, business}) {
            var response = mvc.perform(get(path, expert.getId(), file.getId()).header("Authorization", admin))
                    .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                    .andExpect(content().bytes(Files.readAllBytes(Path.of(file.getFilePath()))))
                    .andReturn().getResponse();
            assertThat(ContentDisposition.parse(response.getHeader("Content-Disposition")).getFilename())
                    .isEqualTo(file.getOriginalName());
        }
        mvc.perform(get(path, expert.getId(), unsubmitted.getId()).header("Authorization", admin))
                .andExpect(status().isNotFound());
        mvc.perform(get(path, expert.getId() + 1, certificate.getId()).header("Authorization", admin))
                .andExpect(status().isNotFound());
        mvc.perform(get(path, expert.getId(), certificate.getId())).andExpect(status().isUnauthorized());
        for (var role : new UserTypeEnum[]{UserTypeEnum.EXPERT, UserTypeEnum.CLIENT}) {
            mvc.perform(get(path, expert.getId(), certificate.getId())
                            .header("Authorization", "Bearer " + jwt.generateToken(expert.getId(), role)))
                    .andExpect(status().isForbidden());
        }
    }

    private ExpertFile file(ExpertProfile profile, FileTypeEnum type) throws Exception {
        Path path = Files.createTempFile(directory, "doc", ".pdf");
        Files.writeString(path, "%PDF-test-" + type);
        ExpertFile file = ExpertFile.builder().expertProfile(profile).fileType(type).mimeType(MimeTypeEnum.PDF)
                .originalName("제출 서류.pdf").storedName(path.getFileName().toString())
                .filePath(path.toString()).fileSize(Files.size(path)).build();
        em.persist(file);
        return file;
    }
}
