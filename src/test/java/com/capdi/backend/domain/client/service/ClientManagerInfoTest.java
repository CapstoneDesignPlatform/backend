package com.capdi.backend.domain.client.service;

import com.capdi.backend.domain.client.dto.*;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClientManagerInfoTest {
    private final ClientRepository clients = mock(ClientRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AnnouncementRepository announcements = mock(AnnouncementRepository.class);
    private final BidRepository bids = mock(BidRepository.class);
    private final ClientService service = new ClientService(clients, users, announcements, bids);
    private ClientInfoRequest request(String extra) throws Exception {
        return new ObjectMapper().readValue("{\"representativeName\":\"대표\",\"contact\":\"010-0000-0000\",\"email\":\"test@example.test\"" + extra + "}", ClientInfoRequest.class);
    }
    @Test void memberCanStoreManagerWithoutBusinessNumber() throws Exception {
        when(users.findById(1L)).thenReturn(Optional.of(mock(User.class)));
        when(clients.save(any())).thenAnswer(call -> call.getArgument(0));
        var result = service.saveClientInfo(1L, request(",\"managerName\":\"담당자\""));
        assertThat(result.getManagerName()).isEqualTo("담당자");
        assertThat(result.getBusinessNumber()).isNull();
    }
    @Test void legacyUpdatesRetainManagerAndCompletionPreservesOtherSubmittedFields() throws Exception {
        var info = ClientInfo.builder().managerName("기존 담당자").build();
        when(clients.findByUser_Id(1L)).thenReturn(Optional.of(info));
        when(announcements.findAllByClientInfoAndStatusWithLock(info, AnnouncementStatusEnum.ACTIVE)).thenReturn(List.of());
        var result = service.updateClientInfo(1L, request(",\"companyName\":\"회사\",\"businessNumber\":\"123-45-67890\",\"address\":\"원래 주소\",\"website\":\"https://example.test\",\"description\":\"기존 소개\""));
        assertThat(result.getManagerName()).isEqualTo("기존 담당자");
        assertThat(result.getAddress()).isEqualTo("원래 주소");
        assertThat(result.getWebsite()).isEqualTo("https://example.test");
        assertThat(result.getDescription()).isEqualTo("기존 소개");
        assertThat(info.isComplete()).isTrue();
    }
}
