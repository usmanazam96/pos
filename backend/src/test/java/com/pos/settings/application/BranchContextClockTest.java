package com.pos.settings.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.pos.access.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchContextModels.*;
import com.pos.settings.infrastructure.BranchContextRepository;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class BranchContextClockTest {
  UUID tenant=UUID.randomUUID(),branch=UUID.randomUUID(),id=UUID.randomUUID(),user=UUID.randomUUID(),regionId=UUID.randomUUID();
  BranchContextRepository repository;BranchRegionPolicy regions;AccessPolicy access;LocalCommandExecutor commands;AuditRecorder audit;Context context;
  Instant from=Instant.parse("2020-01-01T00:00:00Z"),end=Instant.parse("2040-01-01T00:00:00Z"),review=Instant.parse("2030-01-01T00:00:00Z");
  @BeforeEach void setup(){
    repository=mock(BranchContextRepository.class);regions=mock(BranchRegionPolicy.class);access=mock(AccessPolicy.class);commands=mock(LocalCommandExecutor.class);audit=mock(AuditRecorder.class);
    var actor=new BrowserActor(user,tenant,branch,"Clock test operator",1,List.of(),List.of());SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
    context=new Context(id,branch,new Input("XX","PKR",2,from,end,review,"source","evidence","Review"),regionId,0,"Asia/Karachi",UUID.randomUUID(),from,"APPROVED",1);
    when(repository.current(eq(tenant),eq(branch),any())).thenAnswer(call->context);when(repository.get(tenant,branch,id)).thenAnswer(call->context);
    when(regions.capture(any())).thenReturn(new BranchRegionModels.Region(regionId,branch,"Asia/Karachi","Configured",user,0,from));
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  BranchContextService at(Instant time){return new BranchContextService(repository,regions,access,commands,audit,JsonMapper.builder().build(),Clock.fixed(time,ZoneOffset.UTC));}
  @Test void reviewDeadlineAndSourceEndAreHalfOpen(){
    assertEquals(review,at(review.minusNanos(1)).current().validUntil());assertEquals("BRANCH_CONTEXT_REVIEW_EXPIRED",assertThrows(SetupException.class,()->at(review).current()).code());
    assertEquals("BRANCH_CONTEXT_EXPIRED",assertThrows(SetupException.class,()->at(end).current()).code());
  }
  @Test void expiredReviewCannotBeRevivedThroughIndependentApproval(){
    context=new Context(id,branch,context.source(),regionId,0,context.timezone(),context.createdBy(),from,"DRAFT",0);
    when(commands.execute(any(),any(),any())).thenAnswer(call->{((Runnable)call.getArgument(1)).run();return ((java.util.function.Supplier<?>)call.getArgument(2)).get();});clearInvocations(regions);
    assertEquals("BRANCH_CONTEXT_REVIEW_EXPIRED",assertThrows(SetupException.class,()->at(review).approve(UUID.randomUUID(),id,0,new Reason("Review"))).code());verifyNoInteractions(regions,audit);
  }
  @Test void withdrawalAfterReviewExpiryAndRegionOutageNeverRecapturesRegion(){
    when(commands.execute(any(),any(),any())).thenAnswer(call->{((Runnable)call.getArgument(1)).run();return ((java.util.function.Supplier<?>)call.getArgument(2)).get();});clearInvocations(regions);
    assertEquals("WITHDRAWN",at(review.plusSeconds(1)).withdraw(UUID.randomUUID(),id,1,new Reason("Withdraw expired context")).status());verifyNoInteractions(regions);verify(repository).state(tenant,branch,id,1,"WITHDRAWN");
  }
  @Test void regionSnapshotMismatchIsNeverReplacedSilently(){
    when(regions.capture(any())).thenReturn(new BranchRegionModels.Region(UUID.randomUUID(),branch,"UTC","Other source",user,0,from));
    assertEquals("BRANCH_CONTEXT_REGION_CHANGED",assertThrows(SetupException.class,()->at(review.minusSeconds(1)).current()).code());
  }
}
