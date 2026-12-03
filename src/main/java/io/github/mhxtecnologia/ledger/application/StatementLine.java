package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.domain.Direction;
import java.time.Instant;
import java.util.UUID;

/**
 * Linha do extrato de uma conta.
 *
 * @param sequence posição do lançamento na gravação; serve de cursor para a próxima página
 */
public record StatementLine(
    long sequence,
    UUID entryId,
    String description,
    Direction direction,
    long amount,
    String currency,
    long balanceAfter,
    Instant createdAt) {}
