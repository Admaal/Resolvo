package com.admaal.resolvo.infrastructure.ai;

import com.admaal.resolvo.application.IaNoDisponible;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.common.GoogleGenAiThinkingLevel;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Llama a Gemini con una lista de modelos de respaldo. Los modelos se prueban por orden: Google
 * retira o satura modelos concretos (404, 503, cuota) y una demo no puede depender de que uno siga
 * vivo. Cada intento tiene un limite de tiempo y una peticion no prueba mas de {@code maxIntentos}
 * modelos, para acotar cuanto puede tardar. Lo comparten el redactor y el clasificador.
 */
public class LlamadorGemini {

  private static final Logger LOG = LoggerFactory.getLogger(LlamadorGemini.class);

  /** Lo que contesto el modelo y lo que costo: tokens y milisegundos de la llamada que sirvio. */
  public record Respuesta(
      String texto, String modelo, int tokensEntrada, int tokensSalida, long milisegundos) {}

  /** De que operacion y de que organizacion es una llamada; la organizacion puede faltar. */
  public record Contexto(String operacion, UUID organizacionId) {
    public static final Contexto SIN_CONTEXTO = new Contexto("sin-contexto", null);
  }

  /** Lo que se sabe de una peticion al terminar: con exito o sin el. */
  public record Observacion(
      Contexto contexto,
      String modelo,
      int tokensEntrada,
      int tokensSalida,
      long milisegundos,
      boolean exito) {}

  private record Sondeo(String modelo, boolean responde, long milisegundos, IaNoDisponible fallo) {}

  private final LlamadaAGemini gemini;
  private final List<String> modelos;
  private final int maxIntentos;
  private final ObservadoresDeGemini observadores = new ObservadoresDeGemini();
  private volatile List<String> orden;
  private volatile String modeloUsado;

  public LlamadorGemini(
      ChatModel chat, List<String> modelos, Duration limitePorIntento, int maxIntentos) {
    this(chat, modelos, limitePorIntento, maxIntentos, "");
  }

  /**
   * Con nivel de razonamiento (minimal, low, medium o high): menos razonamiento es menos latencia y
   * menos tokens de salida. En blanco, cada modelo usa el suyo por defecto.
   */
  public LlamadorGemini(
      ChatModel chat,
      List<String> modelos,
      Duration limitePorIntento,
      int maxIntentos,
      String razonamiento) {
    GoogleGenAiThinkingLevel nivel = nivel(razonamiento);
    if (modelos.isEmpty()) {
      throw new IllegalArgumentException("hace falta al menos un modelo");
    }
    this.gemini = new LlamadaAGemini(chat, limitePorIntento, nivel);
    this.modelos = List.copyOf(modelos);
    this.orden = this.modelos;
    this.maxIntentos = Math.max(1, maxIntentos);
    this.modeloUsado = this.modelos.get(0);
  }

  private static GoogleGenAiThinkingLevel nivel(String texto) {
    if (texto == null || texto.isBlank()) {
      return null;
    }
    return switch (texto.strip().toLowerCase(java.util.Locale.ROOT)) {
      case "minimal" -> GoogleGenAiThinkingLevel.MINIMAL;
      case "low" -> GoogleGenAiThinkingLevel.LOW;
      case "medium" -> GoogleGenAiThinkingLevel.MEDIUM;
      case "high" -> GoogleGenAiThinkingLevel.HIGH;
      default ->
          throw new IllegalArgumentException(
              "Nivel de razonamiento desconocido: " + texto + " (minimal, low, medium o high)");
    };
  }

  /** El modelo que contesto en la ultima llamada; antes de la primera, el preferido. */
  public String modelo() {
    return modeloUsado;
  }

  /**
   * Avisa de cada llamada que sirvio un modelo, con sus tokens y su duracion. Lo usan los evals y,
   * mas adelante, las metricas de la fase 5. El sondeo de arranque no cuenta, y un observador que
   * falla no rompe la llamada.
   */
  public void observar(Consumer<Respuesta> observador) {
    observadores.alResponder(observador);
  }

  /**
   * Como {@link #observar}, pero tambien avisa de las peticiones que fallan y dice de que operacion
   * y organizacion son. Una peticion deja una sola observacion, con el modelo que la sirvio o, si
   * ninguno pudo, el ultimo que se probo; su duracion es lo que esperaron las personas. Lo usa el
   * registro de metricas.
   */
  public void observarLlamadas(Consumer<Observacion> observador) {
    observadores.alTerminar(observador);
  }

  public Respuesta llamar(String prompt) {
    return llamar(Contexto.SIN_CONTEXTO, prompt);
  }

