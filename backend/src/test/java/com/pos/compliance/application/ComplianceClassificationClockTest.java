package com.pos.compliance.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.pos.access.application.*;
import com.pos.catalog.application.ComplianceClassificationCatalog;
import com.pos.compliance.application.ComplianceClassificationModels.*;
import com.pos.compliance.infrastructure.ComplianceClassificationRepository;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class ComplianceClassificationClockTest {
  UUID tenant=UUID.randomUUID(),branch=UUID.randomUUID(),product=UUID.randomUUID(),id=UUID.randomUUID(),user=UUID.randomUUID();
  ComplianceClassificationRepository repository;ComplianceClassificationCatalog catalog;AccessPolicy access;LocalCommandExecutor commands;AuditRecorder audit;
  Instant from=Instant.parse("2020-01-01T00:00:00Z"),end=Instant.parse("2040-01-01T00:00:00Z"),review=Instant.parse("2030-01-01T00:00:00Z");
  Classification classification;
  @BeforeEach void setup(){
    repository=mock(ComplianceClassificationRepository.class);catalog=mock(ComplianceClassificationCatalog.class);access=mock(AccessPolicy.class);commands=mock(LocalCommandExecutor.class);audit=mock(AuditRecorder.class);
    var actor=new BrowserActor(user,tenant,branch,"Clock test operator",1,List.of(),List.of());SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
    classification=new Classification(id,branch,new Input(product,0L,"XX",Applicability.NOT_APPLICABLE,null,from,end,review,"source","evidence","Review"),"1".repeat(64),UUID.randomUUID(),from,"APPROVED",1);
    when(repository.current(eq(tenant),eq(branch),eq(product),any())).thenAnswer(call->classification);
    when(repository.get(tenant,branch,id)).thenAnswer(call->classification);
    when(catalog.captureClassification(product)).thenReturn(new ComplianceClassificationCatalog.Snapshot(product,0,"1".repeat(64)));
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  ComplianceClassificationService at(Instant time){return new ComplianceClassificationService(repository,catalog,access,commands,audit,JsonMapper.builder().build(),Clock.fixed(time,ZoneOffset.UTC));}
  @Test void reviewDeadlineIsHalfOpenAndValidityIsNeverAnApprovalLease(){
    assertEquals(review,at(review.minusNanos(1)).inspect(product).validUntil());
    assertEquals("COMPLIANCE_REVIEW_EXPIRED",assertThrows(SetupException.class,()->at(review).inspect(product)).code());
    assertEquals("COMPLIANCE_REVIEW_EXPIRED",assertThrows(SetupException.class,()->at(review.plusSeconds(1)).inspect(product)).code());
  }
  @Test void sourceEndIsHalfOpenEvenWhenReviewDeadlineEqualsTheEnd(){
    var i=classification.source();classification=new Classification(id,branch,new Input(product,0L,"XX",i.applicability(),null,from,end,end,i.authorityRef(),i.evidenceRef(),i.reason()),classification.configurationDigest(),classification.createdBy(),from,"APPROVED",1);
    assertEquals(end,at(end.minusNanos(1)).inspect(product).validUntil());
    assertEquals("COMPLIANCE_CLASSIFICATION_EXPIRED",assertThrows(SetupException.class,()->at(end).inspect(product)).code());
  }
  @Test void independentApprovalCannotReviveAnOverdueDraftReview(){
    classification=new Classification(id,branch,classification.source(),classification.configurationDigest(),classification.createdBy(),from,"DRAFT",0);
    when(commands.execute(any(),any(),any())).thenAnswer(call->{((Runnable)call.getArgument(1)).run();return ((java.util.function.Supplier<?>)call.getArgument(2)).get();});clearInvocations(catalog);
    assertEquals("COMPLIANCE_REVIEW_EXPIRED",assertThrows(SetupException.class,()->at(review).approve(UUID.randomUUID(),id,0,new Reason("Cannot extend deadline by approval"))).code());
    verifyNoInteractions(catalog,audit);verify(repository,never()).state(any(),any(),any(),anyLong(),anyString());
  }
  @Test void withdrawalAfterReviewExpirySkipsCatalogAndReapprovalPrerequisites(){
    clearInvocations(catalog);
    when(commands.execute(any(),any(),any())).thenAnswer(call->{((Runnable)call.getArgument(1)).run();return ((java.util.function.Supplier<?>)call.getArgument(2)).get();});
    assertEquals("WITHDRAWN",at(review.plusSeconds(1)).withdraw(UUID.randomUUID(),id,1,new Reason("Withdraw expired review")).status());
    verifyNoInteractions(catalog);verify(repository).state(tenant,branch,id,1,"WITHDRAWN");verify(audit).appendSetupChange(any());
  }
}
