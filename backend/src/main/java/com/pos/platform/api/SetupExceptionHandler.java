package com.pos.platform.api;

import com.pos.access.application.AccessPolicyService.AuthorizationUnavailableException;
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
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackages = {"com.pos.settings.api", "com.pos.inventory.api", "com.pos.tax.api", "com.pos.compliance.api", "com.pos.pos.api"})
public class SetupExceptionHandler {
  @ExceptionHandler(SetupException.class)
  public ResponseEntity<Problem> rejected(SetupException failure) { return problem(failure.status(), failure.code(), false); }
  @ExceptionHandler(IdempotencyConflictException.class)
  public ResponseEntity<Problem> conflict() { return problem(409, "IDEMPOTENCY_PAYLOAD_MISMATCH", false); }
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<Problem> denied() { return problem(403, "FORBIDDEN", false); }
  @ExceptionHandler({HttpMessageNotReadableException.class, ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Problem> invalid() { return problem(400, "INVALID_REQUEST", false); }
  @ExceptionHandler({DataAccessException.class, AuthorizationUnavailableException.class, AuditUnavailableException.class,
      OutboxUnavailableException.class, CommandStorageUnavailableException.class, org.springframework.transaction.TransactionException.class})
  public ResponseEntity<Problem> unavailable() { return problem(503, "SETUP_UNAVAILABLE", true); }
  private ResponseEntity<Problem> problem(int status, String code, boolean retryable) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(new Problem(code, retryable ? "The outcome may be unknown; retry with the original command key" : "The setup request could not be completed",
            List.of(), UUID.randomUUID(), retryable));
  }
  public record Problem(String code, String message, List<Object> fieldErrors, UUID correlationId, boolean retryable) {}
}
