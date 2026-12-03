package io.github.mhxtecnologia.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UuidV7Test {

  @Test
  void hasVersion7AndTheIetfVariant() {
    UUID id = UuidV7.next();

    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
  }

  @Test
  void carriesTheTimestampSoIdsSortByCreationTime() {
    Instant earlier = Instant.parse("2026-01-01T00:00:00Z");
    UUID first = UuidV7.next(Clock.fixed(earlier, ZoneOffset.UTC));
    UUID second = UuidV7.next(Clock.fixed(earlier.plusMillis(1), ZoneOffset.UTC));

    assertThat(first.getMostSignificantBits() >>> 16).isEqualTo(earlier.toEpochMilli());
    assertThat(first).isLessThan(second);
  }
}
