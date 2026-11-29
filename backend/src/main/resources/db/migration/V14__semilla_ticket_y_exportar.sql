-- Un ticket resuelto cuya respuesta no esta en ningun articulo: con RS-4 y RS-5, que repiten un
-- articulo cada uno, el eval no podia saber si el borrador cita un ticket. Ver rag.jsonl (r41, r42).
-- El codigo lo da la secuencia, porque en la demo ya hay tickets creados por visitantes: en una base
-- nueva sale RS-7. Idempotente: IDs fijos; si el ticket ya existe, no se consume otro codigo.
with codigo as (
  update secuencia_ticket
  set ultimo = ultimo + 1
  where organizacion_id = '11111111-1111-1111-1111-111111111111'
    and not exists (select 1 from ticket where id = '44444444-4444-4444-4444-444444444447')
  returning ultimo
)
insert into ticket (id, organizacion_id, autor_id, categoria_id, prioridad, codigo, asunto, cuerpo, abierto_en, vence_el, estado, asignado_id)
select '44444444-4444-4444-4444-444444444447', '11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222221',
       '33333333-3333-3333-3333-333333333331', 'MEDIA', 'RS-' || ultimo,
       'Los avisos a Slack dejaron de llegar', 'Desde ayer el canal de soporte en Slack no recibe ningun aviso de tickets nuevos.',
       now() - interval '3 days', now() - interval '3 days' + interval '8 hours', 'RESUELTO', '22222222-2222-2222-2222-222222222222'
from codigo;

insert into comentario (id, ticket_id, autor_id, cuerpo, interno, creado_en, semilla)
select '55555555-5555-5555-5555-555555555557', '44444444-4444-4444-4444-444444444447', '22222222-2222-2222-2222-222222222222',
       'Resuelto: el permiso de la app de Slack caduca a los 90 dias. Ve a Ajustes, Integraciones, Slack y pulsa Reautorizar; los avisos vuelven al momento.',
       false, now() - interval '2 days 20 hours', true
where exists (select 1 from ticket where id = '44444444-4444-4444-4444-444444444447')
on conflict (id) do nothing;

-- El articulo de exportar no decia que el CSV es lo que se abre en Excel, y las consultas que hablan
-- de Excel (r25) quedaban justo por encima del umbral de distancia. El indexador regenera sus
-- fragmentos al arrancar porque cambia el hash del texto.
update articulo
set cuerpo = 'La exportacion a CSV admite hasta 10.000 filas por informe. El fichero CSV se abre directamente en Excel, Numbers o Google Sheets. Si tu informe es mayor, filtra por un rango de fechas mas corto y exporta por partes. Un error 500 al exportar suele indicar que se ha superado ese limite.'
where id = '66666666-6666-6666-6666-666666666663';
