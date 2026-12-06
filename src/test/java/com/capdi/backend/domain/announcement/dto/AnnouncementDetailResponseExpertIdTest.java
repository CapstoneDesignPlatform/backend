package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.user.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnnouncementDetailResponseExpertIdTest {
    @Test
    void bidItemSerializesExpertProfileIdAsExpertId() throws Exception {
        User expertUser = mock(User.class);
        when(expertUser.getId()).thenReturn(91L);
        when(expertUser.getName()).thenReturn("Synthetic Expert");

        Bid bid = mock(Bid.class);
        when(bid.getId()).thenReturn(12L);
        when(bid.getExpertUser()).thenReturn(expertUser);
        when(bid.getBidAmount()).thenReturn(new BigDecimal("100000"));
        when(bid.getFinalAmount()).thenReturn(new BigDecimal("90000"));
        when(bid.getStatus()).thenReturn(BidStatusEnum.SELECTED);

        ExpertProfile profile = mock(ExpertProfile.class);
        when(profile.getId()).thenReturn(44L);
        when(profile.getBusinessName()).thenReturn("Synthetic Firm");

        var dto = AnnouncementDetailResponse.BidDto.from(bid, profile, false);
        var json = new ObjectMapper().valueToTree(dto);

        assertThat(json.path("bid_id").asLong()).isEqualTo(12L);
        assertThat(json.path("expert_id").asLong()).isEqualTo(44L);
        assertThat(json.has("expert_user_id")).isFalse();
    }
}
