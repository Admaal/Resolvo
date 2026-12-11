// Capturas de la portada: abre la SPA de verdad y contesta a /api con datos de ejemplo.
// No toca la demo ni gasta cuota de Gemini, y la hora va fijada para que el SLA salga siempre igual.
//
//   npm run capturas                     levanta `ng serve` si no hay nada en :4200
//   PW_CHANNEL=msedge npm run capturas   usa Edge en vez de Chrome
import { spawn } from 'node:child_process';
import { mkdir, writeFile } from 'node:fs/promises';
import { chromium } from '@playwright/test';

const ORIGEN = 'http://localhost:4200';
const DESTINO = 'public/capturas';
const AHORA = new Date('2026-11-24T10:00:00+01:00');
const ESCALA = 2;
const CALIDAD = 0.82;

const enMinutos = (minutos) => new Date(AHORA.getTime() + minutos * 60_000).toISOString();

const AGENTE = { id: 'u-agente', email: 'agente@acme.test', rol: 'AGENTE' };
const CLIENTE = { id: 'u-cliente', email: 'cliente@acme.test', rol: 'CLIENTE' };
const CATEGORIAS = [{ id: 'c-incidencia', nombre: 'Incidencia' }];

// El texto sale de los artículos de la semilla, con sus tildes. Este lo corrigió V9: hay que seguir la última versión.
const ARTICULO = {
  id: 'a-sesion',
  titulo: 'Errores al iniciar sesión en el panel',
  cuerpo:
    'Si el panel devuelve un error al entrar, cierra todas las pestañas, borra las cookies del sitio y vuelve a intentarlo. ' +
    'Tras cinco intentos fallidos en 15 minutos el panel deja de aceptar nuevos intentos durante un rato y te indica cuánto esperar; la cuenta no se bloquea. ' +
    'Si el error persiste, abre un ticket indicando la hora exacta y el navegador.',
};
const BORRADOR =
  'Hola. Cierra todas las pestañas del panel, borra las cookies del sitio y vuelve a entrar. ' +
  'Si has fallado cinco veces en 15 minutos, espera lo que te indique el panel: tu cuenta no está bloqueada. ' +
  'Si el error sigue, dinos la hora exacta y el navegador que usas.';

const ticket = (codigo, asunto, estado, prioridad, abierto, vence, asignadoId = null) => ({
  id: `t-${codigo}`, codigo, asunto, estado, prioridad, asignadoId,
  autorId: CLIENTE.id, abiertoEn: enMinutos(abierto), venceEl: enMinutos(vence),
});
const PROTAGONISTA = 'RS-24';
const TICKETS = [
  ticket('RS-21', 'Error 500 al exportar informes', 'PENDIENTE', 'ALTA', -585, -105, AGENTE.id),
  ticket(PROTAGONISTA, 'No puedo iniciar sesión en el panel', 'ABIERTO', 'URGENTE', -200, 40, AGENTE.id),
  ticket('RS-23', 'La búsqueda no devuelve resultados', 'ABIERTO', 'ALTA', -280, 200),
  ticket('RS-22', 'Cómo añado un usuario a mi equipo', 'ABIERTO', 'MEDIA', -420, 1020),
  ticket('RS-19', 'Cambio de factura a otra razón social', 'RESUELTO', 'BAJA', -2900, 1400, AGENTE.id),
];

function detalle(rol) {
  const resuelto = rol === CLIENTE.rol;
  return {
    ...TICKETS.find((t) => t.codigo === PROTAGONISTA),
    estado: resuelto ? 'RESUELTO' : 'ABIERTO',
    cuerpo: 'Desde esta mañana el panel devuelve un error al entrar con mi usuario.',
    categoriaId: CATEGORIAS[0].id,
    comentarios: resuelto
      ? [
          { id: 'm-1', autorId: AGENTE.id, cuerpo: BORRADOR, interno: false, creadoEn: enMinutos(-12) },
          { id: 'm-2', autorId: CLIENTE.id, cuerpo: 'Ya puedo entrar. ¡Gracias!', interno: false, creadoEn: enMinutos(-3) },
        ]
      : [],
  };
}

function token(usuario) {
  const parte = (datos) => Buffer.from(JSON.stringify(datos)).toString('base64url');
  return `${parte({ alg: 'none' })}.${parte({ sub: usuario.id, rol: usuario.rol })}.ejemplo`;
}

function responder(ruta, usuario) {
  if (ruta === '/api/salud') return { estado: 'ok' };
  if (ruta === '/api/sesion/refresh') return { access: token(usuario) };
  if (ruta === '/api/tickets') return { elementos: TICKETS, pagina: 0, tamano: 50, total: TICKETS.length };
  if (ruta === `/api/tickets/${PROTAGONISTA}`) return detalle(usuario.rol);
  if (ruta === '/api/categorias') return CATEGORIAS;
  if (ruta === '/api/usuarios') return [AGENTE, CLIENTE];
  if (ruta === `/api/articulos/${ARTICULO.id}`) return ARTICULO;
  if (ruta === `/api/tickets/t-${PROTAGONISTA}/sugerencias/actual`) {
    return {
      id: 's-1', ticketId: `t-${PROTAGONISTA}`, borrador: BORRADOR, estado: 'PENDIENTE', modelo: 'ejemplo', creadaEn: enMinutos(-1),
      citas: [{ orden: 1, fuente: 'ARTICULO', fuenteId: ARTICULO.id, titulo: ARTICULO.titulo }],
    };
  }
  return null;
}

