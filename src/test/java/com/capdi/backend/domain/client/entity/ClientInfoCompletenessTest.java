package com.capdi.backend.domain.client.entity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import static org.assertj.core.api.Assertions.*;
class ClientInfoCompletenessTest {
 @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"   ","서울시"})
 void addressIsOptional(String address){assertThat(ClientInfo.builder().companyName("테스트 회사").businessNumber("123-45-67891").address(address).build().isComplete()).isTrue();}
 @ParameterizedTest @NullAndEmptySource @ValueSource(strings="   ")
 void companyNameRemainsRequired(String name){assertThat(ClientInfo.hasRequiredCompanyInfo(name,"123-45-67891")).isFalse();}
 @ParameterizedTest @NullAndEmptySource @ValueSource(strings="   ")
 void businessNumberRemainsRequired(String number){assertThat(ClientInfo.hasRequiredCompanyInfo("테스트 회사",number)).isFalse();}
}
