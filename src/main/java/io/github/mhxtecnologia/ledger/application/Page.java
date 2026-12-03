package io.github.mhxtecnologia.ledger.application;

import java.util.List;

/**
 * Página de uma listagem por cursor (keyset): custa o mesmo na primeira e na milésima página,
 * diferente de OFFSET, que lê e descarta tudo o que vem antes.
 *
 * @param nextCursor cursor da próxima página, ou {@code null} se esta é a última
 */
public record Page<T>(List<T> items, String nextCursor) {

  public Page {
    items = List.copyOf(items);
  }
}
