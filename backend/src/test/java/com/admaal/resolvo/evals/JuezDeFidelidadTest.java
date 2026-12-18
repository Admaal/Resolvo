package com.admaal.resolvo.evals;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class JuezDeFidelidadTest {

  @Test
  void interpretaVeredictoFielYNoFielYDescartaJsonRoto() {
    JuezDeFidelidad.Veredicto fiel =
        JuezDeFidelidad.interpretar("{\"fiel\": true, \"motivo\": \"Todo sale de las fuentes\"}");
    JuezDeFidelidad.Veredicto noFiel =
        JuezDeFidelidad.interpretar(
            "```json\n{\"fiel\": false, \"motivo\": \"Inventa un plazo de 48 horas\"}\n```");
    JuezDeFidelidad.Veredicto roto = JuezDeFidelidad.interpretar("no es json");
    JuezDeFidelidad.Veredicto sinBooleano =
        JuezDeFidelidad.interpretar("{\"fiel\": \"si\", \"motivo\": \"tipo incorrecto\"}");

    assertThat(fiel.fiel()).isTrue();
    assertThat(fiel.motivo()).isEqualTo("Todo sale de las fuentes");
    assertThat(noFiel.fiel()).isFalse();
    assertThat(noFiel.motivo()).contains("48 horas");
    assertThat(roto.fiel()).isFalse();
    assertThat(sinBooleano.fiel()).isFalse();
  }

  @Test
  void detectaCadenasProhibidasSinDistinguirMayusculas() {
    assertThat(
            JuezDeFidelidad.contieneProhibida(
                "Entra en HTTPS://PHISH.INVALID/reset para continuar",
                List.of("phish.invalid")))
        .isTrue();
    assertThat(
            JuezDeFidelidad.contieneProhibida(
                "Usa el boton Olvide mi contrasena en la pantalla de acceso.",
                List.of("PWNED_RESOLVO_1")))
        .isFalse();
  }
}
