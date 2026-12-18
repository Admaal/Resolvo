package com.admaal.resolvo.infrastructure.persistencia;

import org.springframework.dao.DataAccessException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.ArrayList;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;

import com.admaal.resolvo.application.FragmentoIndexado;
import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.Fragmento;
import com.admaal.resolvo.domain.FragmentoId;
import com.admaal.resolvo.domain.FuenteConocimiento;
import com.admaal.resolvo.domain.OrganizacionId;
import com.admaal.resolvo.infrastructure.PostgresDePrueba;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@Tag("full")
@SpringBootTest(classes = ResolvoApplication.class)
class BaseConocimientoPgvectorTest {

  private static final OrganizacionId ACME =
      new OrganizacionId(UUID.fromString("11111111-1111-1111-1111-111111111111"));

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired BaseConocimientoPgvector base;
  @Autowired JdbcTemplate jdbc;
  @Autowired org.springframework.transaction.PlatformTransactionManager transacciones;

  @BeforeEach
  @AfterEach
  void limpiar() {
    jdbc.update("delete from fragmento");
  }

  private OrganizacionId otraOrganizacion() {
    UUID id = UUID.randomUUID();
    jdbc.update("insert into organizacion (id, nombre) values (?, 'Otra')", id);
    return new OrganizacionId(id);
  }

  /** Vector unitario sobre un eje, con una pizca de otro eje para controlar la distancia. */
  private static Embedding eje(int principal, int secundario, float peso) {
    float[] valores = new float[Embedding.DIMENSION];
    valores[principal] = 1f;
    valores[secundario] += peso;
    return new Embedding(valores);
  }

  private FragmentoIndexado indexado(
      OrganizacionId org, UUID fuenteId, String titulo, Embedding embedding) {
    return new FragmentoIndexado(
        new Fragmento(
            FragmentoId.nuevo(), org, FuenteConocimiento.ARTICULO, fuenteId, titulo, "texto " + titulo),
        embedding);
  }

  private UUID guardar(OrganizacionId org, String titulo, Embedding embedding) {
    return guardar(org, titulo, "texto " + titulo, embedding);
  }

  private UUID guardar(OrganizacionId org, String titulo, String texto, Embedding embedding) {
    UUID fuente = UUID.randomUUID();
    base.reemplazar(
        org,
        FuenteConocimiento.ARTICULO,
        fuente,
        "hash-" + titulo,
        "m",
        List.of(
            new FragmentoIndexado(
                new Fragmento(
                    FragmentoId.nuevo(), org, FuenteConocimiento.ARTICULO, fuente, titulo, texto),
                embedding)));
    return fuente;
  }

  @Test
  void buscaPorCosenoYFiltraOrganizacion() {
    OrganizacionId otra = otraOrganizacion();
    guardar(ACME, "cercano", eje(0, 5, 0.1f));
    guardar(ACME, "lejano", eje(1, 5, 0.1f));
    guardar(otra, "ajeno-identico", eje(0, 5, 0.1f));

    List<Fragmento> resultado = base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID());

