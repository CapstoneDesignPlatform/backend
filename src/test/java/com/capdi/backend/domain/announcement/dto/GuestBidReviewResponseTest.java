package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.*;
import com.capdi.backend.domain.bid.entity.*;
import com.capdi.backend.domain.user.entity.User;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuestBidReviewResponseTest {
    private Announcement announcement(AnnouncementProgressStepEnum step, AnnouncementStatusEnum status) {
        var announcement = mock(Announcement.class, RETURNS_DEEP_STUBS);
        when(announcement.getProgressStep()).thenReturn(step);
        when(announcement.getStatus()).thenReturn(status);
        when(announcement.getCreatedAt()).thenReturn(LocalDateTime.of(2026, 12, 6, 0, 0));
        return announcement;
    }

    @Test
    void authenticatedReviewIncludesAllBidsButKeepsExpertContactsHidden() {
        var announcement = announcement(AnnouncementProgressStepEnum.STEP_2_BID_CLOSED, AnnouncementStatusEnum.ACTIVE);
        var expert = mock(User.class);
        when(expert.getId()).thenReturn(9L);
        when(expert.getName()).thenReturn("Expert");
        when(expert.getPhone()).thenReturn("01012345678");
        when(expert.getEmail()).thenReturn("expert@example.com");
        var pending = Bid.create(announcement, expert, new BigDecimal("2500000"));
        var rejected = mock(Bid.class);
        when(rejected.getStatus()).thenReturn(BidStatusEnum.REJECTED);
        when(rejected.getExpertUser()).thenReturn(expert);
        var bids = List.of(pending, rejected);
        var response = AnnouncementDetailResponse.from(announcement, bids, Map.of(), true);
        assertThat(response.getBids()).hasSize(2);
        assertThat(response.getBids().get(0).getExpertName()).isEqualTo("Expert");
        assertThat(response.getBids().get(0).getBidAmount()).isEqualByComparingTo("2500000");
        assertThat(response.getBids()).allSatisfy(bid -> {
            assertThat(bid.getPhone()).isNull();
            assertThat(bid.getEmail()).isNull();
        });
        assertThat(AnnouncementDetailResponse.from(announcement, bids, Map.of()).getBids()).isEmpty();
        for (var step : List.of(AnnouncementProgressStepEnum.STEP_1_REGISTERED,
                AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED)) {
            when(announcement.getProgressStep()).thenReturn(step);
            assertThat(AnnouncementDetailResponse.from(announcement, bids, Map.of(), true).getBids()).isEmpty();
        }
        when(announcement.getProgressStep()).thenReturn(AnnouncementProgressStepEnum.STEP_2_BID_CLOSED);
        when(announcement.getStatus()).thenReturn(AnnouncementStatusEnum.CANCELLED);
        assertThat(AnnouncementDetailResponse.from(announcement, bids, Map.of(), true).getBids()).isEmpty();
    }
}
