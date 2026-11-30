package com.admaal.resolvo.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.admaal.resolvo.application.AbrirTicketComando;
import com.admaal.resolvo.application.ConsultaTickets;
import com.admaal.resolvo.application.Pagina;
import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.domain.CategoriaId;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.domain.Prioridad;
import com.admaal.resolvo.domain.Rol;
import com.admaal.resolvo.domain.Ticket;
import com.admaal.resolvo.domain.UsuarioId;
import com.admaal.resolvo.infrastructure.persistencia.ComentarioEntity;
import com.admaal.resolvo.infrastructure.persistencia.TicketEntity;
import jakarta.persistence.EntityManagerFactory;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** El listado pagina en la base: no carga la organizacion entera ni los comentarios. */
@Tag("full")
@SpringBootTest(
    classes = ResolvoApplication.class,
    properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ListadoTicketsTest {

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired AplicacionDeResolvo resolvo;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManagerFactory fabrica;

  private OrganizacionId organizacion;
  private CategoriaId categoria;
  private UsuarioId ana;
  private UsuarioId bruno;
  private UsuarioId agente;

  @BeforeEach
  void organizacionNueva() {
    organizacion = new OrganizacionId(UUID.randomUUID());
    categoria = new CategoriaId(UUID.randomUUID());
    ana = new UsuarioId(UUID.randomUUID());
    bruno = new UsuarioId(UUID.randomUUID());
    agente = new UsuarioId(UUID.randomUUID());
    jdbc.update("insert into organizacion (id, nombre) values (?, 'Listado')", organizacion.valor());
    jdbc.update(
        "insert into categoria (id, organizacion_id, nombre) values (?, ?, 'Incidencia')",
        categoria.valor(),
        organizacion.valor());
    jdbc.update(
        "insert into secuencia_ticket (organizacion_id, ultimo) values (?, 0)", organizacion.valor());
    Object[][] usuarios = {{ana, "CLIENTE"}, {bruno, "CLIENTE"}, {agente, "AGENTE"}};
    for (Object[] fila : usuarios) {
      UsuarioId id = (UsuarioId) fila[0];
      jdbc.update(
          """
          insert into usuario (id, organizacion_id, email, rol, hash_contrasena)
          values (?, ?, ?, ?, 'x')
          """,
          id.valor(),
          organizacion.valor(),
          id.valor() + "@listado.test",
          fila[1]);
    }
  }

  private Ticket abrir(UsuarioId autor, String asunto) {
    Ticket ticket =
        resolvo.abrir(
            new AbrirTicketComando(
                organizacion, autor, Rol.CLIENTE, categoria, Prioridad.BAJA, asunto, "Cuerpo"));
    resolvo.comentar(organizacion, ticket.id(), autor, Rol.CLIENTE, "Un comentario", false);
    return ticket;
  }

  private Pagina<Ticket> listar(UsuarioId quien, Rol rol, int pagina, int tamano) {
    return resolvo.listar(
        new ConsultaTickets(organizacion, quien, rol, null, null, null, pagina, tamano));
  }

  @Test
  void unaPaginaSoloCargaSusTicketsYNingunComentario() {
    for (int i = 1; i <= 5; i++) {
      abrir(ana, "Ticket " + i);
    }
    Statistics estadisticas = fabrica.unwrap(SessionFactory.class).getStatistics();
    estadisticas.clear();

    Pagina<Ticket> pagina = listar(agente, Rol.AGENTE, 0, 2);

    assertThat(pagina.elementos()).hasSize(2);
    assertThat(pagina.total()).isEqualTo(5);
    assertThat(estadisticas.getEntityStatistics(TicketEntity.class.getName()).getLoadCount())
        .isEqualTo(2);
    assertThat(estadisticas.getEntityStatistics(ComentarioEntity.class.getName()).getLoadCount())
        .isZero();
  }

  @Test
  void unClienteSoloPaginaSusTicketsYElTotalNoCuentaLosAjenos() {
    Ticket deAna = abrir(ana, "De Ana");
    abrir(bruno, "De Bruno 1");
    abrir(bruno, "De Bruno 2");

    Pagina<Ticket> paraAna = listar(ana, Rol.CLIENTE, 0, 20);
    Pagina<Ticket> paraElAgente = listar(agente, Rol.AGENTE, 0, 20);

    assertThat(paraAna.elementos()).extracting(Ticket::id).containsExactly(deAna.id());
    assertThat(paraAna.total()).isEqualTo(1);
    assertThat(paraElAgente.total()).isEqualTo(3);
  }

  @Test
  void ordenaDelMasRecienteAlMasAntiguo() {
    abrir(ana, "Primero");
    abrir(ana, "Segundo");
    abrir(ana, "Tercero");

    assertThat(listar(agente, Rol.AGENTE, 0, 20).elementos())
        .extracting(Ticket::asunto)
        .containsExactly("Tercero", "Segundo", "Primero");
  }
}
