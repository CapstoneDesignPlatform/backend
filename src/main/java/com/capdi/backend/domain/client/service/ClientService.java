package com.capdi.backend.domain.client.service;

import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.client.dto.ClientInfoRequest;
import com.capdi.backend.domain.client.dto.ClientInfoResponse;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClientService {

    private final ClientRepository clientRepository;
    private final UserRepository userRepository;
    private final AnnouncementRepository announcementRepository;
    private final BidRepository bidRepository;

    @Transactional
    public ClientInfoResponse saveGuestClientInfo(ClientInfoRequest request) {
        ClientInfo clientInfo = ClientInfo.builder()
                .user(null)
                .representativeName(request.getRepresentativeName())
                .managerName(request.getManagerName())
                .contact(request.getContact())
                .email(request.getEmail())
                .companyName(request.getCompanyName())
                .businessNumber(request.getBusinessNumber())
                .address(request.getAddress())
                .website(request.getWebsite())
                .description(request.getDescription())
                .build();

        return ClientInfoResponse.from(clientRepository.save(clientInfo));
    }

    @Transactional
    public ClientInfoResponse saveClientInfo(Long userId, ClientInfoRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        if (clientRepository.existsByUser_Id(userId)) {
            throw new CustomException(ErrorCode.CLIENT_INFO_ALREADY_EXISTS);
        }

        ClientInfo clientInfo = ClientInfo.builder()
                .user(user)
                .representativeName(request.getRepresentativeName())
                .managerName(request.getManagerName())
                .contact(request.getContact())
                .email(request.getEmail())
                .companyName(request.getCompanyName())
                .businessNumber(request.getBusinessNumber())
                .address(request.getAddress())
                .website(request.getWebsite())
                .description(request.getDescription())
                .build();

        return ClientInfoResponse.from(clientRepository.save(clientInfo));
    }

    @Transactional
    public ClientInfoResponse updateClientInfo(Long userId, ClientInfoRequest request) {
        ClientInfo clientInfo = clientRepository.findByUser_Id(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.CLIENT_INFO_NOT_FOUND));

        // 입찰과 같은 순서(공고 잠금 → 입찰 조회)로 잠가 동시 입찰과 경합하지 않게 한다.
        List<Announcement> activeAnnouncements = announcementRepository
                .findAllByClientInfoAndStatusWithLock(clientInfo, AnnouncementStatusEnum.ACTIVE);

        boolean complete = ClientInfo.hasRequiredCompanyInfo(
                request.getCompanyName(), request.getBusinessNumber());
        if (!complete && bidRepository.countInProgressBidsByClientInfoIdWithLock(clientInfo.getId()) > 0) {
            throw new CustomException(ErrorCode.CLIENT_INFO_REQUIRED_AFTER_BID);
        }

        applyClientInfoUpdate(clientInfo, request, request.getContact());

        AnnouncementProgressStepEnum targetStep = progressStepFor(complete);
        activeAnnouncements.stream()
                .filter(announcement -> isBeforeClosing(announcement.getProgressStep()))
                .forEach(announcement -> announcement.updateProgressStep(targetStep));

        return ClientInfoResponse.from(clientInfo);
    }

    @Transactional
    public ClientInfoResponse updateGuestClientInfo(String announcementCode, ClientInfoRequest request, String verifiedPhone) {
        Announcement announcement = announcementRepository.findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        if (!announcement.isGuestOwnedBy(verifiedPhone)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }

        if (announcement.getStatus() != AnnouncementStatusEnum.ACTIVE
                || !isBeforeClosing(announcement.getProgressStep())) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_NOT_EDITABLE);
        }

        if (announcementRepository.existsByClientInfoAndIdNot(announcement.getClientInfo(), announcement.getId())) {
            throw new CustomException(ErrorCode.GUEST_CLIENT_INFO_SHARED);
        }

        boolean complete = ClientInfo.hasRequiredCompanyInfo(
                request.getCompanyName(), request.getBusinessNumber());
        if (!complete && bidRepository.countByAnnouncementCodeWithLock(announcementCode) > 0) {
            throw new CustomException(ErrorCode.CLIENT_INFO_REQUIRED_AFTER_BID);
        }

        ClientInfo clientInfo = announcement.getClientInfo();
        applyClientInfoUpdate(clientInfo, request, clientInfo.getContact());
        announcement.updateProgressStep(progressStepFor(complete));

        clientRepository.flush();
        return ClientInfoResponse.from(clientInfo);
    }

    private static boolean isBeforeClosing(AnnouncementProgressStepEnum step) {
        return step == AnnouncementProgressStepEnum.STEP_1_REGISTERED
                || step == AnnouncementProgressStepEnum.STEP_2_BID_CLOSED;
    }

    private static AnnouncementProgressStepEnum progressStepFor(boolean companyInfoComplete) {
        return companyInfoComplete
                ? AnnouncementProgressStepEnum.STEP_2_BID_CLOSED
                : AnnouncementProgressStepEnum.STEP_1_REGISTERED;
    }

    private void applyClientInfoUpdate(ClientInfo clientInfo, ClientInfoRequest request, String contact) {
        if (request.getManagerName() != null) {
            clientInfo.updateManagerName(request.getManagerName());
        }
        clientInfo.update(
                request.getCompanyName(),
                request.getBusinessNumber(),
                request.getRepresentativeName(),
                contact,
                request.getEmail(),
                request.getAddress(),
                request.getWebsite(),
                request.getDescription()
        );
    }

    public ClientInfoResponse getClientInfo(Long userId) {
        ClientInfo clientInfo = clientRepository.findByUser_Id(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.CLIENT_INFO_NOT_FOUND));

        return ClientInfoResponse.from(clientInfo);
    }
}
