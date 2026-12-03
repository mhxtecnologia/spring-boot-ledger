package io.github.mhxtecnologia.ledger.application.port;

import io.github.mhxtecnologia.ledger.application.StatementLine;
import io.github.mhxtecnologia.ledger.domain.JournalEntry;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência das partidas e dos lançamentos, só por anexação. */
public interface JournalRepository {

  /**
   * Grava a partida e os lançamentos dela.
   *
   * @return a partida com a data de criação atribuída pelo banco
   * @throws io.github.mhxtecnologia.ledger.domain.LedgerException.AlreadyReversed se for um estorno
   *     de uma partida que já tem estorno
   */
  JournalEntry insert(JournalEntry entry);

  Optional<JournalEntry> findById(UUID id);

  /** Se a partida já tem um estorno gravado. */
  boolean isReversed(UUID id);

  /** Extrato da conta em ordem de gravação, a partir do lançamento seguinte a {@code after}. */
  List<StatementLine> statement(UUID accountId, long after, int limit);
}
