package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.dto.BusinessRegistrationExtraction;
import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.domain.expert.util.BusinessRegistrationExtractor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs only when a real local Tesseract executable and tessdata directory are explicitly provided. */
class LocalOcrProviderRealEngineTest {
    @TempDir Path temp;

    @Test
    void recognizesSyntheticKoreanBusinessRegistrationAndCertificateWithInstalledEngine() throws Exception {
        String executable = System.getenv("CAPDI_TESSERACT_EXECUTABLE");
        String tessdata = System.getenv("TESSDATA_PREFIX");
        Path font = Path.of(System.getenv().getOrDefault("CAPDI_TEST_KOREAN_FONT", "C:/Windows/Fonts/malgun.ttf"));
        Assumptions.assumeTrue(executable != null && !executable.isBlank(), "real Tesseract executable not configured");
        Assumptions.assumeTrue(tessdata != null && Files.isDirectory(Path.of(tessdata)), "real tessdata directory not configured");
        Assumptions.assumeTrue(Files.isRegularFile(font), "Korean test font not available");

        var provider = new LocalOcrProvider(executable, tessdata);
        try {
            Path businessPdf = pdf("synthetic-business.pdf", List.of(
                    "\uC0AC\uC5C5\uC790\uB4F1\uB85D\uC99D",
                    "\uC0AC\uC5C5\uC790\uB4F1\uB85D\uBC88\uD638: 123-45-67891",
                    "\uB300\uD45C\uC790: OcrOwner",
                    "\uC0C1\uD638: CAPDI \uD569\uC131\uD14C\uC2A4\uD2B8\uC0C1\uC0AC",
                    "\uAC1C\uC5C5\uC5F0\uC6D4\uC77C: 2024-02-29"), font);
            String businessText = provider.requestOcr(businessPdf.toString(), MimeTypeEnum.PDF);
            BusinessRegistrationExtraction fields = new BusinessRegistrationExtractor().extract(businessText);
            assertThat(fields.getBusinessNumber().getValue()).isEqualTo("1234567891");
            assertThat(fields.getRepresentativeName().getValue()).isEqualTo("OcrOwner");
            assertThat(fields.getCompanyName().getValue()).contains("\uD569\uC131\uD14C\uC2A4\uD2B8\uC0C1\uC0AC");
            assertThat(fields.getOpeningDate().getValue()).isEqualTo(java.time.LocalDate.of(2024, 2, 29));

            Path certificatePdf = pdf("synthetic-certificate.pdf", List.of(
                    "\uC790\uACA9\uC99D",
                    "\uC790\uACA9\uC99D\uBA85: CAPDI \uC815\uBCF4\uCC98\uB9AC\uAE30\uC0AC",
                    "\uBC1C\uAE09\uAE30\uAD00: \uD55C\uAD6D\uC0B0\uC5C5\uC778\uB825\uACF5\uB2E8",
                    "\uBC1C\uAE09\uC77C: 2020-01-15",
                    "\uB9CC\uB8CC\uC77C: 2030-01-14",
                    "\uC790\uACA9\uBC88\uD638: SYN-2020-001"), font);
            String certificateText = provider.requestOcr(certificatePdf.toString(), MimeTypeEnum.PDF);
            String compact = Normalizer.normalize(certificateText, Normalizer.Form.NFKC).replaceAll("\\s+", "");
            assertThat(compact).contains("\uC815\uBCF4\uCC98\uB9AC\uAE30\uC0AC", "2020-01-15", "2030-01-14", "SYN-2020-001");
            assertThat(compact).contains("\uD55C\uAD6D\uC0B0\uC5C5\uC778\uB825\uACF5\uB2E8");
        } finally {
            provider.stopWorker();
        }
    }

    private Path pdf(String name, List<String> lines, Path fontPath) throws Exception {
        Path output = temp.resolve(name);
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            var font = PDType0Font.load(document, fontPath.toFile());
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 17);
                content.newLineAtOffset(48, 780);
                for (int i = 0; i < lines.size(); i++) {
                    if (i > 0) content.newLineAtOffset(0, -32);
                    content.showText(lines.get(i));
                }
                content.endText();
            }
            document.save(output.toFile());
        }
        return output;
    }
}
