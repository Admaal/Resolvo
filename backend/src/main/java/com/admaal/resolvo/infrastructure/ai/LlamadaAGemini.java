package com.admaal.resolvo.infrastructure.ai;

import com.admaal.resolvo.application.IaNoDisponible;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.common.GoogleGenAiThinkingLevel;

/** Una llamada a un modelo concreto de Gemini, con limite de tiempo, y lo que contesto. */
final class LlamadaAGemini {

  /** {@code modelo} es el que dice la respuesta (un alias se resuelve en el modelo concreto). */
  record Llamada(String texto, String modelo, int tokensEntrada, int tokensSalida) {}

  private final ChatModel chat;
  private final Duration limite;
  private final GoogleGenAiThinkingLevel razonamiento;
  private final ExecutorService llamadas =
      Executors.newCachedThreadPool(
          tarea -> {
            Thread hilo = new Thread(tarea, "gemini-llamada");
            hilo.setDaemon(true);
            return hilo;
          });

  LlamadaAGemini(ChatModel chat, Duration limite, GoogleGenAiThinkingLevel razonamiento) {
    this.chat = chat;
    this.limite = limite;
    this.razonamiento = razonamiento;
  }

  /** Lanza una tarea en el mismo grupo de hilos: el sondeo prueba todos los modelos a la vez. */
  <T> Future<T> enParalelo(Callable<T> tarea) {
    return llamadas.submit(tarea);
  }

  Llamada llamar(String modelo, String prompt) {
    Prompt peticion = new Prompt(prompt, opciones(modelo));
    Future<ChatResponse> tarea = llamadas.submit(() -> chat.call(peticion));
    ChatResponse respuesta;
    try {
      respuesta = tarea.get(limite.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException agotado) {
      tarea.cancel(true);
      throw new RuntimeException("tiempo agotado con el modelo " + modelo, agotado);
    } catch (InterruptedException interrumpido) {
      Thread.currentThread().interrupt();
      tarea.cancel(true);
      throw new IllegalStateException(interrumpido);
    } catch (ExecutionException fallo) {
      if (fallo.getCause() instanceof RuntimeException causa) {
        throw causa;
      }
      throw new RuntimeException(fallo.getCause());
    }
    if (respuesta == null || respuesta.getResult() == null) {
      throw new IaNoDisponible("ia-no-disponible");
    }
    Usage uso = respuesta.getMetadata() == null ? null : respuesta.getMetadata().getUsage();
    String contesto = respuesta.getMetadata() == null ? null : respuesta.getMetadata().getModel();
    return new Llamada(
        textoDe(respuesta),
        contesto == null || contesto.isBlank() ? modelo : contesto,
        tokens(uso, true),
        tokens(uso, false));
  }

  /**
   * Las opciones de una peticion sustituyen a las configuradas, no se mezclan con ellas (Spring AI
   * 2): se parte de las configuradas para no perder la temperatura.
   */
  private GoogleGenAiChatOptions opciones(String modelo) {
    GoogleGenAiChatOptions.Builder opciones =
        chat.getOptions() instanceof GoogleGenAiChatOptions configuradas
            ? configuradas.mutate()
            : GoogleGenAiChatOptions.builder();
    opciones.model(modelo);
    if (razonamiento != null) {
      opciones.thinkingLevel(razonamiento);
    }
    return opciones.build();
  }

  /**
   * Une el texto de todas las Generation. Spring AI 2.1 devuelve una por candidato, y su getText()
   * ya junta las partes de texto sin las de razonamiento; antes habia una por parte y un JSON
   * repartido en varias llegaba cortado.
   */
  private static String textoDe(ChatResponse respuesta) {
    StringBuilder texto = new StringBuilder();
    for (Generation parte : respuesta.getResults()) {
      String trozo = parte.getOutput() == null ? null : parte.getOutput().getText();
      if (trozo != null) {
        texto.append(trozo);
      }
    }
    return texto.toString();
  }

  private static int tokens(Usage uso, boolean entrada) {
    if (uso == null) {
      return 0;
    }
    Integer valor = entrada ? uso.getPromptTokens() : uso.getCompletionTokens();
    return valor == null ? 0 : valor;
  }
}
