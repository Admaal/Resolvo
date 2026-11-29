package com.admaal.resolvo.application;

import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.OrganizacionId;

public interface Embebedor {
  String modelo();

  Embedding embeber(String texto);

  /**
   * Con la organizacion de la que es el texto, para que el embedding cuente en su consumo de IA.
   * Quien no lleva la cuenta (los dobles de prueba) puede ignorarla.
   */
  default Embedding embeber(OrganizacionId organizacionId, String texto) {
    return embeber(texto);
  }
}
