package com.admaal.resolvo.infrastructure.persistencia;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface BonoJpa extends JpaRepository<BonoEntity, String> {

  /** {@code select ... for update}: otra transaccion con el mismo bono espera a que esta termine. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select b from BonoEntity b where b.tokenHash = :tokenHash")
  Optional<BonoEntity> bloqueado(String tokenHash);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("update BonoEntity b set b.revocado = true where b.familia = :familia")
  void revocarFamilia(UUID familia);
}
