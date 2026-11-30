package com.admaal.resolvo.infrastructure.ai;

import com.admaal.resolvo.infrastructure.ai.LlamadorGemini.Observacion;
import com.admaal.resolvo.infrastructure.ai.LlamadorGemini.Respuesta;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Quien quiere saber de cada llamada a Gemini. Un observador que falla no rompe la llamada. */
final class ObservadoresDeGemini {

  private static final Logger LOG = LoggerFactory.getLogger(ObservadoresDeGemini.class);

  private final List<Consumer<Respuesta>> respuestas = new CopyOnWriteArrayList<>();
  private final List<Consumer<Observacion>> observaciones = new CopyOnWriteArrayList<>();

  void alResponder(Consumer<Respuesta> observador) {
    respuestas.add(observador);
  }

  void alTerminar(Consumer<Observacion> observador) {
    observaciones.add(observador);
  }

  void respuesta(Respuesta respuesta) {
    for (Consumer<Respuesta> observador : respuestas) {
      try {
        observador.accept(respuesta);
      } catch (RuntimeException error) {
        LOG.warn("Un observador de Gemini fallo: {}", error.getMessage());
      }
    }
  }

  void observacion(Observacion observacion) {
    for (Consumer<Observacion> observador : observaciones) {
      try {
        observador.accept(observacion);
      } catch (RuntimeException error) {
        LOG.warn("Un observador de llamadas de Gemini fallo: {}", error.getMessage());
      }
    }
  }
}
