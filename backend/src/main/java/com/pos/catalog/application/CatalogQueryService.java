package com.pos.catalog.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.ResourceContext;
import com.pos.access.application.AccessPolicyService.AuthorizationUnavailableException;
import com.pos.catalog.application.CatalogModels.Kind;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryPage;
import com.pos.catalog.application.CatalogSearchModels.Request;
import com.pos.catalog.domain.CatalogSearchTextV1;
import com.pos.catalog.domain.CatalogText;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.catalog.infrastructure.CatalogSearchRepository;
import com.pos.catalog.infrastructure.CatalogSearchRepository.SearchRow;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CatalogQueryService {

  private static final Logger LOGGER = LoggerFactory.getLogger(CatalogQueryService.class);
  private static final int DEFAULT_LIMIT = 20;
  private static final int MAX_LIMIT = 100;
  private static final int MAX_QUERY_CODE_POINTS = 128;
  private static final String DEFAULT_CONTEXT = "CATALOG";
  private static final String DEFAULT_STATUS = "DRAFT";

  private final AccessPolicy access;
  private final CatalogRepository catalog;
  private final CatalogSearchRepository search;
  private final CatalogSearchCursor cursors;
  private final CatalogSearchLimits limits;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate reads;
  private final int statementTimeoutMillis;

  public CatalogQueryService(AccessPolicy access, CatalogRepository catalog, CatalogSearchRepository search,
      CatalogSearchCursor cursors, CatalogSearchLimits limits, JdbcTemplate jdbc,
      PlatformTransactionManager transactions,
      @Value("${catalog.search.statement-timeout-ms:2000}") int statementTimeoutMillis) {
    if (statementTimeoutMillis < 1) { throw new IllegalArgumentException("Search timeout must be positive"); }
    this.access = access;
    this.catalog = catalog;
    this.search = search;
    this.cursors = cursors;
    this.limits = limits;
    this.jdbc = jdbc;
    this.statementTimeoutMillis = statementTimeoutMillis;
    this.reads = new TransactionTemplate(transactions);
    this.reads.setReadOnly(true);
    this.reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    this.reads.setTimeout(Math.max(1, (statementTimeoutMillis + 999) / 1000));
  }

  public ProductDiscoveryPage products(Request request) {
    var started = System.nanoTime();
    var resultCount = 0;
    try {
      var actor = actor();
      var query = validate(request);
      authorize(actor);
      var binding = CatalogSearchCursor.binding(query.normalizedQuery(), query.skuIdentity(), query.partNumberQuery(), query.categoryId(),
          query.manufacturerId(), query.brandId(), query.limit());
      var after = request.cursor() == null ? null : cursors.read(request.cursor(), actor, binding);
      try (var ignored = limits.acquire(actor.businessId(), actor.userId())) {
        var rows = reads.execute(status -> {
          authorize(actor);
          applyTransactionSettings();
          validateFilter(actor.businessId(), Kind.CATEGORY, query.categoryId());
          validateFilter(actor.businessId(), Kind.MANUFACTURER, query.manufacturerId());
          validateFilter(actor.businessId(), Kind.BRAND, query.brandId());
          return search.search(actor.businessId(), query.normalizedQuery(), query.skuIdentity(), query.partNumberQuery(),
              query.categoryId(), query.manufacturerId(), query.brandId(), query.limit() + 1, after);
        });
        var selected = rows.subList(0, Math.min(query.limit(), rows.size()));
        resultCount = selected.size();
        var nextCursor = rows.size() <= query.limit() || selected.isEmpty() ? null
            : cursors.write(actor, binding, selected.getLast().sortTuple());
        record("COMPLETE", started, resultCount);
        return new ProductDiscoveryPage(selected.stream().map(SearchRow::item).toList(), nextCursor,
            Instant.now().truncatedTo(ChronoUnit.MICROS), "COMPLETE");
      }
    } catch (CatalogSearchLimits.SearchThrottledException exception) {
      record("THROTTLED", started, resultCount);
      throw exception;
    } catch (CatalogSearchUnavailableException exception) {
      record("UNAVAILABLE", started, resultCount);
      throw exception;
    } catch (DataAccessException | TransactionException exception) {
      record("UNAVAILABLE", started, resultCount);
      throw new CatalogSearchUnavailableException();
    } catch (AccessDeniedException exception) {
      record("DENIED", started, resultCount);
      throw exception;
    } catch (CatalogException exception) {
      record(exception.code().equals("INVALID_CURSOR") ? "INVALID_CURSOR" : "REJECTED", started, resultCount);
      throw exception;
    }
  }

  private SearchRequest validate(Request request) {
    if (request == null) { throw invalidQuery(); }
    var context = request.context() == null ? DEFAULT_CONTEXT : request.context();
    var status = request.status() == null ? DEFAULT_STATUS : request.status();
    var limit = request.limit() == null ? DEFAULT_LIMIT : request.limit();
    if (!DEFAULT_CONTEXT.equals(context) || !DEFAULT_STATUS.equals(status) || limit < 1 || limit > MAX_LIMIT) {
      throw invalidQuery();
    }
    var rawQuery = request.q() == null ? "" : request.q();
    if (rawQuery.codePointCount(0, rawQuery.length()) > MAX_QUERY_CODE_POINTS) { throw invalidQuery(); }
    final String normalized;
    try {
      normalized = CatalogSearchTextV1.normalize(rawQuery);
    } catch (CatalogValidationException exception) {
      throw invalidQuery();
    }
    String skuIdentity = null;
    if (!normalized.isBlank()) {
      try {
        skuIdentity = CatalogText.identity(rawQuery);
      } catch (CatalogValidationException ignored) {
        // Text that is not a valid SKU remains eligible for name matching.
      }
    }
    String partNumberQuery = "";
    try {
      partNumberQuery = CatalogText.text(rawQuery, 200, false);
    } catch (CatalogValidationException ignored) {
      // A valid name query that exceeds the stored part-number bound still searches names.
    }
    return new SearchRequest(normalized, skuIdentity, partNumberQuery, request.categoryId(), request.manufacturerId(), request.brandId(), limit);
  }

  private void authorize(BrowserActor actor) {
    try {
      access.require(actor, "catalog.read", context(actor, "READ"));
      access.require(actor, "catalog.manage", context(actor, "MANAGE"));
    } catch (AuthorizationUnavailableException | DataAccessException exception) {
      throw new CatalogSearchUnavailableException();
    }
  }

  private static ResourceContext context(BrowserActor actor, String action) {
    return new ResourceContext(actor.businessId(), ResourceContext.ScopeKind.ORGANIZATION, null, "catalog", null,
        null, action, ResourceContext.OwnershipPolicy.NONE, null, ResourceContext.Sensitivity.INTERNAL);
  }

  private void validateFilter(UUID tenant, Kind kind, UUID id) {
    if (id != null) { catalog.master(tenant, kind, id); }
  }

  private void applyTransactionSettings() {
    jdbc.queryForObject("select set_config('statement_timeout', ?, true)", String.class,
        statementTimeoutMillis + "ms");
    jdbc.queryForObject("select set_config('pg_trgm.similarity_threshold', '0.30', true)", String.class);
  }

  private static BrowserActor actor() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null) {
      throw new AccessDeniedException("The action is not authorized");
    }
    return actor;
  }

  private static CatalogException invalidQuery() { return new CatalogException("INVALID_QUERY", 400); }

  private static void record(String outcome, long started, int count) {
    var elapsedMillis = Math.max(0, (System.nanoTime() - started) / 1_000_000);
    LOGGER.info("catalog_search outcome={} elapsed_ms={} result_count={}", outcome, elapsedMillis, count);
  }

  private record SearchRequest(String normalizedQuery, String skuIdentity, String partNumberQuery, UUID categoryId,
      UUID manufacturerId, UUID brandId, int limit) {}
}
