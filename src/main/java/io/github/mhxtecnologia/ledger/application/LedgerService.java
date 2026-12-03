package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.application.port.AccountRepository;
import io.github.mhxtecnologia.ledger.application.port.ConcurrencyConflictException;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyKeyTakenException;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyStore;
import io.github.mhxtecnologia.ledger.application.port.JournalRepository;
import io.github.mhxtecnologia.ledger.application.port.UnitOfWork;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.JournalEntry;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import io.github.mhxtecnologia.ledger.domain.PostingLine;
import io.github.mhxtecnologia.ledger.domain.UuidV7;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Casos de uso de partidas: lançar e estornar, ambos idempotentes.
 *
 * <p>Cada gravação acontece numa transação que reserva a chave de idempotência, valida a partida
 * contra os saldos lidos, grava os lançamentos e atualiza as contas com lock otimista. Se outra
 * transação mexeu numa das contas no meio do caminho, tudo é desfeito e tentado de novo, até o
 * limite da {@link RetryPolicy}.
 */
public final class LedgerService {

  private final AccountRepository accounts;
  private final JournalRepository journal;
  private final IdempotencyStore idempotency;
  private final UnitOfWork unitOfWork;
  private final RetryPolicy retry;

  public LedgerService(
      AccountRepository accounts,
      JournalRepository journal,
      IdempotencyStore idempotency,
      UnitOfWork unitOfWork,
      RetryPolicy retry) {
    this.accounts = accounts;
    this.journal = journal;
    this.idempotency = idempotency;
    this.unitOfWork = unitOfWork;
    this.retry = retry;
  }

  /** Lança uma partida nova. Repetir a chamada com a mesma chave devolve a mesma partida. */
  public PostingOutcome post(String clientId, String idempotencyKey, PostEntryCommand command) {
    String fingerprint = fingerprint(command);
    return execute(
        clientId,
        idempotencyKey,
        fingerprint,
        entryId -> plan(entryId, command.description(), null, clientId, command.lines()));
  }

  /** Estorna uma partida com outra, de lançamentos invertidos. Cada partida só tem um estorno. */
  public PostingOutcome reverse(
      String clientId, String idempotencyKey, UUID originalId, String description) {
    String text = description == null || description.isBlank() ? null : description;
    String fingerprint =
        digest("reverse\n" + originalId + "\n" + (text == null ? "-" : "+" + text));
    return execute(
        clientId,
        idempotencyKey,
        fingerprint,
        entryId -> {
          JournalEntry original =
              journal
                  .findById(originalId)
                  .orElseThrow(() -> new LedgerException.EntryNotFound(originalId));
          // Checagem antecipada só para dar o erro certo; quem garante a regra numa corrida é o
          // índice único do banco, que o repositório traduz para o mesmo erro.
          if (journal.isReversed(originalId)) {
            throw new LedgerException.AlreadyReversed(originalId);
          }
          String reason = text != null ? text : "Reversal of " + original.description();
          if (reason.length() > JournalEntry.MAX_DESCRIPTION) {
            reason = reason.substring(0, JournalEntry.MAX_DESCRIPTION);
          }
          return plan(entryId, reason, originalId, clientId, original.reversalLines());
        });
  }

  public JournalEntry get(UUID id) {
    return journal.findById(id).orElseThrow(() -> new LedgerException.EntryNotFound(id));
  }

  private JournalEntry.Result plan(
      UUID entryId, String description, UUID reversesId, String clientId, List<PostingLine> lines) {
    List<UUID> ids = lines.stream().map(PostingLine::accountId).distinct().toList();
    Map<UUID, Account> current = accounts.findAllById(ids);
    return JournalEntry.post(entryId, description, reversesId, clientId, lines, current);
  }

  private PostingOutcome execute(
      String clientId,
      String key,
      String fingerprint,
      Function<UUID, JournalEntry.Result> planner) {
    Optional<PostingOutcome> earlier = replay(clientId, key, fingerprint);
    if (earlier.isPresent()) {
      return earlier.get();
    }

    UUID entryId = UuidV7.next();
    for (int attempt = 1; ; attempt++) {
      try {
        JournalEntry stored =
            unitOfWork.inTransaction(() -> {
              // A chave vem primeiro: uma requisição duplicada e simultânea fica parada no
              // índice único até esta terminar, em vez de refazer todo o trabalho.
              idempotency.claim(clientId, key, fingerprint, entryId);
              JournalEntry.Result result = planner.apply(entryId);
              JournalEntry saved = journal.insert(result.entry());
              accounts.updateBalances(result.updatedAccounts());
              return saved;
            });
        return new PostingOutcome(stored, false);
      } catch (IdempotencyKeyTakenException e) {
        return replay(clientId, key, fingerprint)
            .orElseThrow(() -> new IllegalStateException("idempotency key vanished", e));
      } catch (ConcurrencyConflictException e) {
        if (attempt >= retry.maxAttempts()) {
          throw e;
        }
        retry.pause(attempt);
      }
    }
  }

  private Optional<PostingOutcome> replay(String clientId, String key, String fingerprint) {
    return idempotency
        .find(clientId, key)
        .map(stored -> {
          if (!stored.fingerprint().equals(fingerprint)) {
            throw new IdempotencyKeyReusedException();
          }
          return new PostingOutcome(get(stored.entryId()), true);
        });
  }

  /**
   * Impressão digital do pedido: SHA-256 de uma forma canônica dos campos. Guardar o hash, e não o
   * corpo, basta para detectar uma chave reaproveitada com outro conteúdo.
   */
  static String fingerprint(PostEntryCommand command) {
    // O tamanho antes da descrição impede que uma quebra de linha nela imite uma linha de
    // lançamento e gere a mesma impressão digital para pedidos diferentes.
    String description = String.valueOf(command.description());
    StringBuilder canonical =
        new StringBuilder("post\n").append(description.length()).append(':').append(description);
    for (PostingLine line : command.lines()) {
      if (line == null) {
        canonical.append("\nnull");
        continue;
      }
      canonical
          .append('\n')
          .append(line.accountId())
          .append('|')
          .append(line.direction())
          .append('|')
          .append(line.amount())
          .append('|')
          .append(line.currency());
    }
    return digest(canonical.toString());
  }

  private static String digest(String text) {
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(sha.digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is always available", e);
    }
  }
}
