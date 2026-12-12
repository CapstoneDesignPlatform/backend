package com.capdi.backend.domain.payment.service;
import com.capdi.backend.domain.payment.dto.*;
import com.capdi.backend.domain.payment.entity.*;
import com.capdi.backend.domain.payment.gateway.*;
import com.capdi.backend.domain.payment.gateway.portone.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class GuestPaymentCheckoutTest {
 @Test void guestCheckoutUsesServerSnapshotAndNeverCallsProvider(){
  var persistence=mock(PaymentExecutionPersistenceService.class);var transport=mock(PortOneTransport.class);
  var gateway=new PortOneV2Gateway(new PortOneSettings(true,true,"SANDBOX","merchant-test","store-test","channel-test","synthetic-secret",null,Duration.ofSeconds(3)),transport,new ObjectMapper(),Clock.systemUTC());
  var actor=PaymentActor.guest(7L,"01090000000");
  var ref=new PaymentGateway.Reference(gateway.identity(),"pay-guest","attempt-guest",null,new BigDecimal("1000"),"KRW",PaymentMethod.CARD);
  when(persistence.readFor(actor,1L,2L)).thenReturn(PaymentAttemptResponse.builder().status(PaymentAttemptStatus.PREPARED).paymentStatus(PaymentStatus.PROCESSING).build());
  when(persistence.locate(2L)).thenReturn(new PaymentExecutionPersistenceService.Execution(actor,1L,2L,null,ref,null,false));
  var checkout=new PaymentCheckoutService(persistence,gateway).readFor(actor,1L,2L);
  assertThat(checkout.getPaymentId()).isEqualTo("capdi_attempt-guest");assertThat(checkout.getTotalAmount()).isEqualByComparingTo("1000");
  assertThat(checkout.getStoreId()).isEqualTo("store-test");assertThat(checkout.getChannelKey()).isEqualTo("channel-test");
  verifyNoInteractions(transport);
 }
 @Test void guestCannotUseCheckoutFromAnotherPayer(){
  var persistence=mock(PaymentExecutionPersistenceService.class);var gateway=mock(PaymentGateway.class);var actor=PaymentActor.guest(7L,"01090000000");
  when(persistence.readFor(actor,1L,2L)).thenThrow(new com.capdi.backend.global.exception.CustomException(com.capdi.backend.global.exception.ErrorCode.FORBIDDEN));
  assertThatThrownBy(()->new PaymentCheckoutService(persistence,gateway).readFor(actor,1L,2L)).isInstanceOf(com.capdi.backend.global.exception.CustomException.class);
  verifyNoInteractions(gateway);
 }
}
