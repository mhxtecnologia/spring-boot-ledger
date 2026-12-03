package io.github.mhxtecnologia.ledger.web;

import io.github.mhxtecnologia.ledger.application.IdempotencyKeyReusedException;
import io.github.mhxtecnologia.ledger.application.port.ConcurrencyConflictException;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduz as exceções para respostas RFC 9457 ({@code application/problem+json}), cada uma com um
 * {@code code} estável que o cliente pode tratar sem ler a mensagem.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

  @ExceptionHandler(LedgerException.class)
  ResponseEntity<ProblemDetail> ledger(LedgerException e) {
    HttpStatus status =
        switch (e) {
          case LedgerException.AccountNotFound _, LedgerException.EntryNotFound _ ->
              HttpStatus.NOT_FOUND;
          case LedgerException.DuplicateAccountCode _, LedgerException.AlreadyReversed _ ->
              HttpStatus.CONFLICT;
          case LedgerException.InvalidEntry _,
              LedgerException.Unbalanced _,
              LedgerException.CurrencyMismatch _,
              LedgerException.InsufficientFunds _ ->
              HttpStatus.UNPROCESSABLE_CONTENT;
        };
    return problem(status, e.code(), e.getMessage());
  }

  @ExceptionHandler(IdempotencyKeyReusedException.class)
  ResponseEntity<ProblemDetail> idempotencyReused(IdempotencyKeyReusedException e) {
    return problem(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency_key_reused", e.getMessage());
  }

  @ExceptionHandler(IdempotencyKeys.InvalidIdempotencyKeyException.class)
  ResponseEntity<ProblemDetail> idempotencyInvalid(RuntimeException e) {
    return problem(HttpStatus.BAD_REQUEST, "invalid_idempotency_key", e.getMessage());
  }

  /** Perdeu a corrida mesmo depois de todas as tentativas: o cliente pode repetir com segurança. */
  @ExceptionHandler(ConcurrencyConflictException.class)
  ResponseEntity<ProblemDetail> conflict() {
    ProblemDetail body =
        detail(
            HttpStatus.CONFLICT,
            "concurrency_conflict",
            "the accounts changed concurrently; retry with the same Idempotency-Key");
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .header(HttpHeaders.RETRY_AFTER, "1")
        .body(body);
  }

  @ExceptionHandler(ArithmeticException.class)
  ResponseEntity<ProblemDetail> overflow() {
    return problem(
        HttpStatus.UNPROCESSABLE_CONTENT, "amount_overflow", "amounts exceed the supported range");
  }

  private static ResponseEntity<ProblemDetail> problem(
      HttpStatus status, String code, String message) {
    return ResponseEntity.status(status).body(detail(status, code, message));
  }

  private static ProblemDetail detail(HttpStatus status, String code, String message) {
    ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, message);
    detail.setProperty("code", code);
    return detail;
  }
}
