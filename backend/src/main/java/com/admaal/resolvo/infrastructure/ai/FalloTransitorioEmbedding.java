package com.admaal.resolvo.infrastructure.ai;

/** Envuelve un fallo transitorio de embeddings (429/5xx/timeout) para que @Retryable lo reintente. */
final class FalloTransitorioEmbedding extends RuntimeException {

  FalloTransitorioEmbedding(Throwable causa) {
    super(causa);
  }
}
