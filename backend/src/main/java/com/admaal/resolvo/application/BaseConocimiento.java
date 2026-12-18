package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.Fragmento;
import com.admaal.resolvo.domain.FuenteConocimiento;
import com.admaal.resolvo.domain.OrganizacionId;
import java.util.List;
import java.util.UUID;

public interface BaseConocimiento {

  /** La distancia coseno va de 0 (identico) a 2 (opuesto): con 2 no se descarta nada. */
  double SIN_LIMITE = 2.0;

  boolean estaIndexada(
      OrganizacionId organizacionId,
      FuenteConocimiento fuente,
      UUID fuenteId,
      String hashFuente,
      String modelo);

  void reemplazar(
      OrganizacionId organizacionId,
      FuenteConocimiento fuente,
      UUID fuenteId,
      String hashFuente,
      String modelo,
      List<FragmentoIndexado> fragmentos);

  /** Quita los fragmentos de una fuente, por ejemplo los de un ticket que se reabre. */
  void borrar(OrganizacionId organizacionId, FuenteConocimiento fuente, UUID fuenteId);

  default List<Fragmento> buscar(
      OrganizacionId organizacionId, Embedding consulta, int k, UUID excluirFuenteId) {
    return buscar(organizacionId, consulta, "", k, excluirFuenteId, SIN_LIMITE);
  }

  /** Los {@code k} fragmentos mas cercanos cuya distancia coseno no supera {@code distanciaMaxima}. */
  default List<Fragmento> buscar(
      OrganizacionId organizacionId,
      Embedding consulta,
      int k,
      UUID excluirFuenteId,
      double distanciaMaxima) {
    return buscar(organizacionId, consulta, "", k, excluirFuenteId, distanciaMaxima);
  }

  /**
   * Busqueda hibrida: combina similitud vectorial (acotada por {@code distanciaMaxima}) y busqueda
   * lexica en espanol sobre {@code textoConsulta} mediante RRF.
   */
  List<Fragmento> buscar(
      OrganizacionId organizacionId,
      Embedding consulta,
      String textoConsulta,
      int k,
      UUID excluirFuenteId,
      double distanciaMaxima);
}
