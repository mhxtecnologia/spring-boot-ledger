package io.github.mhxtecnologia.ledger.web;

import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.AccountType;
import io.github.mhxtecnologia.ledger.domain.Direction;
import io.github.mhxtecnologia.ledger.domain.JournalEntry;
import io.github.mhxtecnologia.ledger.domain.Posting;
import io.github.mhxtecnologia.ledger.domain.PostingLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Formatos de entrada e saída da API. Ficam separados do domínio para que uma mudança interna não
 * vire, sem querer, uma mudança de contrato.
 */
public final class Dtos {

  private Dtos() {}

  public record CreateAccountRequest(
      @NotBlank String code,
      @NotBlank String name,
      @NotNull AccountType type,
      @NotBlank String currency,
      boolean allowNegativeBalance) {}

  /** Linha pedida; {@code amount} em unidades mínimas da moeda (centavos). */
  public record PostingRequest(
      @NotNull UUID accountId,
      @NotNull Direction direction,
      @NotNull @Positive Long amount,
      @NotBlank String currency) {

    public PostingLine toLine() {
      return new PostingLine(accountId, direction, amount, currency);
    }
  }

  public record PostEntryRequest(
      @NotBlank String description, @NotEmpty List<@Valid @NotNull PostingRequest> postings) {}

  public record ReversalRequest(String description) {}

  public record AccountResponse(
      UUID id,
      String code,
      String name,
      AccountType type,
      String currency,
      boolean allowNegativeBalance,
      long balance,
      Instant createdAt) {

    public static AccountResponse of(Account account) {
      return new AccountResponse(
          account.id(),
          account.code(),
          account.name(),
          account.type(),
          account.currency(),
          account.allowNegativeBalance(),
          account.balance(),
          account.createdAt());
    }
  }

  public record PostingResponse(
      UUID accountId, Direction direction, long amount, String currency, long balanceAfter) {

    public static PostingResponse of(Posting posting) {
      return new PostingResponse(
          posting.accountId(),
          posting.direction(),
          posting.amount(),
          posting.currency(),
          posting.balanceAfter());
    }
  }

  public record JournalEntryResponse(
      UUID id,
      String description,
      UUID reversesId,
      String createdBy,
      Instant createdAt,
      List<PostingResponse> postings) {

    public static JournalEntryResponse of(JournalEntry entry) {
      return new JournalEntryResponse(
          entry.id(),
          entry.description(),
          entry.reversesId(),
          entry.createdBy(),
          entry.createdAt(),
          entry.postings().stream().map(PostingResponse::of).toList());
    }
  }

  public record PageResponse<T>(List<T> items, String nextCursor) {}
}
