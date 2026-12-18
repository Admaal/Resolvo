package com.admaal.resolvo.infrastructure.ai;

import com.admaal.resolvo.application.Embebedor;
import com.admaal.resolvo.application.IaNoDisponible;
import com.admaal.resolvo.application.RegistroLlamadas;
import com.admaal.resolvo.application.Reloj;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.EnmascaradorPii;
import com.admaal.resolvo.domain.LlamadaIa;
import com.admaal.resolvo.domain.OrganizacionId;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;

public class EmbebedorSpringAi implements Embebedor {

  private static final Logger LOG = LoggerFactory.getLogger(EmbebedorSpringAi.class);

  /** Gemini no devuelve los tokens de un embedding: se estima uno por cada cuatro caracteres. */
  private static final int CARACTERES_POR_TOKEN = 4;

  private final ClienteEmbeddingsGemini cliente;
  private final String nombreDelModelo;
  private final RegistroLlamadas registro;
  private final Reloj reloj;

  /**
   * Cada embedding deja una fila en el registro de llamadas, con la organizacion si se sabe: asi
   * cuenta en los tokens del presupuesto diario y sale en las metricas (ADR-0013).
   */
  public EmbebedorSpringAi(
      EmbeddingModel modelo, String nombreDelModelo, RegistroLlamadas registro, Reloj reloj) {
    this(new ClienteEmbeddingsGemini(modelo), nombreDelModelo, registro, reloj);
  }

  EmbebedorSpringAi(
      ClienteEmbeddingsGemini cliente,
      String nombreDelModelo,
      RegistroLlamadas registro,
      Reloj reloj) {
    this.cliente = cliente;
    this.nombreDelModelo = nombreDelModelo;
    this.registro = registro;
    this.reloj = reloj;
  }

  @Override
  public String modelo() {
    return nombreDelModelo;
  }

  @Override
  public Embedding embeber(String texto) {
    return embeber(null, texto);
  }

  @Override
  public Embedding embeber(OrganizacionId organizacionId, String texto) {
    String enmascarado = EnmascaradorPii.enmascarar(texto);
    Instant cuando = reloj.ahora();
    long inicio = System.nanoTime();
    try {
      Embedding embedding = new Embedding(cliente.embeber(enmascarado));
      anotar(organizacionId, tokensEstimados(enmascarado), inicio, cuando, true);
      return embedding;
    } catch (RuntimeException error) {
      LOG.warn("Gemini embeddings: {}", FalloDelProveedor.resumen(error));
      anotar(organizacionId, 0, inicio, cuando, false);
      throw FalloDelProveedor.de(error);
    }
  }

  private static int tokensEstimados(String texto) {
    return (texto.length() + CARACTERES_POR_TOKEN - 1) / CARACTERES_POR_TOKEN;
  }

  private void anotar(
      OrganizacionId organizacionId, int tokens, long inicio, Instant cuando, boolean exito) {
    try {
      registro.registrar(
          new LlamadaIa(
              UUID.randomUUID(),
              organizacionId,
              LlamadaIa.EMBEBER,
              nombreDelModelo,
              tokens,
              0,
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio),
              exito,
              cuando));
    } catch (RuntimeException error) {
      // Las metricas no pueden tumbar la busqueda.
      LOG.warn("No se pudo anotar un embedding: {}", error.getMessage());
    }
  }
}
