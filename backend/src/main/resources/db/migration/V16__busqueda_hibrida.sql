-- Busqueda hibrida: columna tsvector en espanol e indice GIN sobre fragmento.
-- Solo aditiva y reversible (drop index fragmento_busqueda_idx; alter table fragmento drop column busqueda).
alter table fragmento
  add column busqueda tsvector generated always as (
    setweight(to_tsvector('spanish', coalesce(titulo, '')), 'A')
    || setweight(to_tsvector('spanish', coalesce(texto, '')), 'B')
  ) stored;

create index fragmento_busqueda_idx on fragmento using gin (busqueda);
