package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.domain.PostingLine;
import java.util.List;

/** Pedido de uma partida nova. */
public record PostEntryCommand(String description, List<PostingLine> lines) {

  public PostEntryCommand {
    lines = lines == null ? List.of() : List.copyOf(lines);
  }
}
