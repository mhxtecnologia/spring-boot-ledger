package io.github.mhxtecnologia.ledger.web;

import io.github.mhxtecnologia.ledger.application.AccountService;
import io.github.mhxtecnologia.ledger.application.CreateAccountCommand;
import io.github.mhxtecnologia.ledger.application.Page;
import io.github.mhxtecnologia.ledger.application.StatementLine;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.web.Dtos.AccountResponse;
import io.github.mhxtecnologia.ledger.web.Dtos.CreateAccountRequest;
import io.github.mhxtecnologia.ledger.web.Dtos.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Contas: abertura, consulta do saldo, listagem e extrato. */
@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

  private final AccountService accounts;

  AccountController(AccountService accounts) {
    this.accounts = accounts;
  }

  @PostMapping
  ResponseEntity<AccountResponse> open(@Valid @RequestBody CreateAccountRequest request) {
    Account account =
        accounts.open(
            new CreateAccountCommand(
                request.code(),
                request.name(),
                request.type(),
                request.currency(),
                request.allowNegativeBalance()));
    return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.id()))
        .body(AccountResponse.of(account));
  }

  @GetMapping("/{id}")
  AccountResponse get(@PathVariable UUID id) {
    return AccountResponse.of(accounts.get(id));
  }

  @GetMapping
  PageResponse<AccountResponse> list(
      @RequestParam(required = false) String after, @RequestParam(defaultValue = "50") int limit) {
    Page<Account> page = accounts.list(after, limit);
    return new PageResponse<>(
        page.items().stream().map(AccountResponse::of).toList(), page.nextCursor());
  }

  @GetMapping("/{id}/postings")
  PageResponse<StatementLine> statement(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "0") long after,
      @RequestParam(defaultValue = "50") int limit) {
    Page<StatementLine> page = accounts.statement(id, after, limit);
    return new PageResponse<>(page.items(), page.nextCursor());
  }
}
