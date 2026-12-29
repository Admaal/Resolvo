package com.admaal.resolvo.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.admaal.resolvo.domain.CategoriaId;
import com.admaal.resolvo.domain.ComentarioId;
import com.admaal.resolvo.domain.EstadoTicket;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Prioridad;
import com.admaal.resolvo.domain.Rol;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.TicketId;
import com.admaal.resolvo.domain.UsuarioId;
import com.admaal.resolvo.infrastructure.AplicacionDeResolvo;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

class TicketControladorTest {

  private final UUID org = UUID.randomUUID();
  private final UUID actor = UUID.randomUUID();
  private final AplicacionDeResolvo aplicacion = mock(AplicacionDeResolvo.class);
  private final TicketControlador controlador = new TicketControlador(aplicacion);

  @AfterEach
  void limpiarContexto() {
    SecurityContextHolder.clearContext();
  }

  private void autenticarComo(Rol rol) {
    Jwt jwt =
        Jwt.withTokenValue("t")
            .header("alg", "HS256")
            .subject(actor.toString())
            .claim("organizacionId", org.toString())
            .claim("rol", rol.name())
            .build();
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(jwt, null));
  }

  private Ticket ticketConComentarios() {
    Instant ahora = Instant.parse("2026-12-29T10:00:00Z");
    Ticket ticket =
        Ticket.abrir(
            TicketId.nuevo(),
            new OrganizacionId(org),
            new UsuarioId(actor),
            new CategoriaId(UUID.randomUUID()),
            Prioridad.ALTA,
            "RS-1",
            "Fallo de acceso",
            "Detalle",
            ahora,
            ahora.plusSeconds(3600));
    ticket.comentar(
        ComentarioId.nuevo(), new UsuarioId(actor), Rol.AGENTE, "comentario publico", false, ahora);
    ticket.comentar(
        ComentarioId.nuevo(), new UsuarioId(actor), Rol.AGENTE, "nota interna", true, ahora);
    return ticket;
  }

  @Test
  void asignarDevuelveLosComentariosVisiblesDelTicket() {
    autenticarComo(Rol.AGENTE);
    Ticket ticket = ticketConComentarios();
    UUID asignado = UUID.randomUUID();
    when(aplicacion.asignar(any(), any(), any(), any(), any())).thenReturn(ticket);

    TicketControlador.TicketRespuesta respuesta =
        controlador.asignar(ticket.id().valor(), new TicketControlador.Asignacion(asignado));

    assertThat(respuesta.comentarios()).hasSize(2);
    assertThat(respuesta.comentarios().get(0).cuerpo()).isEqualTo("comentario publico");
  }

  @Test
  void detalleYTransicionNoHacenUnaSegundaConsultaDeComentarios() {
    autenticarComo(Rol.CLIENTE);
    Ticket ticket = ticketConComentarios();
    when(aplicacion.consultar(any(), any(), any(), any())).thenReturn(ticket);
    when(aplicacion.transicionar(any(), any(), any(), any(), any())).thenReturn(ticket);

    TicketControlador.TicketRespuesta detalle = controlador.detalle(ticket.id().valor().toString());
    TicketControlador.TicketRespuesta transicion =
        controlador.transicionar(
            ticket.id().valor(), new TicketControlador.Transicion(EstadoTicket.PENDIENTE));

    assertThat(detalle.comentarios()).singleElement().extracting("cuerpo").isEqualTo("comentario publico");
    assertThat(transicion.comentarios()).hasSize(1);
    verify(aplicacion, never()).comentarios(any(), any(), any(), any());
  }
}
