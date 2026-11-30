package com.admaal.resolvo.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.infrastructure.PostgresDePrueba;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Un usuario no da de alta tickets sin freno: cada alta pesa en la base y en el listado. */
@Tag("full")
@SpringBootTest(classes = ResolvoApplication.class, properties = "resolvo.limites.tickets-por-hora=3")
@AutoConfigureMockMvc
class LimiteTicketsHttpTest {

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  private ResultActions abrir(String token, String categoriaId, String asunto) throws Exception {
    return mvc.perform(
        post("/api/tickets")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"categoriaId":"%s","prioridad":"BAJA","asunto":"%s","cuerpo":"Texto"}
                """
                    .formatted(categoriaId, asunto)));
  }

  @Test
  void elAltaQueSuperaElLimiteDeLaHoraDa429ConRetryAfter() throws Exception {
    var organizacion = HttpAyuda.organizacionNueva(mvc, jdbc);
    for (int alta = 1; alta <= 3; alta++) {
      abrir(organizacion.cliente(), organizacion.categoriaId(), "Alta " + alta)
          .andExpect(status().isOk());
    }

    var respuesta =
        abrir(organizacion.cliente(), organizacion.categoriaId(), "Alta 4")
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.error").value("demasiadas-peticiones"))
            .andReturn()
            .getResponse();
    assertThat(Long.parseLong(respuesta.getHeader("Retry-After"))).isBetween(1L, 3600L);

    abrir(organizacion.agente(), organizacion.categoriaId(), "Otra persona").andExpect(status().isOk());
  }

  @Test
  void listarNoGastaElLimiteDeAltas() throws Exception {
    var organizacion = HttpAyuda.organizacionNueva(mvc, jdbc);
    for (int lectura = 0; lectura < 5; lectura++) {
      mvc.perform(get("/api/tickets").header("Authorization", "Bearer " + organizacion.cliente()))
          .andExpect(status().isOk());
    }

    abrir(organizacion.cliente(), organizacion.categoriaId(), "Tras listar").andExpect(status().isOk());
  }
}
