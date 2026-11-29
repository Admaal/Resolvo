package com.admaal.resolvo.infrastructure.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.admaal.resolvo.application.IaNoDisponible;
import com.admaal.resolvo.application.soporte.RegistroLlamadasEnMemoria;
import com.admaal.resolvo.application.soporte.RelojManual;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.LlamadaIa;
import com.admaal.resolvo.domain.OrganizacionId;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

class EmbebedorSpringAiTest {

  private final EmbeddingModel modelo = mock(EmbeddingModel.class);
  private static final Instant AHORA = Instant.parse("2026-11-29T10:00:00Z");
  private final RegistroLlamadasEnMemoria registro = new RegistroLlamadasEnMemoria();
  private final EmbebedorSpringAi embebedor =
      new EmbebedorSpringAi(modelo, "gemini-embedding-001", registro, new RelojManual(AHORA));
  private final OrganizacionId acme = new OrganizacionId(UUID.randomUUID());

  @Test
  void cadaEmbeddingQuedaAnotadoComoLlamadaDeLaOrganizacionConTokensEstimados() {
    when(modelo.embed("doce letras")).thenReturn(new float[Embedding.DIMENSION]);

    embebedor.embeber(acme, "doce letras");

    assertThat(registro.todas())
        .singleElement()
        .satisfies(
            llamada -> {
              assertThat(llamada.organizacionId()).isEqualTo(acme);
              assertThat(llamada.operacion()).isEqualTo(LlamadaIa.EMBEBER);
              assertThat(llamada.modelo()).isEqualTo("gemini-embedding-001");
              // Gemini no devuelve tokens de embeddings: se estiman a uno por cada cuatro caracteres.
              assertThat(llamada.tokensEntrada()).isEqualTo(3);
              assertThat(llamada.tokensSalida()).isZero();
              assertThat(llamada.exito()).isTrue();
              assertThat(llamada.ocurridaEn()).isEqualTo(AHORA);
            });
  }

  @Test
  void unEmbeddingQueFallaQuedaAnotadoComoFallo() {
    when(modelo.embed("hola")).thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(() -> embebedor.embeber(acme, "hola")).isInstanceOf(IaNoDisponible.class);

    assertThat(registro.todas())
        .singleElement()
        .satisfies(
            llamada -> {
              assertThat(llamada.exito()).isFalse();
              assertThat(llamada.tokensEntrada()).isZero();
              assertThat(llamada.organizacionId()).isEqualTo(acme);
            });
  }

  @Test
  void devuelveElEmbeddingDelModelo() {
    float[] vector = new float[Embedding.DIMENSION];
    vector[3] = 0.5f;
    when(modelo.embed("hola")).thenReturn(vector);

    Embedding resultado = embebedor.embeber("hola");

    assertThat(resultado.valores()[3]).isEqualTo(0.5f);
    assertThat(embebedor.modelo()).isEqualTo("gemini-embedding-001");
  }

  @Test
  void unaDimensionDistintaDe768EsUnFalloDelProveedor() {
    when(modelo.embed("hola")).thenReturn(new float[3072]);

    assertThatThrownBy(() -> embebedor.embeber("hola"))
        .isInstanceOf(IaNoDisponible.class)
        .hasMessage("ia-no-disponible");
  }

  @Test
  void unaCuotaAgotadaSeDistingueDeUnFallo() {
    when(modelo.embed("hola")).thenThrow(new RuntimeException("Error 429: quota exceeded"));

    assertThatThrownBy(() -> embebedor.embeber("hola"))
        .isInstanceOf(IaNoDisponible.class)
        .hasMessage("ia-cuota-agotada");
  }

  @Test
  void cualquierOtroErrorEsNoDisponible() {
    when(modelo.embed("hola")).thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(() -> embebedor.embeber("hola"))
        .isInstanceOf(IaNoDisponible.class)
        .hasMessage("ia-no-disponible");
  }

  @Test
  void loQueSeEmbebeVaEnmascarado() {
    when(modelo.embed("Escribe a [EMAIL] o llama al [TELEFONO]")).thenReturn(new float[Embedding.DIMENSION]);

    embebedor.embeber("Escribe a ana@cliente.example o llama al 612 345 678");

    org.mockito.Mockito.verify(modelo).embed("Escribe a [EMAIL] o llama al [TELEFONO]");
    org.mockito.Mockito.verify(modelo, org.mockito.Mockito.never())
        .embed("Escribe a ana@cliente.example o llama al 612 345 678");
  }
}
