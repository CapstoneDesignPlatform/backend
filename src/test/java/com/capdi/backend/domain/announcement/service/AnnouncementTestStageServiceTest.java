package com.capdi.backend.domain.announcement.service;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import com.capdi.backend.global.jwt.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.*;

class AnnouncementTestStageServiceTest {
    private final AnnouncementRepository announcements = mock(AnnouncementRepository.class);
    private final BidRepository bids = mock(BidRepository.class);
    private final AnnouncementSaverService saver = mock(AnnouncementSaverService.class);
    private final Announcement announcement = mock(Announcement.class);
    private AnnouncementService service;

    @BeforeEach
    void setUp() {
        service = new AnnouncementService(announcements, mock(ClientRepository.class), mock(UserRepository.class),
                bids, mock(ExpertProfileRepository.class), saver,
                new JwtUtil("isolated-announcement-test-secret-32-bytes", 60000));
        when(announcements.findByAnnouncementCodeWithLock("ANN-TEST")).thenReturn(Optional.of(announcement));
        when(announcement.getStatus()).thenReturn(AnnouncementStatusEnum.CLOSED);
        when(announcement.getProgressStep()).thenReturn(AnnouncementProgressStepEnum.STEP_3_EXPERT_SELECTION);
        Bid selectedBid = mock(Bid.class);
        when(selectedBid.getStatus()).thenReturn(BidStatusEnum.SELECTED);
        when(bids.findAllByAnnouncementWithLock(announcement)).thenReturn(List.of(selectedBid));
    }

    @Test
    void memberOwnerCanAdvanceSelectedAnnouncementWithoutPaymentMutation() {
        when(announcement.isOwnedBy(10L)).thenReturn(true);

        service.startDiagnosisForTest(10L, "ANN-TEST");

        verify(announcement).updateProgressStep(AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED);
        verify(announcement, never()).updateStatus(any());
    }

    @Test
    void memberOtherThanOwnerIsForbidden() {
        when(announcement.isOwnedBy(11L)).thenReturn(false);

        CustomException failure = catchThrowableOfType(
                () -> service.startDiagnosisForTest(11L, "ANN-TEST"), CustomException.class);

        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        verifyNoInteractions(bids);
        verify(announcement, never()).updateProgressStep(any());
    }

    @Test
    void guestPhoneMustOwnAnnouncement() {
        when(announcement.isGuestOwnedBy("01012345678")).thenReturn(false);

        CustomException failure = catchThrowableOfType(
                () -> service.startGuestDiagnosisForTest("ANN-TEST", "01012345678"), CustomException.class);

        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        verifyNoInteractions(bids);
        verify(announcement, never()).updateProgressStep(any());
    }

    @Test
    void guestOwnerCanAdvanceSelectedAnnouncement() {
        when(announcement.isGuestOwnedBy("01012345678")).thenReturn(true);

        service.startGuestDiagnosisForTest("ANN-TEST", "01012345678");

        verify(announcement).updateProgressStep(AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED);
        verify(announcement, never()).updateStatus(any());
    }

    @Test
    void announcementMustBeClosedAndAtStepThree() {
        when(announcement.isOwnedBy(10L)).thenReturn(true);
        when(announcement.getProgressStep()).thenReturn(AnnouncementProgressStepEnum.STEP_2_BID_CLOSED);

        CustomException failure = catchThrowableOfType(
                () -> service.startDiagnosisForTest(10L, "ANN-TEST"), CustomException.class);

        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.ANNOUNCEMENT_NOT_IN_SELECTION_STEP);
        verifyNoInteractions(bids);
        verify(announcement, never()).updateProgressStep(any());
    }

    @Test
    void exactlyOneSelectedBidIsRequired() {
        when(announcement.isOwnedBy(10L)).thenReturn(true);
        when(bids.findAllByAnnouncementWithLock(announcement)).thenReturn(List.of());

        CustomException failure = catchThrowableOfType(
                () -> service.startDiagnosisForTest(10L, "ANN-TEST"), CustomException.class);

        assertThat(failure.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_NOT_ELIGIBLE);
        verify(announcement, never()).updateProgressStep(any());
    }
}
