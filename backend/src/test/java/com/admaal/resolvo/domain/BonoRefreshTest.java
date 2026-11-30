package com.admaal.resolvo.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BonoRefreshTest {

  private static final Instant EMITIDO = Instant.parse("2026-11-04T10:00:00Z");

  @Test
  void caducaJustoAlCumplirSuVigencia() {
    BonoRefresh bono = BonoRefresh.nuevo("t", new UsuarioId(UUID.randomUUID()), EMITIDO);

    assertThat(bono.caducado(EMITIDO.plus(BonoRefresh.VIGENCIA).minusMillis(1))).isFalse();
    assertThat(bono.caducado(EMITIDO.plus(BonoRefresh.VIGENCIA))).isTrue();
  }

  @Test
  void rotarConservaLaFamiliaYEmpiezaOtraVigencia() {
    BonoRefresh bono = BonoRefresh.nuevo("t", new UsuarioId(UUID.randomUUID()), EMITIDO);
    Instant rotacion = EMITIDO.plus(Duration.ofDays(10));

    BonoRefresh rotado = bono.rotado("t2", rotacion);

    assertThat(rotado.familia()).isEqualTo(bono.familia());
    assertThat(rotado.caducaEn()).isEqualTo(rotacion.plus(BonoRefresh.VIGENCIA));
    assertThat(rotado.inservible()).isFalse();
  }
}