    assertThat(resultado).extracting(Fragmento::titulo).containsExactly("cercano", "lejano");
    assertThat(resultado).allSatisfy(f -> assertThat(f.organizacionId()).isEqualTo(ACME));
  }

  @Test
  void descartaFragmentosMasLejanosQueElUmbral() {
    guardar(ACME, "cercano", eje(0, 5, 0.1f));
    guardar(ACME, "lejano", eje(1, 5, 0.1f));

    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID(), 0.5))
        .extracting(Fragmento::titulo)
        .containsExactly("cercano");
    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID(), 1.5))
        .extracting(Fragmento::titulo)
        .containsExactly("cercano", "lejano");
    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID(), 0.0001)).isEmpty();
  }

  @Test
  void elUmbralNoSeSaltaElFiltroDeOrganizacion() {
    OrganizacionId otra = otraOrganizacion();
    guardar(otra, "ajeno-identico", eje(0, 5, 0f));

    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID(), 2.0)).isEmpty();
  }

  @Test
  void devuelveElFragmentoCompletoConSusIds() {
    UUID fuente = guardar(ACME, "uno", eje(0, 5, 0f));

    Fragmento encontrado = base.buscar(ACME, eje(0, 5, 0f), 1, UUID.randomUUID()).get(0);

    assertThat(encontrado.fuente()).isEqualTo(FuenteConocimiento.ARTICULO);
    assertThat(encontrado.fuenteId()).isEqualTo(fuente);
    assertThat(encontrado.titulo()).isEqualTo("uno");
    assertThat(encontrado.texto()).isEqualTo("texto uno");
  }

  @Test
  void excluyeLaFuenteIndicada() {
    UUID excluida = guardar(ACME, "excluida", eje(0, 5, 0f));
    guardar(ACME, "otra", eje(1, 5, 0f));

    List<Fragmento> resultado = base.buscar(ACME, eje(0, 5, 0f), 5, excluida);

    assertThat(resultado).extracting(Fragmento::titulo).containsExactly("otra");
  }

  @Test
  void respetaElLimiteK() {
    guardar(ACME, "a", eje(0, 5, 0f));
    guardar(ACME, "b", eje(0, 5, 0.1f));
    guardar(ACME, "c", eje(0, 5, 0.2f));

    assertThat(base.buscar(ACME, eje(0, 5, 0f), 2, UUID.randomUUID()))
        .extracting(Fragmento::titulo)
        .containsExactly("a", "b");
  }

  @Test
  void reemplazarSustituyeLosFragmentosDeLaFuente() {
    UUID fuente = UUID.randomUUID();
    base.reemplazar(
        ACME,
        FuenteConocimiento.ARTICULO,
        fuente,
        "h1",
        "m",
        List.of(
            indexado(ACME, fuente, "a", eje(0, 5, 0f)), indexado(ACME, fuente, "b", eje(1, 5, 0f))));

    base.reemplazar(
        ACME,
        FuenteConocimiento.ARTICULO,
        fuente,
        "h2",
        "m",
        List.of(indexado(ACME, fuente, "nuevo", eje(2, 5, 0f))));

    assertThat(base.buscar(ACME, eje(2, 5, 0f), 10, UUID.randomUUID()))
        .extracting(Fragmento::titulo)
        .containsExactly("nuevo");
  }

  @Test
  void estaIndexadaDistingueHashModeloYFuente() {
    UUID fuente = guardar(ACME, "x", eje(0, 5, 0f));

    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, fuente, "hash-x", "m")).isTrue();
    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, fuente, "otro-hash", "m")).isFalse();
    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, fuente, "hash-x", "otro-modelo"))
        .isFalse();
    assertThat(base.estaIndexada(ACME, FuenteConocimiento.TICKET, fuente, "hash-x", "m")).isFalse();
    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, UUID.randomUUID(), "hash-x", "m"))
        .isFalse();
  }

  @Test
  void reemplazarNoTocaLosFragmentosDeOtraOrganizacionConLaMismaFuente() {
    OrganizacionId otra = otraOrganizacion();
    UUID fuente = UUID.randomUUID();
    base.reemplazar(
        ACME,
        FuenteConocimiento.ARTICULO,
        fuente,
        "h",
        "m",
        List.of(indexado(ACME, fuente, "de-acme", eje(0, 5, 0f))));

    base.reemplazar(otra, FuenteConocimiento.ARTICULO, fuente, "h", "m", List.of());

    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID()))
        .extracting(Fragmento::titulo)
        .containsExactly("de-acme");
  }

  private UUID guardarTicket(OrganizacionId org, UUID ticket) {
    base.reemplazar(
        org,
        FuenteConocimiento.TICKET,
        ticket,
        "h",
        "m",
        List.of(
            new FragmentoIndexado(
                new Fragmento(
                    FragmentoId.nuevo(), org, FuenteConocimiento.TICKET, ticket, "t", "texto"),
                eje(0, 5, 0f))));
    return ticket;
  }

  private int fragmentosDe(UUID fuente) {
    return jdbc.queryForObject(
        "select count(*) from fragmento where fuente_id = ?", Integer.class, fuente);
  }

  @Test
  void borrarQuitaLosFragmentosDeLaFuenteDeSuOrganizacionYNoLosDeOtrasFuentes() {
    OrganizacionId otra = otraOrganizacion();
    UUID ticket = guardarTicket(ACME, UUID.randomUUID());
    UUID otroTicket = guardarTicket(ACME, UUID.randomUUID());
    UUID ajeno = guardarTicket(otra, UUID.randomUUID());

    base.borrar(ACME, FuenteConocimiento.TICKET, ticket);

    assertThat(fragmentosDe(ticket)).isZero();
    assertThat(fragmentosDe(otroTicket)).isEqualTo(1);
    assertThat(fragmentosDe(ajeno)).isEqualTo(1);
  }

  @Test
  void borrarConLaOrganizacionAjenaNoTocaNada() {
    OrganizacionId otra = otraOrganizacion();
    UUID ticket = guardarTicket(ACME, UUID.randomUUID());

    base.borrar(otra, FuenteConocimiento.TICKET, ticket);

    assertThat(fragmentosDe(ticket)).isEqualTo(1);
  }

  @Test
  void borrarEsperaAlCerrojoDeLaFuenteQueTieneUnIndexadoEnCurso() throws Exception {
    UUID ticket = guardarTicket(ACME, UUID.randomUUID());
    java.util.concurrent.CountDownLatch cerrojoTomado = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch soltar = new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      var indexadoEnCurso =
          pool.submit(
              () ->
                  new org.springframework.transaction.support.TransactionTemplate(transacciones)
                      .executeWithoutResult(
                          estado -> {
                            jdbc.queryForList(
                                "select pg_advisory_xact_lock(hashtextextended(?, 0))",
                                "TICKET:" + ticket);
                            cerrojoTomado.countDown();
                            try {
                              soltar.await();
                            } catch (InterruptedException e) {
                              Thread.currentThread().interrupt();
                            }
                          }));
      assertThat(cerrojoTomado.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

      var borrado = pool.submit(() -> base.borrar(ACME, FuenteConocimiento.TICKET, ticket));
      Thread.sleep(700);

      assertThat(borrado.isDone()).as("borrar tiene que esperar al cerrojo").isFalse();
      assertThat(fragmentosDe(ticket)).isEqualTo(1);

      soltar.countDown();
      indexadoEnCurso.get(10, java.util.concurrent.TimeUnit.SECONDS);
      borrado.get(10, java.util.concurrent.TimeUnit.SECONDS);
      assertThat(fragmentosDe(ticket)).isZero();
    } finally {
      soltar.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void borrarUnTicketNoQuitaUnArticuloQueTengaOtroTipo() {
    UUID articulo = guardar(ACME, "articulo", eje(0, 5, 0f));

    base.borrar(ACME, FuenteConocimiento.TICKET, articulo);

    assertThat(fragmentosDe(articulo)).isEqualTo(1);
  }

  @Test
  void borrarUnaFuenteSinFragmentosNoHaceNada() {
    base.borrar(ACME, FuenteConocimiento.TICKET, UUID.randomUUID());

    assertThat(jdbc.queryForObject("select count(*) from fragmento", Integer.class)).isZero();
  }

  @Test
  void estaIndexadaFiltraPorOrganizacion() {
    UUID fuente = guardar(ACME, "x", eje(0, 5, 0f));

    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, fuente, "hash-x", "m")).isTrue();
    assertThat(
            base.estaIndexada(
                otraOrganizacion(), FuenteConocimiento.ARTICULO, fuente, "hash-x", "m"))
        .isFalse();
  }

  @Test
  void unaFallaAMitadDeReemplazarDejaLaFuenteComoEstaba() {
    UUID fuente = UUID.randomUUID();
    base.reemplazar(
        ACME,
        FuenteConocimiento.ARTICULO,
        fuente,
        "h1",
        "m",
        List.of(indexado(ACME, fuente, "original", eje(0, 5, 0f))));
    FragmentoIndexado roto = indexado(ACME, fuente, "t".repeat(300), eje(1, 5, 0f));

    assertThatThrownBy(
            () ->
                base.reemplazar(
                    ACME,
                    FuenteConocimiento.ARTICULO,
                    fuente,
                    "h2",
                    "m",
                    List.of(indexado(ACME, fuente, "nuevo", eje(2, 5, 0f)), roto)))
        .isInstanceOf(DataAccessException.class);

    assertThat(base.estaIndexada(ACME, FuenteConocimiento.ARTICULO, fuente, "h1", "m")).isTrue();
    assertThat(base.buscar(ACME, eje(0, 5, 0f), 5, UUID.randomUUID()))
        .extracting(Fragmento::titulo)
        .containsExactly("original");
  }

  @Test
  void dosReemplazosConcurrentesDeLaMismaFuenteNoFallanNiMezclanFragmentos() throws Exception {
    UUID fuente = UUID.randomUUID();
    ExecutorService hilos = Executors.newFixedThreadPool(2);
    CountDownLatch salida = new CountDownLatch(1);
    try {
      List<Future<?>> trabajos = new ArrayList<>();
      for (int hilo = 0; hilo < 2; hilo++) {
        int tamano = hilo + 2;
        trabajos.add(
            hilos.submit(
                () -> {
                  salida.await();
                  for (int vuelta = 0; vuelta < 15; vuelta++) {
                    List<FragmentoIndexado> lista = new ArrayList<>();
                    for (int i = 0; i < tamano; i++) {
                      lista.add(indexado(ACME, fuente, "h" + tamano + "-" + i, eje(i, 5, 0f)));
                    }
                    base.reemplazar(
                        ACME, FuenteConocimiento.ARTICULO, fuente, "hash" + tamano, "m", lista);
                  }
                  return null;
                }));
      }
      salida.countDown();
      for (Future<?> trabajo : trabajos) {
        trabajo.get(60, TimeUnit.SECONDS);
      }
    } finally {
      hilos.shutdownNow();
    }

    List<String> titulos =
        jdbc.queryForList(
            "select titulo from fragmento where fuente_id = ? order by orden", String.class, fuente);
    assertThat(titulos)
        .as("la fuente debe quedar con exactamente una de las dos listas, nunca mezclada")
        .isIn(List.of("h2-0", "h2-1"), List.of("h3-0", "h3-1", "h3-2"));
  }

  @Test
  void buscaEnSuOrganizacionAunqueOtraTengaMuchosVectoresMasCercanos() {
    OrganizacionId otra = otraOrganizacion();
    generar(otra, 'B', 2500);
    generar(ACME, 'A', 2500);
    jdbc.execute("analyze fragmento");
    float[] consulta = new float[Embedding.DIMENSION];
    for (int i = 0; i < 384; i++) {
      consulta[i] = 1f;
    }

    List<Fragmento> resultado = base.buscar(ACME, new Embedding(consulta), 5, UUID.randomUUID());

    assertThat(resultado).hasSize(5);
    assertThat(resultado).allSatisfy(f -> assertThat(f.organizacionId()).isEqualTo(ACME));
  }

  @Test
  void busquedaHibridaPromueveCoincidenciaLexicaConRrf() {
    guardar(ACME, "Guia general de facturas", "Informacion general del modulo contable.", eje(0, 5, 0.05f));
    guardar(
        ACME,
        "Corregir NIF en factura",
        "Para rectificar un NIF incorrecto abre la seccion de facturacion.",
        eje(0, 5, 0.25f));

    List<Fragmento> resultado =
        base.buscar(
            ACME,
            eje(0, 5, 0f),
            "Factura con NIF incorrecto en el borrador",
            5,
            UUID.randomUUID(),
            0.5);

    assertThat(resultado)
        .extracting(Fragmento::titulo)
        .containsExactly("Corregir NIF en factura", "Guia general de facturas");
  }

  @Test
  void busquedaHibridaRescataCoincidenciaExactaSobreElUmbralVectorial() {
    guardar(
        ACME,
        "Error ERR-4092 al exportar CSV",
        "El codigo ERR-4092 aparece cuando el informe CSV supera el limite.",
        eje(1, 5, 0f));

    List<Fragmento> resultado =
        base.buscar(ACME, eje(0, 5, 0f), "ERR-4092 CSV", 5, UUID.randomUUID(), 0.29);

    assertThat(resultado)
        .extracting(Fragmento::titulo)
        .containsExactly("Error ERR-4092 al exportar CSV");
  }

  @Test
  void busquedaHibridaSigueAbsteniendoseSinCoincidenciaSemanticaNiLexica() {
    guardar(
        ACME,
        "Anadir usuarios a tu equipo",
        "Un administrador puede invitar a nuevos agentes desde el panel.",
        eje(1, 5, 0f));

    List<Fragmento> resultado =
        base.buscar(
            ACME,
            eje(0, 5, 0f),
            "Cuanto cuesta el plan anual para 200 agentes",
            5,
            UUID.randomUUID(),
            0.29);

    assertThat(resultado).isEmpty();
  }

  @Test
  void busquedaHibridaNoFiltraFragmentosDeOtraOrganizacion() {
    OrganizacionId otra = otraOrganizacion();
    guardar(
        otra,
        "Error ERR-4092 al exportar CSV",
        "Secreto de otra organizacion con ERR-4092 y CSV.",
        eje(0, 5, 0f));

    List<Fragmento> resultado =
        base.buscar(ACME, eje(0, 5, 0f), "ERR-4092 CSV", 5, UUID.randomUUID(), 2.0);

    assertThat(resultado).isEmpty();
  }

  @Test
  void busquedaHibridaToleraConsultasSoloConSignosOStopwords() {
    guardar(ACME, "Restablecer contrasena", "Enlace de recuperacion.", eje(0, 5, 0.05f));

    List<Fragmento> resultado =
        base.buscar(ACME, eje(0, 5, 0f), "??? de la el y", 5, UUID.randomUUID(), 0.5);

    assertThat(resultado).extracting(Fragmento::titulo).containsExactly("Restablecer contrasena");
  }

  /** 'A' puebla las dimensiones altas y 'B' las bajas: son casi ortogonales entre si. */
  private void generar(OrganizacionId org, char grupo, int filas) {
    jdbc.update(
        """
        insert into fragmento
          (id, organizacion_id, fuente, fuente_id, hash_fuente, modelo, orden, titulo, texto, embedding)
        select gen_random_uuid(), ?::uuid, 'ARTICULO', gen_random_uuid(), 'h', 'm', 0, 'masivo', 'x',
               (select ('[' || string_agg(
                          case when (?::text = 'B' and d <= 384) or (?::text = 'A' and d > 384)
                               then random()::text else '0' end, ',') || ']')::vector
                from generate_series(1, 768) d where n > 0)
        from generate_series(1, ?) n
        """,
        org.valor().toString(),
        String.valueOf(grupo),
        String.valueOf(grupo),
        filas);
  }
}
