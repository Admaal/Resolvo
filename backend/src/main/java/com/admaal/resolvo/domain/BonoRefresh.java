package com.admaal.resolvo.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Bono de refresco de un solo uso. Caduca {@link #VIGENCIA} despues de emitirse; rotarlo emite otro
 * con la vigencia entera.
 */
public final class BonoRefresh {

  /** La misma que la cookie: pasado este plazo el servidor tampoco lo acepta. */
  public static final Duration VIGENCIA = Duration.ofDays(14);

  private final String token;
  private final UsuarioId usuarioId;
  private final UUID familia;
  private boolean consumido;
  private boolean revocado;
  private final Instant caducaEn;

  public BonoRefresh(
      String token,
      UsuarioId usuarioId,
      UUID familia,
      boolean consumido,
      boolean revocado,
      Instant caducaEn) {
    this.token = token;
    this.usuarioId = usuarioId;
    this.familia = familia;
    this.consumido = consumido;
    this.revocado = revocado;
    this.caducaEn = caducaEn;
  }

  public static BonoRefresh nuevo(String token, UsuarioId usuarioId, Instant ahora) {
    return new BonoRefresh(token, usuarioId, UUID.randomUUID(), false, false, ahora.plus(VIGENCIA));
  }

  public BonoRefresh rotado(String tokenNuevo, Instant ahora) {
    return new BonoRefresh(tokenNuevo, usuarioId, familia, false, false, ahora.plus(VIGENCIA));
  }

  public void consumir() {
    consumido = true;
  }

  public void revocar() {
    revocado = true;
  }

  public boolean inservible() {
    return consumido || revocado;
  }

  public boolean caducado(Instant ahora) {
    return !ahora.isBefore(caducaEn);
  }

  public String token() {
    return token;
  }

  public UsuarioId usuarioId() {
    return usuarioId;
  }

  public UUID familia() {
    return familia;
  }

  public boolean consumido() {
    return consumido;
  }

  public boolean revocado() {
    return revocado;
  }

  public Instant caducaEn() {
    return caducaEn;
  }
}
