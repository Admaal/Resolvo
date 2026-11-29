import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CLAVE_RECARGA, esChunkPerdido, recargarSiFaltaUnChunk } from './recarga-chunks';

const AHORA = 1_000_000;

describe('esChunkPerdido', () => {
  it.each([
    'Failed to fetch dynamically imported module: https://x/chunk-ABC.js',
    "Failed to load module script: Expected a JavaScript module script but the server responded with a MIME type of 'text/html'.",
    'Importing a module script failed.',
    'error loading dynamically imported module: https://x/chunk-ABC.js',
  ])('reconoce «%s»', (mensaje) => {
    expect(esChunkPerdido(new TypeError(mensaje))).toBe(true);
  });

  it('no confunde otros errores', () => {
    expect(esChunkPerdido(new Error('Http failure response for /api/tickets: 500'))).toBe(false);
    expect(esChunkPerdido('cadena suelta')).toBe(false);
  });
});

describe('recargarSiFaltaUnChunk', () => {
  let recargar: ReturnType<typeof vi.fn<() => void>>;
  const chunk = new TypeError('Failed to fetch dynamically imported module: /chunk-ABC.js');

  beforeEach(() => {
    sessionStorage.clear();
    recargar = vi.fn<() => void>();
  });

  it('recarga una vez cuando falta un chunk tras un despliegue', () => {
    expect(recargarSiFaltaUnChunk(chunk, sessionStorage, recargar, AHORA)).toBe(true);
    expect(recargar).toHaveBeenCalledTimes(1);
    expect(sessionStorage.getItem(CLAVE_RECARGA)).toBe(String(AHORA));
  });

  it('no vuelve a recargar enseguida: si el chunk sigue sin estar, no entra en bucle', () => {
    recargarSiFaltaUnChunk(chunk, sessionStorage, recargar, AHORA);
    expect(recargarSiFaltaUnChunk(chunk, sessionStorage, recargar, AHORA + 5_000)).toBe(false);
    expect(recargar).toHaveBeenCalledTimes(1);
  });

  it('pasado un minuto, otro despliegue puede volver a recargar', () => {
    recargarSiFaltaUnChunk(chunk, sessionStorage, recargar, AHORA);
    expect(recargarSiFaltaUnChunk(chunk, sessionStorage, recargar, AHORA + 61_000)).toBe(true);
    expect(recargar).toHaveBeenCalledTimes(2);
  });

  it('otro error de navegación no recarga', () => {
    expect(recargarSiFaltaUnChunk(new Error('boom'), sessionStorage, recargar, AHORA)).toBe(false);
    expect(recargar).not.toHaveBeenCalled();
  });
});
