package com.admaal.resolvo.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.admaal.resolvo.application.Embebedor;
import com.admaal.resolvo.application.RedactorRespuestas;
import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.infrastructure.PostgresDePrueba;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

/** El perfil gemini arranca con una clave falsa y no hace ninguna llamada de red al crearse. */
@Tag("full")
@ActiveProfiles("gemini")
@SpringBootTest(classes = ResolvoApplication.class)
class PerfilGeminiTest {

  @DynamicPropertySource
  static void propiedades(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
    registro.add("RESOLVO_GEMINI_API_KEY", () -> "clave-falsa-de-prueba");
  }

  @Autowired Embebedor embebedor;
  @Autowired RedactorRespuestas redactor;
  @Autowired ChatModel chat;
  @Autowired GoogleGenAiTextEmbeddingModel embeddings;
  @Autowired RetryTemplate reintentos;
  @Autowired ObjectMapper json;

  @Test
  void conElPerfilGeminiSeUsanLosAdaptersDeSpringAi() {
    assertThat(embebedor).isInstanceOf(EmbebedorSpringAi.class);
    assertThat(redactor).isInstanceOf(RedactorSpringAi.class);
    assertThat(embebedor.modelo()).isEqualTo("gemini-embedding-001");
    assertThat(redactor.modelo()).isEqualTo("gemini-flash-lite-latest");
  }

  @Test
  void elModeloDeChatTomaLaTemperaturaDeLaConfiguracion() {
    assertThat(chat.getOptions().getTemperature()).isEqualTo(0.2);
  }

  @Test
  void losEmbeddingsTomanElModeloYLasDimensionesDeLaConfiguracion() {
    assertThat(embeddings.options.getModel()).isEqualTo("gemini-embedding-001");
    assertThat(embeddings.options.getDimensions()).isEqualTo(768);
  }

  /** El mapper que reciben los adapters: Gemini a veces escribe texto detras del JSON. */
  @Test
  void elMapperDeLaAplicacionToleraContenidoDetrasDelJson() {
    assertThat(json.readTree("{\"borrador\":\"hola\"} fin").path("borrador").stringValue())
        .isEqualTo("hola");
  }

  @Test
  void unFalloTransitorioSeIntentaDosVecesEnTotal() {
    AtomicInteger intentos = new AtomicInteger();

    assertThatThrownBy(
            () ->
                reintentos.execute(
                    () -> {
                      intentos.incrementAndGet();
                      throw new TransientAiException("503");
                    }))
        .hasStackTraceContaining("503");

    assertThat(intentos).hasValue(2);
  }
}
