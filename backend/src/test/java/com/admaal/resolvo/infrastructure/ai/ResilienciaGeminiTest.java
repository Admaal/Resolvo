package com.admaal.resolvo.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.admaal.resolvo.application.Embebedor;
import com.admaal.resolvo.application.IaNoDisponible;
import com.admaal.resolvo.application.RegistroLlamadas;
import com.admaal.resolvo.application.Reloj;
import com.admaal.resolvo.application.soporte.RegistroLlamadasEnMemoria;
import com.admaal.resolvo.application.soporte.RelojManual;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.OrganizacionId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.databind.ObjectMapper;

/**
 * Resiliencia nativa de Spring Framework 7 / Boot 4 (@EnableResilientMethods, @Retryable y
 * @ConcurrencyLimit) conectada en el contexto real de ConfiguracionGemini, sin Docker ni red.
 */
class ResilienciaGeminiTest {

  private static final Instant AHORA = Instant.parse("2026-12-18T12:00:00Z");

  private record ContextoDePrueba(
      AnnotationConfigApplicationContext spring,
      ChatModel chat,
      EmbeddingModel embeddings,
      RegistroLlamadasEnMemoria registro)
      implements AutoCloseable {
    @Override
    public void close() {
      spring.close();
    }
  }

  private ContextoDePrueba abrirContexto(int concurrenciaMaxima) {
    ChatModel chat = mock(ChatModel.class);
    EmbeddingModel embeddings = mock(EmbeddingModel.class);
    RegistroLlamadasEnMemoria registro = new RegistroLlamadasEnMemoria();
    AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext();
    spring.getEnvironment().setActiveProfiles("gemini");
    TestPropertyValues.of(
            "spring.ai.google.genai.api-key=clave-de-prueba",
            "spring.ai.google.genai.embedding.text.model=gemini-embedding-001",
            "resolvo.gemini.modelos=m1",
            "resolvo.gemini.timeout-segundos=5",
            "resolvo.gemini.max-intentos=1",
            "resolvo.gemini.reintento-ms=10",
            "resolvo.gemini.reintento-jitter-ms=0",
            "resolvo.gemini.concurrencia-maxima=" + concurrenciaMaxima)
        .applyTo(spring);
    spring.registerBean(ChatModel.class, () -> chat);
    spring.registerBean(EmbeddingModel.class, () -> embeddings);
    spring.registerBean(RegistroLlamadas.class, () -> registro);
    spring.registerBean(Reloj.class, () -> new RelojManual(AHORA));
    spring.registerBean(ObjectMapper.class, () -> new ObjectMapper());
    spring.register(ConfiguracionGemini.class);
    spring.refresh();
    return new ContextoDePrueba(spring, chat, embeddings, registro);
  }

  @Test
  void reintentaEmbeddingAnteFalloTransitorioYAnotaUnaSolaLlamada() {
    OrganizacionId acme = new OrganizacionId(UUID.randomUUID());
    float[] vector = new float[Embedding.DIMENSION];
    vector[0] = 1f;
    try (ContextoDePrueba ctx = abrirContexto(4)) {
      when(ctx.embeddings().embed("consulta"))
          .thenThrow(new RuntimeException("503 UNAVAILABLE"))
          .thenReturn(vector);
      Embebedor embebedor = ctx.spring().getBean(Embebedor.class);

      Embedding resultado = embebedor.embeber(acme, "consulta");

      assertThat(resultado.valores()[0]).isEqualTo(1f);
      verify(ctx.embeddings(), times(2)).embed("consulta");
      assertThat(ctx.registro().todas())
          .singleElement()
          .satisfies(llamada -> assertThat(llamada.exito()).isTrue());
    }
  }

  @Test
  void noReintentaEmbeddingAnteErrorPermanente() {
    OrganizacionId acme = new OrganizacionId(UUID.randomUUID());
    try (ContextoDePrueba ctx = abrirContexto(4)) {
      when(ctx.embeddings().embed("consulta"))
          .thenThrow(new RuntimeException("403 clave invalida"));
      Embebedor embebedor = ctx.spring().getBean(Embebedor.class);

      assertThatThrownBy(() -> embebedor.embeber(acme, "consulta"))
          .isInstanceOf(IaNoDisponible.class)
          .hasMessage("ia-no-disponible");

      verify(ctx.embeddings(), times(1)).embed("consulta");
      assertThat(ctx.registro().todas())
          .singleElement()
          .satisfies(llamada -> assertThat(llamada.exito()).isFalse());
    }
  }

  @Test
  void limitaConcurrenciaEnLlamadasAGemini() throws Exception {
    try (ContextoDePrueba ctx = abrirContexto(2)) {
      AtomicInteger activas = new AtomicInteger();
      AtomicInteger maximo = new AtomicInteger();
      CountDownLatch dosDentro = new CountDownLatch(2);
      CountDownLatch soltar = new CountDownLatch(1);
      when(ctx.chat().call(any(Prompt.class)))
          .thenAnswer(
              inv -> {
                int ahora = activas.incrementAndGet();
                maximo.accumulateAndGet(ahora, Math::max);
                dosDentro.countDown();
                try {
                  soltar.await(5, TimeUnit.SECONDS);
                } finally {
                  activas.decrementAndGet();
                }
                return new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
              });

      LlamadorGemini llamador = ctx.spring().getBean(LlamadorGemini.class);
      ExecutorService pool = Executors.newFixedThreadPool(4);
      try {
        List<Future<LlamadorGemini.Respuesta>> tareas =
            List.of(
                pool.submit(() -> llamador.llamar(LlamadorGemini.Contexto.SIN_CONTEXTO, "1")),
                pool.submit(() -> llamador.llamar(LlamadorGemini.Contexto.SIN_CONTEXTO, "2")),
                pool.submit(() -> llamador.llamar(LlamadorGemini.Contexto.SIN_CONTEXTO, "3")),
                pool.submit(() -> llamador.llamar(LlamadorGemini.Contexto.SIN_CONTEXTO, "4")));

        assertThat(dosDentro.await(5, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(150);
        assertThat(maximo.get()).isEqualTo(2);

        soltar.countDown();
        for (Future<LlamadorGemini.Respuesta> tarea : tareas) {
          assertThat(tarea.get(5, TimeUnit.SECONDS).texto()).isEqualTo("ok");
        }
        assertThat(maximo.get()).isEqualTo(2);
      } finally {
        soltar.countDown();
        pool.shutdownNow();
      }
    }
  }
}
