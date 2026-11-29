package com.admaal.resolvo.application.soporte;

import com.admaal.resolvo.application.Embebedor;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.OrganizacionId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class EmbebedorFalso implements Embebedor {

  private final List<String> textos = new ArrayList<>();
  private final List<OrganizacionId> organizaciones = new ArrayList<>();

  @Override
  public String modelo() {
    return "falso-768";
  }

  @Override
  public Embedding embeber(String texto) {
    textos.add(texto);
    Random azar = new Random(texto.hashCode());
    float[] valores = new float[Embedding.DIMENSION];
    for (int i = 0; i < valores.length; i++) {
      valores[i] = azar.nextFloat();
    }
    return new Embedding(valores);
  }

  @Override
  public Embedding embeber(OrganizacionId organizacionId, String texto) {
    organizaciones.add(organizacionId);
    return embeber(texto);
  }

  /** La organizacion de cada llamada hecha con organizacion, en orden. */
  public List<OrganizacionId> organizaciones() {
    return java.util.Collections.unmodifiableList(organizaciones);
  }

  public int llamadas() {
    return textos.size();
  }

  public List<String> textos() {
    return List.copyOf(textos);
  }

  public void reiniciar() {
    textos.clear();
  }
}
