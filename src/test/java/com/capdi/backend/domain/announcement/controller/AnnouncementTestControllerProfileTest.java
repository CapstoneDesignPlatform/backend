package com.capdi.backend.domain.announcement.controller;

import com.capdi.backend.domain.announcement.service.AnnouncementService;
import com.capdi.backend.global.jwt.JwtUtil;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AnnouncementTestControllerProfileTest {
    @ParameterizedTest
    @ValueSource(strings = {"local", "test", "prod"})
    void stageControllerIsRegisteredForSupportedProfile(String profile) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles(profile);
            context.registerBean(AnnouncementService.class, () -> mock(AnnouncementService.class));
            context.registerBean(JwtUtil.class, () -> mock(JwtUtil.class));
            context.register(AnnouncementTestController.class);
            context.refresh();
            assertThat(context.getBeansOfType(AnnouncementTestController.class)).hasSize(1);
        }
    }
}
