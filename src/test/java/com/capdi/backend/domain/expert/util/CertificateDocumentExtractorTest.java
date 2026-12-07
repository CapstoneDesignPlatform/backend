package com.capdi.backend.domain.expert.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CertificateDocumentExtractorTest {
    private final CertificateDocumentExtractor extractor = new CertificateDocumentExtractor();

    @Test
    void extractsLabeledFieldsFromSharedAndSeparateLinesWithEvidenceLocations() {
        var result = extractor.extract("자격증명: CAPDI Sample 발급기관: Synthetic Board\n자격번호: C-001\n발급일: 2024년 2월 29일\n만료일: 2030.02.28");
        assertThat(result.get(CertificateDocumentExtractor.Field.CERTIFICATE_NAME).value()).isEqualTo("CAPDI Sample");
        assertThat(result.get(CertificateDocumentExtractor.Field.ISSUING_AUTHORITY).value()).isEqualTo("Synthetic Board");
        assertThat(result.get(CertificateDocumentExtractor.Field.CERTIFICATE_NUMBER).value()).isEqualTo("C-001");
        assertThat(result.get(CertificateDocumentExtractor.Field.ISSUE_DATE).value()).isEqualTo("2024-02-29");
        assertThat(result.get(CertificateDocumentExtractor.Field.EXPIRY_DATE).value()).isEqualTo("2030-02-28");
        assertThat(result.get(CertificateDocumentExtractor.Field.CERTIFICATE_NUMBER).candidates().get(0).lineNumber()).isEqualTo(2);
    }

    @Test
    void missingAmbiguousAndUnverifiedNextLineValuesAreNeverInvented() {
        var missing = extractor.extract("문서 내용만 있음");
        assertThat(missing.get(CertificateDocumentExtractor.Field.EXPIRY_DATE).state())
                .isEqualTo(CertificateDocumentExtractor.State.NOT_FOUND);
        var multi = extractor.extract("자격번호: A-1; B-2").get(CertificateDocumentExtractor.Field.CERTIFICATE_NUMBER);
        assertThat(multi.state()).isEqualTo(CertificateDocumentExtractor.State.AMBIGUOUS);
        assertThat(multi.value()).isNull();
        var nextLine = extractor.extract("자격증명:\nCAPDI Sample").get(CertificateDocumentExtractor.Field.CERTIFICATE_NAME);
        assertThat(nextLine.state()).isEqualTo(CertificateDocumentExtractor.State.AMBIGUOUS);
        assertThat(nextLine.candidates().get(0).reason()).isEqualTo("UNVERIFIED_NEXT_LINE_ASSOCIATION");
    }

    @Test
    void invalidDatesDoNotBecomeCandidates() {
        var result = extractor.extract("발급일: 2023-02-29").get(CertificateDocumentExtractor.Field.ISSUE_DATE);
        assertThat(result.state()).isEqualTo(CertificateDocumentExtractor.State.AMBIGUOUS);
        assertThat(result.value()).isNull();
        assertThat(result.candidates().get(0).reason()).isEqualTo("INVALID_DATE");
    }
}
