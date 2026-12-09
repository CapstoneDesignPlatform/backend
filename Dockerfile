FROM eclipse-temurin:21-jre

RUN apt-get update \
    && apt-get install -y --no-install-recommends tesseract-ocr tesseract-ocr-kor tesseract-ocr-eng fonts-noto-cjk \
    && tesseract --list-langs 2>&1 | grep -qx 'kor' \
    && tesseract --list-langs 2>&1 | grep -qx 'eng' \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app

ENV CAPDI_TESSERACT_EXECUTABLE=/usr/bin/tesseract \
    TESSDATA_PREFIX=/usr/share/tesseract-ocr/5/tessdata \
    OCR_PROVIDER=LOCAL \
    CAPDI_VISION_OCR_ENABLED=false \
    CAPDI_OCR_AI_ENABLED=false \
    CAPDI_OCR_AI_GEMINI_DEVELOPER_ENABLED=false \
    CAPDI_GEMINI_FREE_TIER_CONFIRMED=false \
    CAPDI_OCR_AI_EXTERNAL_DOCUMENTS_ALLOWED=false \
    JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=60.0
COPY build/libs/backend-0.0.1-SNAPSHOT.jar app.jar

ENTRYPOINT ["java", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "app.jar"]
