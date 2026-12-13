package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogSearchModels.Request;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.catalog.infrastructure.CatalogSearchRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionTimedOutException;

class CatalogQueryServiceTest {

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void closesTheRequestContractBeforeStartingAnyRead() {
    var tenant = UUID.randomUUID();
    authenticate(UUID.randomUUID(), tenant);
    var service = service(new CatalogSearchLimits(Clock.systemUTC(), 60, 10, 2, 1, 10, 300), mock(PlatformTransactionManager.class));

    assertEquals("INVALID_QUERY", assertThrows(CatalogException.class,
        () -> service.products(new Request("x".repeat(129), null, null, null, null, null, 20, null))).code());
    assertEquals("INVALID_QUERY", assertThrows(CatalogException.class,
        () -> service.products(new Request("name", "POS", null, null, null, null, 20, null))).code());
    assertEquals("INVALID_QUERY", assertThrows(CatalogException.class,
        () -> service.products(new Request("name", null, "ACTIVE", null, null, null, 20, null))).code());
    assertEquals("INVALID_QUERY", assertThrows(CatalogException.class,
        () -> service.products(new Request("name", null, null, null, null, null, 101, null))).code());
  }

  @Test
  void mapsTransactionTimeoutToReadUnavailableAndAlwaysReleasesSearchPermits() {
    var tenant = UUID.randomUUID();
    var user = UUID.randomUUID();
    authenticate(user, tenant);
    var limits = new CatalogSearchLimits(Clock.systemUTC(), 60, 2, 1, 1, 10, 300);
    var transactions = mock(PlatformTransactionManager.class);
    when(transactions.getTransaction(any(TransactionDefinition.class)))
        .thenThrow(new TransactionTimedOutException("internal timeout"));
    var service = service(limits, transactions);

    var unavailable = assertThrows(CatalogSearchUnavailableException.class,
        () -> service.products(new Request("draft", null, null, null, null, null, 20, null)));
    assertNull(unavailable.getCause());
    try (var released = limits.acquire(tenant, user)) { }
  }

  private static CatalogQueryService service(CatalogSearchLimits limits, PlatformTransactionManager transactions) {
    return new CatalogQueryService(mock(AccessPolicy.class), mock(CatalogRepository.class),
        mock(CatalogSearchRepository.class), mock(CatalogSearchCursor.class), limits, mock(JdbcTemplate.class),
        transactions, 2000);
  }

  private static void authenticate(UUID user, UUID tenant) {
    var actor = new BrowserActor(user, tenant, null, "Search test", 0, List.of(), List.of());
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        actor, null, List.of()));
  }
}
