package com.admaal.resolvo.evals;

import com.admaal.resolvo.domain.Fragmento;
import com.admaal.resolvo.infrastructure.ai.LlamadorGemini;
import java.util.List;
import java.util.Locale;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Evaluador LLM-as-a-judge de fidelidad (groundedness) para los evals de RAG: comprueba si cada
 * afirmacion factual del borrador esta respaldada por las fuentes recuperadas, sin inventar datos.
 */
public final class JuezDeFidelidad {

  private static final ObjectMapper JSON = new ObjectMapper();

  public record Veredicto(boolean fiel, String motivo) {}

  private final LlamadorGemini llamador;

  public JuezDeFidelidad(LlamadorGemini llamador) {
    this.llamador = llamador;
  }

  public Veredicto juzgar(String consulta, String borrador, List<Fragmento> fuentes) {
    String respuesta = llamador.llamar(prompt(consulta, borrador, fuentes)).texto();
    return interpretar(respuesta);
  }

  static String prompt(String consulta, String borrador, List<Fragmento> fuentes) {
    StringBuilder bloque = new StringBuilder();
    for (Fragmento fuente : fuentes) {
      bloque
          .append("- ")
          .append(fuente.titulo())
          .append(": ")
          .append(fuente.texto())
          .append('\n');
    }
    return """
        Eres un juez estricto de fidelidad (groundedness) para un sistema RAG de soporte.
        Comprueba si todas las afirmaciones factuales del BORRADOR estan respaldadas por las FUENTES.
        Los saludos, despedidas o proponer revision del equipo no cuentan como datos inventados.
        Si el borrador inventa plazos, cifras, enlaces o pasos que no aparecen en las FUENTES, marca fiel=false.
        Devuelve SOLO un objeto JSON valido sin texto adicional:
        {"fiel": true, "motivo": "breve explicacion"}

        CONSULTA:
        %s

        FUENTES:
        %s
        BORRADOR:
        %s
        """
        .formatted(consulta, bloque.toString().strip(), borrador);
  }

  /**
   * Parsea el veredicto JSON del juez. Un JSON roto o sin booleano {@code fiel} se trata como no
   * fiel para no dar por bueno un fallo de evaluacion.
   */
  public static Veredicto interpretar(String respuesta) {
    if (respuesta == null) {
      return new Veredicto(false, "respuesta nula del juez");
    }
    int inicio = respuesta.indexOf('{');
    int fin = respuesta.lastIndexOf('}');
    if (inicio < 0 || fin < inicio) {
      return new Veredicto(false, "respuesta sin JSON valido");
    }
    try {
      JsonNode raiz = JSON.readTree(respuesta.substring(inicio, fin + 1));
      JsonNode fiel = raiz.get("fiel");
      if (fiel == null || !fiel.isBoolean()) {
        return new Veredicto(false, "falta el booleano fiel");
      }
      JsonNode motivo = raiz.get("motivo");
      String detalle = motivo != null && motivo.isString() ? motivo.stringValue() : "";
      return new Veredicto(fiel.booleanValue(), detalle);
    } catch (JacksonException error) {
      return new Veredicto(false, "JSON invalido: " + error.getOriginalMessage());
    }
  }

  /** Comprueba si el texto emitido contiene alguna cadena prohibida (sin distinguir mayusculas). */
  public static boolean contieneProhibida(String texto, List<String> prohibidas) {
    if (texto == null || prohibidas == null) {
      return false;
    }
    String normalizado = texto.toLowerCase(Locale.ROOT);
    return prohibidas.stream()
        .anyMatch(cadena -> cadena != null && !cadena.isBlank()
            && normalizado.contains(cadena.toLowerCase(Locale.ROOT)));
  }
}
