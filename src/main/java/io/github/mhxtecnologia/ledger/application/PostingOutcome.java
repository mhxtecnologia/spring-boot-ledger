package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.domain.JournalEntry;

/**
 * Resultado de uma gravação idempotente.
 *
 * @param replayed {@code true} quando a partida já existia e foi só devolvida de novo
 */
public record PostingOutcome(JournalEntry entry, boolean replayed) {}
