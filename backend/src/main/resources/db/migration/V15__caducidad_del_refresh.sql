-- Caducidad del bono de refresco en el servidor: hasta ahora solo la imponia la cookie (14 dias) y
-- un bono robado valia mientras nadie lo usara. Los bonos existentes caducan 14 dias despues de esta
-- migracion: la sesion que ya estaba abierta dura, como mucho, lo mismo que una nueva.
-- Para deshacerlo: alter table bono_refresh drop column caduca_en;
alter table bono_refresh add column caduca_en timestamptz not null default now() + interval '14 days';
alter table bono_refresh alter column caduca_en drop default;
