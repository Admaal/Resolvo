/**
 * Tras un despliegue, una pestaña abierta con la versión anterior pide chunks que ya no existen:
 * Pages devuelve index.html y el import dinámico falla. Se recarga la página una vez para traer la
 * versión nueva; la marca en sessionStorage evita un bucle si el chunk tampoco está tras recargar.
 */
export const CLAVE_RECARGA = 'resolvo.recarga-por-chunk';

/** Tras este tiempo, otro despliegue puede volver a provocar una recarga en la misma pestaña. */
const ESPERA_ENTRE_RECARGAS_MS = 60_000;

const MENSAJES = [
  /Failed to fetch dynamically imported module/i,
  /Failed to load module script/i,
  /Importing a module script failed/i,
  /error loading dynamically imported module/i,
];

export function esChunkPerdido(error: unknown): boolean {
  const mensaje = error instanceof Error ? error.message : '';
  return MENSAJES.some((patron) => patron.test(mensaje));
}

export function recargarSiFaltaUnChunk(error: unknown, almacen: Storage, recargar: () => void, ahora: number): boolean {
  if (!esChunkPerdido(error)) return false;
  const anterior = Number(almacen.getItem(CLAVE_RECARGA) ?? Number.NEGATIVE_INFINITY);
  if (ahora - anterior < ESPERA_ENTRE_RECARGAS_MS) return false;
  almacen.setItem(CLAVE_RECARGA, String(ahora));
  recargar();
  return true;
}
