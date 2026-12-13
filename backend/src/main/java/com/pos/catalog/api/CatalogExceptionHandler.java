package com.pos.catalog.api;

import com.pos.access.application.AccessPolicyService.AuthorizationUnavailableException;
import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogSearchLimits.SearchThrottledException;
import com.pos.catalog.application.CatalogSearchUnavailableException;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.platform.outbox.TransactionalOutbox.OutboxUnavailableException;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {CatalogController.class, CatalogBarcodeController.class, CatalogAliasController.class, CatalogMasterNameController.class, CatalogBrandController.class, CatalogVariantDetailController.class, CatalogPackController.class, CatalogLifecycleController.class, CatalogReadinessController.class})
public class CatalogExceptionHandler {

  @ExceptionHandler(CatalogException.class)
  public ResponseEntity<Problem> catalog(CatalogException exception) {
    return problem(exception.status(), exception.code(), "The catalog request could not be completed", exception.status() >= 500);
  }

  @ExceptionHandler(CatalogValidationException.class)
  public ResponseEntity<Problem> validation(CatalogValidationException exception) {
    return problem(422, exception.code(), "The catalog input is invalid", false);
  }

  @ExceptionHandler(IdempotencyConflictException.class)
  public ResponseEntity<Problem> idempotencyConflict() {
    return problem(409, "IDEMPOTENCY_PAYLOAD_MISMATCH", "The command key is bound to different input", false);
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Problem> forbidden() {
    return problem(403, "FORBIDDEN", "The action is not authorized", false);
  }

  @ExceptionHandler(CatalogSearchUnavailableException.class)
  public ResponseEntity<Problem> searchUnavailable() {
    return problem(503, "CATALOG_SEARCH_UNAVAILABLE", "Catalog search is temporarily unavailable. Retry the search", true);
  }

  @ExceptionHandler(SearchThrottledException.class)
  public ResponseEntity<Problem> searchThrottled(SearchThrottledException exception) {
    return ResponseEntity.status(429).header(HttpHeaders.RETRY_AFTER, Integer.toString(exception.retryAfterSeconds()))
        .cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(new Problem("CATALOG_SEARCH_THROTTLED", "Catalog search is temporarily busy. Wait before retrying",
            List.of(), UUID.randomUUID(), false));
  }

  @ExceptionHandler({AuthorizationUnavailableException.class, AuditUnavailableException.class,
      CommandStorageUnavailableException.class, DataAccessException.class, OutboxUnavailableException.class, org.springframework.transaction.TransactionException.class})
  public ResponseEntity<Problem> unavailable() {
    return problem(503, "CATALOG_UNAVAILABLE",
        "The catalog is unavailable. The outcome may be unknown; retry using the same idempotency key", true);
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
      ServletRequestBindingException.class, MethodArgumentNotValidException.class})
  public ResponseEntity<Problem> invalidRequest() {
    return problem(400, "INVALID_REQUEST", "The catalog request is invalid", false);
  }

  private static ResponseEntity<Problem> problem(int status, String code, String message, boolean retryable) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(new Problem(code, message, List.of(), UUID.randomUUID(), retryable));
  }

  public record Problem(String code, String message, List<Object> fieldErrors, UUID correlationId, boolean retryable) {}
}
