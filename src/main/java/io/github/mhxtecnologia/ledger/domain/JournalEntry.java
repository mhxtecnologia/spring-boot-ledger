package io.github.mhxtecnologia.ledger.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Partida de diário: um conjunto de lançamentos que precisa fechar (débitos = créditos em cada
 * moeda). É só anexada, nunca alterada; um erro se corrige com outra partida, o estorno.
 *
 * @param reversesId a partida que esta estorna, ou {@code null}
 */
public record JournalEntry(
    UUID id,
    String description,
    UUID reversesId,
    String createdBy,
    Instant createdAt,
    List<Posting> postings) {

  public static final int MAX_LINES = 100;
  public static final int MAX_DESCRIPTION = 500;

  public JournalEntry {
    postings = List.copyOf(postings);
  }

  public boolean isReversal() {
    return reversesId != null;
  }

  /** As linhas de uma nova partida que anula esta. */
  public List<PostingLine> reversalLines() {
    if (isReversal()) {
      throw new LedgerException.InvalidEntry("a reversal cannot be reversed; post a new entry");
    }
    return postings.stream().map(Posting::reversed).toList();
  }

  /**
   * Valida as linhas contra as contas atuais e calcula o resultado da partida.
   *
   * @param accounts contas envolvidas, indexadas pelo id (as que faltarem geram erro)
   * @return a partida e as contas com o saldo e a versão já atualizados
   */
  public static Result post(
      UUID id,
      String description,
      UUID reversesId,
      String createdBy,
      List<PostingLine> lines,
      Map<UUID, Account> accounts) {
    validateShape(description, lines);

    Map<String, long[]> totals = new TreeMap<>();
    Map<UUID, Account> current = new HashMap<>();
    List<Posting> postings = new ArrayList<>(lines.size());

    for (PostingLine line : lines) {
      Account account = accounts.get(line.accountId());
      if (account == null) {
        throw new LedgerException.AccountNotFound(line.accountId());
      }
      if (!account.currency().equals(line.currency())) {
        throw new LedgerException.CurrencyMismatch(
            account.code(), account.currency(), line.currency());
      }
      Account updated = account.apply(line.direction(), line.amount());
      current.put(updated.id(), updated);
      postings.add(
          new Posting(
              line.accountId(),
              line.direction(),
              line.amount(),
              line.currency(),
              updated.balance()));

      long[] sums = totals.computeIfAbsent(line.currency(), c -> new long[2]);
      int side = line.direction() == Direction.DEBIT ? 0 : 1;
      sums[side] = Math.addExact(sums[side], line.amount());
    }

    totals.forEach((currency, sums) -> {
      if (sums[0] != sums[1]) {
        throw new LedgerException.Unbalanced(currency, sums[0], sums[1]);
      }
    });

    // Ordem estável por id: a persistência atualiza as contas sempre na mesma ordem, o que evita
    // deadlock entre duas partidas que tocam as mesmas contas em ordens diferentes.
    List<Account> updatedAccounts =
        current.values().stream().sorted(Comparator.comparing(Account::id)).toList();
    JournalEntry entry = new JournalEntry(id, description, reversesId, createdBy, null, postings);
    return new Result(entry, updatedAccounts);
  }

  private static void validateShape(String description, List<PostingLine> lines) {
    if (description == null || description.isBlank() || description.length() > MAX_DESCRIPTION) {
      throw new LedgerException.InvalidEntry(
          "description must have 1 to " + MAX_DESCRIPTION + " characters");
    }
    if (lines == null || lines.size() < 2 || lines.size() > MAX_LINES) {
      throw new LedgerException.InvalidEntry(
          "an entry needs between 2 and " + MAX_LINES + " postings");
    }
    Set<UUID> seen = new HashSet<>();
    for (PostingLine line : lines) {
      if (line == null || line.accountId() == null || line.direction() == null) {
        throw new LedgerException.InvalidEntry("every posting needs an account and a direction");
      }
      if (line.amount() <= 0) {
        throw new LedgerException.InvalidEntry("posting amounts must be positive");
      }
      Account.requireCurrency(line.currency());
      if (!seen.add(line.accountId())) {
        throw new LedgerException.InvalidEntry(
            "account " + line.accountId() + " appears more than once in the entry");
      }
    }
  }

  /** Resultado de uma partida validada: o que gravar e como as contas ficam. */
  public record Result(JournalEntry entry, List<Account> updatedAccounts) {}
}
