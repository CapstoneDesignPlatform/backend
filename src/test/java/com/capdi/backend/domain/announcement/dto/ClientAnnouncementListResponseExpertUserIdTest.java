package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.user.entity.User;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientAnnouncementListResponseExpertUserIdTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void currentBidsExposeUserIdRatherThanBidOrProfileId() {
        var dto = ClientAnnouncementListResponse.BidExpertDto.from(bid(BidStatusEnum.PENDING), profile());
        var response = ClientAnnouncementListResponse.builder()
                .currentAnnouncement(ClientAnnouncementListResponse.CurrentAnnouncementDto.builder()
                        .bids(List.of(dto)).build())
                .build();
        var json = mapper.valueToTree(response).path("current_announcement").path("bids").get(0);
        assertThat(json.path("bid_id").asLong()).isEqualTo(12L);
        assertThat(json.path("expert_user_id").asLong()).isEqualTo(91L);
        assertThat(json.path("status").asText()).isEqualTo("PENDING");
        assertThat(json.has("expertUserId")).isFalse();
        assertThat(json.has("phone")).isFalse();
        assertThat(json.has("email")).isFalse();
    }

    @Test
    void currentBidUserIdSurvivesMissingProfile() {
        var dto = ClientAnnouncementListResponse.BidExpertDto.from(bid(BidStatusEnum.PENDING), null);
        var json = mapper.valueToTree(dto);
        assertThat(json.path("expert_user_id").asLong()).isEqualTo(91L);
        assertThat(json.path("business_name").isNull()).isTrue();
    }

    @Test
    void pastSelectedBidExposesSameUserIdAndPreservesExistingContacts() {
        var dto = ClientAnnouncementListResponse.SelectedBidDto.from(bid(BidStatusEnum.SELECTED), profile());
        var response = ClientAnnouncementListResponse.builder()
                .pastAnnouncements(List.of(ClientAnnouncementListResponse.PastAnnouncementDto.builder()
                        .selectedBid(dto).build()))
                .build();
        var json = mapper.valueToTree(response).path("past_announcements").get(0).path("selected_bid");
        assertThat(json.path("expert_user_id").asLong()).isEqualTo(91L);
        assertThat(json.path("result").asText()).isEqualTo("SELECTED");
        assertThat(json.path("phone").asText()).isEqualTo("01012345678");
        assertThat(json.path("email").asText()).isEqualTo("synthetic@example.test");
        assertThat(json.has("expertUserId")).isFalse();
    }

    @Test
    void pastSelectedBidUserIdSurvivesMissingProfile() {
        var dto = ClientAnnouncementListResponse.SelectedBidDto.from(bid(BidStatusEnum.SELECTED), null);
        var json = mapper.valueToTree(dto);
        assertThat(json.path("expert_user_id").asLong()).isEqualTo(91L);
        assertThat(json.path("business_name").isNull()).isTrue();
    }

    private Bid bid(BidStatusEnum status) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(91L);
        when(user.getName()).thenReturn("Synthetic Expert");
        when(user.getPhone()).thenReturn("01012345678");
        when(user.getEmail()).thenReturn("synthetic@example.test");
        Bid bid = mock(Bid.class);
        when(bid.getId()).thenReturn(12L);
        when(bid.getExpertUser()).thenReturn(user);
        when(bid.getStatus()).thenReturn(status);
        return bid;
    }

    private ExpertProfile profile() {
        ExpertProfile profile = mock(ExpertProfile.class);
        when(profile.getId()).thenReturn(44L);
        when(profile.getBusinessName()).thenReturn("Synthetic Firm");
        return profile;
    }
}
