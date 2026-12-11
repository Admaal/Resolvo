package com.admaal.resolvo.infrastructure.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.infrastructure.PostgresDePrueba;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@Tag("full")
@SpringBootTest(classes = ResolvoApplication.class)
@AutoConfigureMockMvc
class SaludHttpTest {

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired MockMvc mvc;

  @Test
  void saludResponde200SinToken() throws Exception {
    mvc.perform(get("/api/salud"))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"estado\":\"ok\"}"));
  }

  @Test
  void otraRutaSinTokenSigueDando401() throws Exception {
    mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
  }

  @Test
  void losMetadatosOauthNoSePublican() throws Exception {
    for (String ruta : List.of("", "/api/tickets")) {
      mvc.perform(get("/.well-known/oauth-protected-resource" + ruta))
          .andExpect(status().isUnauthorized());
    }
  }

  @Test
  void unTokenInvalidoNoAnunciaMetadatosOauth() throws Exception {
    mvc.perform(get("/api/tickets").header("Authorization", "Bearer malo"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", containsString("invalid_token")))
        .andExpect(header().string("WWW-Authenticate", not(containsString("well-known"))));
  }
}
