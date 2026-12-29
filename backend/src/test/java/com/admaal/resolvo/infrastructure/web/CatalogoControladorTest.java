package com.admaal.resolvo.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Prohibido;
import com.admaal.resolvo.domain.Rol;
import com.admaal.resolvo.infrastructure.AplicacionDeResolvo;
import com.admaal.resolvo.infrastructure.persistencia.UsuarioEntity;
import com.admaal.resolvo.infrastructure.persistencia.UsuarioJpa;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

class CatalogoControladorTest {

  private final UUID org = UUID.randomUUID();
  private final UsuarioJpa usuarioJpa = mock(UsuarioJpa.class);
  private final AplicacionDeResolvo aplicacion =
      new AplicacionDeResolvo(
          null, null, null, null, null, null, null, null, null, usuarioJpa, null);
  private final CatalogoControlador controlador = new CatalogoControlador(aplicacion);

  @AfterEach
  void limpiarContexto() {
    SecurityContextHolder.clearContext();
  }

  private void autenticarComo(Rol rol) {
    Jwt jwt =
        Jwt.withTokenValue("t")
            .header("alg", "HS256")
            .subject(UUID.randomUUID().toString())
            .claim("organizacionId", org.toString())
            .claim("rol", rol.name())
            .build();
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(jwt, null));
  }

  @Test
  void unClienteNoPuedeListarLosUsuariosDeLaOrganizacion() {
    autenticarComo(Rol.CLIENTE);

    assertThatThrownBy(controlador::usuarios).isInstanceOf(Prohibido.class);
    verifyNoInteractions(usuarioJpa);
  }

  @Test
  void unAgenteYUnAdminVenLosUsuariosDeSuOrganizacion() {
    UsuarioEntity agente = new UsuarioEntity();
    agente.setId(UUID.randomUUID());
    agente.setOrganizacionId(org);
    agente.setEmail("agente@acme.test");
    agente.setRol(Rol.AGENTE);
    agente.setHashContrasena("$2a$10$hash");
    when(usuarioJpa.findByOrganizacionId(org)).thenReturn(List.of(agente));

    autenticarComo(Rol.AGENTE);
    assertThat(controlador.usuarios())
        .singleElement()
        .satisfies(
            u -> {
              assertThat(u.email()).isEqualTo("agente@acme.test");
              assertThat(u.rol()).isEqualTo("AGENTE");
            });

    autenticarComo(Rol.ADMIN);
    assertThat(controlador.usuarios()).hasSize(1);
    assertThat(aplicacion.usuariosDe(new OrganizacionId(org), Rol.ADMIN)).hasSize(1);
  }
}
