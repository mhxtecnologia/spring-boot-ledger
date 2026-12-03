package io.github.mhxtecnologia.ledger.domain;

import java.util.UUID;

/**
 * Uma linha pedida para um lançamento: qual conta, qual lado, quanto e em qual moeda. A moeda vem
 * explícita para que um valor nunca seja interpretado na moeda errada.
 *
 * @param amount valor em unidades mínimas da moeda (centavos), sempre positivo
 */
public record PostingLine(UUID accountId, Direction direction, long amount, String currency) {}