async function asistente(pagina) {
  await pagina.getByRole('button', { name: ARTICULO.titulo }).click();
  await pagina.locator('.articulo-citado').waitFor();
  // El cuadro crece hasta enseñar el borrador entero, como si la persona lo estirara.
  await pagina.locator('textarea.borrador').evaluate((e) => (e.style.height = `${e.scrollHeight + 2}px`));
  const panel = pagina.locator('app-sugerencia-panel .panel-ia');
  await panel.evaluate((e) => e.scrollIntoView({ block: 'center' }));
  const caja = await panel.boundingBox();
  // Sin el borde del panel: el marco lo pone la portada.
  return { x: caja.x + 1, y: caja.y + 1, width: caja.width - 2, height: caja.height - 2 };
}

/** Del asunto al último mensaje, sin el cuadro de respuesta vacío. */
async function hilo(pagina) {
  const asunto = await pagina.locator('h1.asunto').boundingBox();
  const ultimo = await pagina.locator('.hilo > li').last().boundingBox();
  const aire = 16;
  return { x: 0, y: asunto.y - aire, width: pagina.viewportSize().width, height: ultimo.y + ultimo.height + aire - (asunto.y - aire) };
}

const ESCENAS = [
  { nombre: 'asistente', usuario: AGENTE, ruta: `/tickets/${PROTAGONISTA}`, ancho: 660, alto: 900, preparar: asistente },
  { nombre: 'asistente-movil', usuario: AGENTE, ruta: `/tickets/${PROTAGONISTA}`, ancho: 390, alto: 844, preparar: asistente },
  { nombre: 'bandeja', usuario: AGENTE, ruta: `/tickets/${PROTAGONISTA}`, ancho: 1280, alto: 720 },
  { nombre: 'bandeja-movil', usuario: AGENTE, ruta: '/tickets', ancho: 390, alto: 720 },
  { nombre: 'cliente', usuario: CLIENTE, ruta: `/tickets/${PROTAGONISTA}`, ancho: 390, alto: 844, preparar: hilo },
];

async function responde() {
  return fetch(ORIGEN).then((r) => r.ok, () => false);
}

async function levantarSpa() {
  if (await responde()) return () => undefined;
  const proceso = spawn(process.execPath, ['node_modules/@angular/cli/bin/ng.js', 'serve'], { stdio: 'ignore' });
  for (let intento = 0; intento < 120; intento++) {
    if (await responde()) return () => proceso.kill();
    await new Promise((seguir) => setTimeout(seguir, 1000));
  }
  proceso.kill();
  throw new Error('ng serve no ha arrancado en dos minutos');
}

/** Playwright solo sabe guardar PNG y JPEG: el paso a WebP lo hace el propio navegador. */
function aWebp(pagina, png) {
  return pagina.evaluate(
    async ([base64, calidad]) => {
      const imagen = await createImageBitmap(await (await fetch(`data:image/png;base64,${base64}`)).blob());
      const lienzo = new OffscreenCanvas(imagen.width, imagen.height);
      lienzo.getContext('2d').drawImage(imagen, 0, 0);
      const webp = new Uint8Array(await (await lienzo.convertToBlob({ type: 'image/webp', quality: calidad })).arrayBuffer());
      return { base64: btoa(Array.from(webp, (b) => String.fromCharCode(b)).join('')), ancho: imagen.width, alto: imagen.height };
    },
    [png.toString('base64'), CALIDAD],
  );
}

const parar = await levantarSpa();
const navegador = await chromium.launch({ channel: process.env.PW_CHANNEL ?? 'chrome' });
try {
  await mkdir(DESTINO, { recursive: true });
  const conversor = await navegador.newPage();
  for (const escena of ESCENAS) {
    for (const [tema, colorScheme] of [['claro', 'light'], ['oscuro', 'dark']]) {
      const contexto = await navegador.newContext({
        viewport: { width: escena.ancho, height: escena.alto },
        deviceScaleFactor: ESCALA, colorScheme, reducedMotion: 'reduce', locale: 'es-ES', timezoneId: 'Europe/Madrid',
      });
      const pagina = await contexto.newPage();
      await pagina.clock.setFixedTime(AHORA);
      await pagina.route('**/api/**', (peticion) => {
        const cuerpo = responder(decodeURIComponent(new URL(peticion.request().url()).pathname), escena.usuario);
        return cuerpo ? peticion.fulfill({ json: cuerpo }) : peticion.fulfill({ status: 404, json: { error: 'no-encontrado' } });
      });
      await pagina.goto(ORIGEN + escena.ruta);
      await pagina.getByText('No puedo iniciar sesión en el panel').filter({ visible: true }).first().waitFor();
      await pagina.evaluate(() => document.fonts.ready);
      const clip = escena.preparar ? await escena.preparar(pagina) : undefined;
      const png = await pagina.screenshot({ clip });
      const webp = await aWebp(conversor, png);
      const bytes = Buffer.from(webp.base64, 'base64');
      await writeFile(`${DESTINO}/${escena.nombre}-${tema}.webp`, bytes);
      console.log(`${escena.nombre}-${tema}.webp  ${webp.ancho / ESCALA}x${webp.alto / ESCALA}  ${(bytes.length / 1024).toFixed(0)} kB`);
      await contexto.close();
    }
  }
} finally {
  await navegador.close();
  parar();
}
