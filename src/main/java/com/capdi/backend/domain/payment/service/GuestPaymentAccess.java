package com.capdi.backend.domain.payment.service;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.payment.repository.PaymentRepository;
import com.capdi.backend.global.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class GuestPaymentAccess {
 private final AnnouncementRepository announcements;private final PaymentRepository payments;
 public PaymentActor announcement(String phone,String code){
  var a=announcements.findByAnnouncementCode(code).orElseThrow(()->new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
  if(!a.isGuestOwnedBy(phone))throw new CustomException(ErrorCode.FORBIDDEN);
  return PaymentActor.guest(a.getClientInfo().getId(),phone);
 }
 public PaymentActor payment(String phone,Long id){
  var p=payments.findById(id).orElseThrow(()->new CustomException(ErrorCode.PAYMENT_NOT_FOUND));
  var actor=announcement(phone,p.getAnnouncementCode());
  if(!actor.owns(p))throw new CustomException(ErrorCode.FORBIDDEN);return actor;
 }
}
