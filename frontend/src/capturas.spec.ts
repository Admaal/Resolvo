import { MEDIDAS } from './app/features/inicio/captura';

// La SPA no tiene tipos de Node: el módulo se carga con un import dinámico que el bundler no resuelve.
interface Fs {
  existsSync(ruta: string): boolean;
  readFileSync(ruta: string): Uint8Array;
  statSync(ruta: string): { size: number };
}
const moduloFs = 'node:fs';
let fs: Fs;

beforeAll(async () => {
  fs = (await import(/* @vite-ignore */ moduloFs)) as Fs;
});

/** Las que pide la portada. Se regeneran con `npm run capturas`. */
const ESCENAS = ['asistente', 'asistente-movil', 'bandeja', 'bandeja-movil', 'cliente'];
const PESO_MAXIMO = 150_000;

/** Tamaño en píxeles CSS: la cabecera VP8X guarda ancho y alto menos uno, en 24 bits, y las capturas van a 2x. */
function tamano(ruta: string): { ancho: number; alto: number } {
  const b = fs.readFileSync(ruta);
  const leer = (i: number): number => (b[i] + b[i + 1] * 256 + b[i + 2] * 65_536 + 1) / 2;
  return { ancho: leer(24), alto: leer(27) };
}

describe('capturas de la portada', () => {
  it.each(ESCENAS.flatMap((escena) => [`${escena}-claro`, `${escena}-oscuro`]))('%s existe y pesa menos de 150 kB', (nombre) => {
    const ruta = `public/capturas/${nombre}.webp`;

    expect(fs.existsSync(ruta)).toBe(true);
    expect(fs.statSync(ruta).size).toBeLessThan(PESO_MAXIMO);
  });

  // Si no coinciden, el navegador reserva un hueco equivocado y la página salta al cargar.
  it.each(Object.entries(MEDIDAS))('las medidas declaradas de %s son las de sus ficheros', (escena, { ancho, alto, movil }) => {
    const esperadas = [['', { ancho, alto }] as const, ...(movil ? [['-movil', movil] as const] : [])];

    for (const [variante, medidas] of esperadas) {
      for (const tema of ['claro', 'oscuro']) {
        expect(tamano(`public/capturas/${escena}${variante}-${tema}.webp`), `${escena}${variante}-${tema}`).toEqual(medidas);
      }
    }
  });
});
