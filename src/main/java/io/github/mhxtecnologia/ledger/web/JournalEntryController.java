package io.github.mhxtecnologia.ledger.web;

import io.github.mhxtecnologia.ledger.application.LedgerService;
import io.github.mhxtecnologia.ledger.application.PostEntryCommand;
import io.github.mhxtecnologia.ledger.application.PostingOutcome;
import io.github.mhxtecnologia.ledger.web.Dtos.JournalEntryResponse;
import io.github.mhxtecnologia.ledger.web.Dtos.PostEntryRequest;
import io.github.mhxtecnologia.ledger.web.Dtos.PostingRequest;
import io.github.mhxtecnologia.ledger.web.Dtos.ReversalRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Partidas: lançar, consultar e estornar. As gravações exigem {@code Idempotency-Key}; repetir a
 * chamada com a mesma chave devolve a mesma partida, com o cabeçalho {@code Idempotent-Replayed}.
 */
@RestController
@RequestMapping("/api/v1/journal-entries")
class JournalEntryController {

  private final LedgerService ledger;

  JournalEntryController(LedgerService ledger) {
    this.ledger = ledger;
  }

  @PostMapping
  ResponseEntity<JournalEntryResponse> post(
      @AuthenticationPrincipal Jwt caller,
      @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
      @Valid @RequestBody PostEntryRequest request) {
    String key = IdempotencyKeys.require(idempotencyKey);
    PostEntryCommand command =
        new PostEntryCommand(
            request.description(),
            request.postings().stream().map(PostingRequest::toLine).toList());
    return created(ledger.post(caller.getSubject(), key, command));
  }

  @GetMapping("/{id}")
  JournalEntryResponse get(@PathVariable UUID id) {
    return JournalEntryResponse.of(ledger.get(id));
  }

  @PostMapping("/{id}/reversal")
  ResponseEntity<JournalEntryResponse> reverse(
      @AuthenticationPrincipal Jwt caller,
      @RequestHeader(name = IdempotencyKeys.HEADER, required = false) String idempotencyKey,
      @PathVariable UUID id,
      @RequestBody(required = false) ReversalRequest request) {
    String key = IdempotencyKeys.require(idempotencyKey);
    String description = request == null ? null : request.description();
    return created(ledger.reverse(caller.getSubject(), key, id, description));
  }

  private static ResponseEntity<JournalEntryResponse> created(PostingOutcome outcome) {
    JournalEntryResponse body = JournalEntryResponse.of(outcome.entry());
    return ResponseEntity.created(URI.create("/api/v1/journal-entries/" + body.id()))
        .header(IdempotencyKeys.REPLAYED_HEADER, Boolean.toString(outcome.replayed()))
        .body(body);
  }
}
