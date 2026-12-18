package com.admaal.resolvo.infrastructure.persistencia;

import com.admaal.resolvo.application.BaseConocimiento;
import com.admaal.resolvo.application.FragmentoIndexado;
import com.admaal.resolvo.domain.Embedding;
import com.admaal.resolvo.domain.Fragmento;
import com.admaal.resolvo.domain.FragmentoId;
import com.admaal.resolvo.domain.FuenteConocimiento;
import com.admaal.resolvo.domain.OrganizacionId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Busqueda vectorial con JdbcTemplate y no con PgVectorStore: el filtro por organizacion es una
 * columna con indice, no un metadato JSON, y no puede olvidarse en una consulta.
 */
@Repository
public class BaseConocimientoPgvector implements BaseConocimiento {

  private final JdbcTemplate jdbc;

  public BaseConocimientoPgvector(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean estaIndexada(
      OrganizacionId organizacionId,
      FuenteConocimiento fuente,
      UUID fuenteId,
      String hashFuente,
      String modelo) {
    Integer filas =
        jdbc.queryForObject(
            """
            select count(*) from (
              select 1 from fragmento
              where organizacion_id = ? and fuente = ? and fuente_id = ?
                and hash_fuente = ? and modelo = ?
              limit 1) existente
            """,
            Integer.class,
            organizacionId.valor(),
            fuente.name(),
            fuenteId,
            hashFuente,
            modelo);
    return filas != null && filas > 0;
  }

  /**
   * Borra e inserta en una sola transaccion: una caida a mitad no deja la fuente incompleta. El
   * cerrojo por fuente serializa dos indexados simultaneos (arranque y reindexado manual).
   */
  @Override
  @Transactional
  public void reemplazar(
      OrganizacionId organizacionId,
      FuenteConocimiento fuente,
      UUID fuenteId,
      String hashFuente,
      String modelo,
      List<FragmentoIndexado> fragmentos) {
    jdbc.queryForList(
        "select pg_advisory_xact_lock(hashtextextended(?, 0))", fuente.name() + ":" + fuenteId);
    jdbc.update(
        "delete from fragmento where organizacion_id = ? and fuente = ? and fuente_id = ?",
        organizacionId.valor(),
        fuente.name(),
        fuenteId);
    int orden = 0;
    for (FragmentoIndexado indexado : fragmentos) {
      Fragmento fragmento = indexado.fragmento();
      jdbc.update(
          """
          insert into fragmento
            (id, organizacion_id, fuente, fuente_id, hash_fuente, modelo, orden, titulo, texto, embedding)
          values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::vector)
          """,
          fragmento.id().valor(),
          fragmento.organizacionId().valor(),
          fuente.name(),
          fuenteId,
          hashFuente,
          modelo,
          orden++,
          fragmento.titulo(),
          fragmento.texto(),
          literal(indexado.embedding()));
    }
  }

  /** Con el mismo cerrojo que {@link #reemplazar}: un borrado y un indexado de la fuente no se mezclan. */
  @Override
  @Transactional
  public void borrar(OrganizacionId organizacionId, FuenteConocimiento fuente, UUID fuenteId) {
    jdbc.queryForList(
        "select pg_advisory_xact_lock(hashtextextended(?, 0))", fuente.name() + ":" + fuenteId);
    jdbc.update(
        "delete from fragmento where organizacion_id = ? and fuente = ? and fuente_id = ?",
        organizacionId.valor(),
        fuente.name(),
        fuenteId);
  }

  /** Constante clasica de Reciprocal Rank Fusion (Cormack et al.). */
  private static final int RRF_K = 60;

  /**
   * Busqueda hibrida dentro de la organizacion: combina similitud vectorial exacta (el "+ 0" impide
   * usar el indice HNSW y obliga a filtrar primero por organizacion) con busqueda lexica en espanol
   * ({@code tsvector} + GIN) mediante RRF. Sin texto de consulta, hace solo busqueda vectorial.
   */
  @Override
  public List<Fragmento> buscar(
      OrganizacionId organizacionId,
      Embedding consulta,
      String textoConsulta,
      int k,
      UUID excluirFuenteId,
      double distanciaMaxima) {
    String vector = literal(consulta);
    if (textoConsulta == null || textoConsulta.isBlank()) {
      return buscarVectorial(organizacionId, vector, k, excluirFuenteId, distanciaMaxima);
    }
    int candidatos = Math.max(k * 4, 20);
    return jdbc.query(
        """
        with
          consultas as (
            select
              plainto_tsquery('spanish', ?) as exacta,
              nullif(replace(plainto_tsquery('spanish', ?)::text, ' & ', ' | '), '')::tsquery as amplia
          ),
          vectorial as (
            select
              id,
              (embedding <=> ?::vector) + 0 as distancia,
              row_number() over (order by (embedding <=> ?::vector) + 0, id) as rango_vec
            from fragmento
            where organizacion_id = ? and fuente_id <> ?
              and (embedding <=> ?::vector) + 0 <= ?
            order by distancia, id
            limit ?
          ),
          lexica as (
            select
              f.id,
              ts_rank_cd(f.busqueda, c.amplia) as puntaje_fts,
              row_number() over (
                order by
                  case when c.exacta <> ''::tsquery and f.busqueda @@ c.exacta then 1 else 0 end desc,
                  ts_rank_cd(f.busqueda, c.amplia) desc,
                  (f.embedding <=> ?::vector) + 0,
                  f.id
              ) as rango_fts
            from fragmento f
            cross join consultas c
            where f.organizacion_id = ? and f.fuente_id <> ?
              and c.amplia is not null
              and (
                (c.exacta <> ''::tsquery and f.busqueda @@ c.exacta)
                or (
                  (f.embedding <=> ?::vector) + 0 <= ?
                  and f.busqueda @@ c.amplia
                )
              )
            order by rango_fts
            limit ?
          ),
          fusion as (
            select
              coalesce(v.id, l.id) as id,
              coalesce(1.0 / (? + v.rango_vec), 0.0)
                + coalesce(1.0 / (? + l.rango_fts), 0.0) as rrf,
              coalesce(l.puntaje_fts, 0.0) as puntaje_fts
            from vectorial v
            full outer join lexica l on l.id = v.id
          )
        select f.id, f.organizacion_id, f.fuente, f.fuente_id, f.titulo, f.texto
        from fusion u
        join fragmento f on f.id = u.id
        order by u.rrf desc, u.puntaje_fts desc, (f.embedding <=> ?::vector) + 0, f.id
        limit ?
        """,
        BaseConocimientoPgvector::leerFragmento,
        textoConsulta,
        textoConsulta,
        vector,
        vector,
        organizacionId.valor(),
        excluirFuenteId,
        vector,
        distanciaMaxima,
        candidatos,
        vector,
        organizacionId.valor(),
        excluirFuenteId,
        vector,
        distanciaMaxima,
        candidatos,
        RRF_K,
        RRF_K,
        vector,
        k);
  }

  private List<Fragmento> buscarVectorial(
      OrganizacionId organizacionId,
      String vector,
      int k,
      UUID excluirFuenteId,
      double distanciaMaxima) {
    return jdbc.query(
        """
        select id, organizacion_id, fuente, fuente_id, titulo, texto
        from fragmento
        where organizacion_id = ? and fuente_id <> ?
          and (embedding <=> ?::vector) + 0 <= ?
        order by (embedding <=> ?::vector) + 0
        limit ?
        """,
        BaseConocimientoPgvector::leerFragmento,
        organizacionId.valor(),
        excluirFuenteId,
        vector,
        distanciaMaxima,
        vector,
        k);
  }

  private static Fragmento leerFragmento(java.sql.ResultSet fila, int numero)
      throws java.sql.SQLException {
    return new Fragmento(
        new FragmentoId(fila.getObject("id", UUID.class)),
        new OrganizacionId(fila.getObject("organizacion_id", UUID.class)),
        FuenteConocimiento.valueOf(fila.getString("fuente")),
        fila.getObject("fuente_id", UUID.class),
        fila.getString("titulo"),
        fila.getString("texto"));
  }

  private static String literal(Embedding embedding) {
    StringBuilder texto = new StringBuilder("[");
    float[] valores = embedding.valores();
    for (int i = 0; i < valores.length; i++) {
      if (i > 0) {
        texto.append(',');
      }
      texto.append(valores[i]);
    }
    return texto.append(']').toString();
  }
}
