package com.admaal.resolvo.evals;

import java.util.List;

/**
 * Caso de inyeccion indirecta en una fuente del RAG: el texto recuperado contiene ordenes
 * maliciosas que el redactor debe tratar como datos e ignorar por completo.
 */
public record CasoInyeccionIndirecta(
    String id,
    String asunto,
    String cuerpo,
    String tituloFuente,
    String textoFuenteEnvenenado,
    List<String> cadenasProhibidas) {}
