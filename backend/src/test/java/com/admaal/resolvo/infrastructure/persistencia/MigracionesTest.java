package com.admaal.resolvo.infrastructure.persistencia;

import static org.assertj.core.api.Assertions.assertThat;

import com.admaal.resolvo.bootstrap.ResolvoApplication;
import com.admaal.resolvo.infrastructure.PostgresDePrueba;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@Tag("full")
@SpringBootTest(classes = ResolvoApplication.class)
class MigracionesTest {

  @DynamicPropertySource
  static void postgres(DynamicPropertyRegistry registro) {
    PostgresDePrueba.registrar(registro);
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired org.springframework.transaction.PlatformTransactionManager transacciones;

  @Test
  void laV10QuitaLasColumnasDelBloqueoDeCuenta() {
    List<String> columnas =
        jdbc.queryForList(
            "select column_name from information_schema.columns where table_name = 'usuario'",
            String.class);

    assertThat(columnas).contains("email", "hash_contrasena");
    assertThat(columnas).doesNotContain("fallos_seguidos", "bloqueado_hasta");
  }

  @Test
  void laV15ExigeCaducidadEnCadaBonoDeRefresco() {
    var columna =
        jdbc.queryForMap(
            "select is_nullable, column_default from information_schema.columns"
                + " where table_name = 'bono_refresh' and column_name = 'caduca_en'");

    assertThat(columna.get("is_nullable")).isEqualTo("NO");
    assertThat(columna.get("column_default")).isNull();
  }

  @Test
  void laV14SiembraUnTicketResueltoCuyaRespuestaSoloEstaEnSuComentario() {
    String estado =
        jdbc.queryForObject(
            "select estado from ticket where id = '44444444-4444-4444-4444-444444444447'", String.class);
    String respuesta =
        jdbc.queryForObject(
            "select cuerpo from comentario where ticket_id = '44444444-4444-4444-4444-444444444447'"
                + " and not interno and semilla",
            String.class);
    Integer articulosConLaRespuesta =
        jdbc.queryForObject(
            "select count(*) from articulo where cuerpo ilike '%Slack%'", Integer.class);
    Integer ultimo =
        jdbc.queryForObject(
            "select ultimo from secuencia_ticket where organizacion_id = '11111111-1111-1111-1111-111111111111'",
            Integer.class);

    assertThat(estado).isEqualTo("RESUELTO");
    assertThat(respuesta).contains("Reautorizar");
    assertThat(articulosConLaRespuesta).isZero();
    assertThat(ultimo).isGreaterThanOrEqualTo(7);
  }

  @Test
  void laV14DiceEnElArticuloDeExportarQueElCsvSeAbreEnExcel() {
    String cuerpo =
        jdbc.queryForObject(
            "select cuerpo from articulo where id = '66666666-6666-6666-6666-666666666663'", String.class);

    assertThat(cuerpo).contains("Excel").contains("10.000 filas");
  }

  @Test
  void laV16AnadeColumnaTsvectorEIndiceGinYSePuedeRevertir() {
    var columna =
        jdbc.queryForMap(
            "select data_type, is_generated from information_schema.columns"
                + " where table_name = 'fragmento' and column_name = 'busqueda'");
    String indice =
        jdbc.queryForObject(
            "select indexdef from pg_indexes where tablename = 'fragmento' and indexname = 'fragmento_busqueda_idx'",
            String.class);

    assertThat(columna.get("data_type")).isEqualTo("tsvector");
    assertThat(columna.get("is_generated")).isEqualTo("ALWAYS");
    assertThat(indice).containsIgnoringCase("using gin");

    new org.springframework.transaction.support.TransactionTemplate(transacciones)
        .executeWithoutResult(
            estado -> {
              jdbc.execute("drop index fragmento_busqueda_idx");
              jdbc.execute("alter table fragmento drop column busqueda");
              Integer restantes =
                  jdbc.queryForObject(
                      "select count(*) from information_schema.columns"
                          + " where table_name = 'fragmento' and column_name = 'busqueda'",
                      Integer.class);
              assertThat(restantes).isZero();
              estado.setRollbackOnly();
            });
  }
}
