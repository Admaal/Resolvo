package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.BonoRefresh;
import java.util.Optional;
import java.util.UUID;

public interface SesionesRefresh {
  void guardar(BonoRefresh bono);

  /**
   * Lee el bono y lo reserva hasta que acabe la transaccion: dos refrescos a la vez con el mismo
   * bono no pueden rotarlo los dos.
   */
  Optional<BonoRefresh> porToken(String token);

  void revocarFamilia(UUID familia);

  String tokenNuevo();
}
