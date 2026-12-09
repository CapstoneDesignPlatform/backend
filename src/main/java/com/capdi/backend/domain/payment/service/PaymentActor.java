package com.capdi.backend.domain.payment.service;
import com.capdi.backend.domain.payment.entity.Payment;
import com.capdi.backend.domain.payment.repository.PaymentSourceRepository;
import com.capdi.backend.global.exception.*;
import com.capdi.backend.global.util.PhoneNumbers;
import java.util.Objects;
/** Constructed on the server only. A guest identity is resolved from a verified phone, never request IDs. */
public record PaymentActor(Long userId,Long guestClientInfoId,String verifiedPhone) {
 public static PaymentActor member(Long user){return new PaymentActor(user,null,null);}
 public static PaymentActor guest(Long client,String phone){if(phone==null)throw new CustomException(ErrorCode.UNAUTHORIZED);return new PaymentActor(null,client,phone);}
 /** Scoped guest capability; caller must bind its signed announcement scope to a guest client row. */
 public static PaymentActor guestCapability(Long client){if(client==null)throw new CustomException(ErrorCode.UNAUTHORIZED);return new PaymentActor(null,client,null);}
 static PaymentActor internal(Payment p){return p.getClientUserId()!=null?member(p.getClientUserId()):new PaymentActor(null,p.getGuestClientInfoId(),null);}
 public boolean isGuest(){return guestClientInfoId!=null;}
 public void require(PaymentSourceRepository sources,boolean lock){
  if((userId==null)==(guestClientInfoId==null))throw new CustomException(ErrorCode.UNAUTHORIZED);
  if(userId!=null){if(!"CLIENT".equals(sources.userType(userId,lock).orElse("")))throw new CustomException(ErrorCode.FORBIDDEN);}
  else {
   var client=sources.guestClient(guestClientInfoId,lock).orElseThrow(()->new CustomException(ErrorCode.FORBIDDEN));
   if(verifiedPhone!=null && (client.userId()!=null || !PhoneNumbers.sameNumber(client.phone(),verifiedPhone)))throw new CustomException(ErrorCode.FORBIDDEN);
  }
 }
 public boolean owns(Payment p){return isGuest()?p.getClientUserId()==null && Objects.equals(guestClientInfoId,p.getGuestClientInfoId()):p.getGuestClientInfoId()==null && Objects.equals(userId,p.getClientUserId());}
 public boolean owns(PaymentSourceRepository.AnnouncementSnapshot a){return a!=null && (isGuest()?a.ownerId()==null && Objects.equals(guestClientInfoId,a.clientInfoId()):Objects.equals(userId,a.ownerId()));}
}
