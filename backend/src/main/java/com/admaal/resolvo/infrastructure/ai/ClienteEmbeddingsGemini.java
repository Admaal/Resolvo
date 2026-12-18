package com.admaal.resolvo.infrastructure.ai;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.resilience.annotation.ConcurrencyLimit;
import org.springframework.resilience.annotation.Retryable;

/**
 * Llamada protegida al modelo de embeddings con resiliencia nativa de Spring Framework 7: limita
 * concurrencia y reintenta solo fallos transitorios (429, 5xx o timeout) con backoff exponencial.
 */
class ClienteEmbeddingsGemini {

  private final EmbeddingModel modelo;

  ClienteEmbeddingsGemini(EmbeddingModel modelo) {
    this.modelo = modelo;
  }

  @ConcurrencyLimit(limitString = "${resolvo.gemini.concurrencia-maxima:4}")
  @Retryable(
      includes = FalloTransitorioEmbedding.class,
      maxRetries = 2,
      delayString = "${resolvo.gemini.reintento-ms:200}",
      multiplier = 2.0,
      jitterString = "${resolvo.gemini.reintento-jitter-ms:50}")
  public float[] embeber(String textoEnmascarado) {
    try {
      return modelo.embed(textoEnmascarado);
    } catch (RuntimeException error) {
      if (FalloDelProveedor.sePuedeProbarOtroModelo(error)) {
        throw new FalloTransitorioEmbedding(error);
      }
      throw error;
    }
  }
}