  @ConcurrencyLimit(limitString = "${resolvo.gemini.concurrencia-maxima:4}")
  public Respuesta llamar(Contexto contexto, String prompt) {
    IaNoDisponible ultimo = null;
    String ultimoModelo = orden.get(0);
    int intentos = 0;
    long inicioPeticion = System.nanoTime();
    for (String modelo : orden) {
      if (intentos++ >= maxIntentos) {
        break;
      }
      ultimoModelo = modelo;
      long inicio = System.nanoTime();
      try {
        LlamadaAGemini.Llamada llamada = gemini.llamar(modelo, prompt);
        modeloUsado = modelo;
        long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio);
        Respuesta respuesta =
            new Respuesta(
                llamada.texto(),
                llamada.modelo(),
                llamada.tokensEntrada(),
                llamada.tokensSalida(),
                ms);
        observadores.respuesta(respuesta);
        observadores.observacion(
            new Observacion(
                contexto,
                llamada.modelo(),
                llamada.tokensEntrada(),
                llamada.tokensSalida(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicioPeticion),
                true));
        return respuesta;
      } catch (RuntimeException error) {
        ultimo = FalloDelProveedor.de(error);
        if (!FalloDelProveedor.sePuedeProbarOtroModelo(error)) {
          LOG.warn(
              "Gemini: el modelo {} falla sin remedio: {}", modelo, FalloDelProveedor.resumen(error));
          avisarFallo(contexto, modelo, inicioPeticion);
          throw ultimo;
        }
        LOG.warn(
            "Gemini: el modelo {} no sirve ({}); pruebo el siguiente",
            modelo,
            FalloDelProveedor.resumen(error));
      }
    }
    LOG.warn("Gemini: ningun modelo respondio ({})", orden);
    avisarFallo(contexto, ultimoModelo, inicioPeticion);
    throw ultimo;
  }

  private void avisarFallo(Contexto contexto, String modelo, long inicioPeticion) {
    observadores.observacion(
        new Observacion(
            contexto,
            modelo,
            0,
            0,
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicioPeticion),
            false));
  }

  /**
   * Sondea todos los modelos a la vez con una llamada minima y sin datos de nadie, deja en el log
   * cuanto tarda cada uno y pone primero los que responden, del mas rapido al mas lento. Los que
   * fallan quedan al final como ultimo recurso: pueden recuperarse.
   */
  public String comprobar() {
    List<Future<Sondeo>> tareas = new ArrayList<>();
    for (String modelo : modelos) {
      tareas.add(gemini.enParalelo(() -> sondear(modelo)));
    }
    List<Sondeo> sanos = new ArrayList<>();
    IaNoDisponible ultimoFallo = null;
    for (Future<Sondeo> tarea : tareas) {
      Sondeo sondeo = esperar(tarea);
      if (sondeo.responde()) {
        sanos.add(sondeo);
      } else {
        ultimoFallo = sondeo.fallo();
      }
    }
    if (sanos.isEmpty()) {
      LOG.warn("Gemini sondeo: ningun modelo responde ({})", modelos);
      throw ultimoFallo;
    }
    sanos.sort(Comparator.comparingLong(Sondeo::milisegundos));
    List<String> nuevoOrden = new ArrayList<>();
    sanos.forEach(sondeo -> nuevoOrden.add(sondeo.modelo()));
    modelos.stream().filter(modelo -> !nuevoOrden.contains(modelo)).forEach(nuevoOrden::add);
    orden = List.copyOf(nuevoOrden);
    modeloUsado = orden.get(0);
    LOG.info("Gemini sondeo: orden de modelos {}", orden);
    return modeloUsado;
  }

  private Sondeo sondear(String modelo) {
    long inicio = System.nanoTime();
    try {
      gemini.llamar(modelo, "Responde solo con la palabra: ok");
      long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio);
      LOG.info("Gemini sondeo: {} responde en {} ms", modelo, ms);
      return new Sondeo(modelo, true, ms, null);
    } catch (RuntimeException error) {
      long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - inicio);
      LOG.warn(
          "Gemini sondeo: {} no responde tras {} ms ({})",
          modelo,
          ms,
          FalloDelProveedor.resumen(error));
      return new Sondeo(modelo, false, ms, FalloDelProveedor.de(error));
    }
  }

  private static Sondeo esperar(Future<Sondeo> tarea) {
    try {
      return tarea.get();
    } catch (InterruptedException interrumpido) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrumpido);
    } catch (ExecutionException fallo) {
      throw new IllegalStateException(fallo.getCause());
    }
  }
}
