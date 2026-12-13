package com.pos.hardware.application;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.pos.access.application.*;
import com.pos.hardware.application.DeviceProfileModels.*;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.hardware.infrastructure.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
class DeviceProfileReviewTest {
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void expiryAtExactBoundaryIsReadOnlyAndNeverAnAcknowledgement(){
  var t=UUID.randomUUID();var b=UUID.randomUUID();var user=UUID.randomUUID();var id=UUID.randomUUID();var device=UUID.randomUUID();var at=Instant.parse("2026-12-13T12:00:00Z");
  var actor=new BrowserActor(user,t,b,"Reviewer",1,List.of(),List.of());SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
  var rows=mock(DeviceProfileRepository.class);var devices=mock(HardwareRepository.class);var access=mock(AccessPolicy.class);
  when(rows.get(t,b,id)).thenReturn(new Profile(id,b,device,Preset.BROWSER_A4_RECEIPT_V1,"Pinned environment","test-only","a".repeat(64),at.minusSeconds(60),at,Set.of(Check.FULL_RECEIPT_READABLE,Check.TOTALS_AND_COPY_LABEL,Check.PAPER_ALIGNMENT),"APPROVED",1,user,at.minusSeconds(30),"Test"));
  when(devices.device(t,b,device)).thenReturn(new Device(device,b,UUID.randomUUID(),Kind.RECEIPT_PRINTER,"BROWSER_DIALOG","P","Printer","Model","REGISTERED",0,user,at,"Test","DECLARED_MANUAL_CHANNEL_ONLY"));
  var service=new DeviceProfileService(rows,devices,access,null,null,null,Clock.fixed(at,ZoneOffset.UTC));assertEquals("PROFILE_EXPIRED",service.review(id).reasonCode());assertEquals("DECLARED_CHANNEL_REVIEW_ONLY_NOT_DEVICE_ACK",service.review(id).scope());
  var before=new DeviceProfileService(rows,devices,access,null,null,null,Clock.fixed(at.minusNanos(1000),ZoneOffset.UTC));assertEquals("REVIEWED_OPERATOR_EVIDENCE",before.review(id).reasonCode());verify(rows,times(3)).get(t,b,id);verifyNoMoreInteractions(rows);
 }
}
