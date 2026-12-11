// La SPA no tiene tipos de Node: el módulo se carga con un import dinámico que el bundler no resuelve.
interface Fs {
  existsSync(ruta: string): boolean;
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

describe('capturas de la portada', () => {
  it.each(ESCENAS.flatMap((escena) => [`${escena}-claro`, `${escena}-oscuro`]))('%s existe y pesa menos de 150 kB', (nombre) => {
    const ruta = `public/capturas/${nombre}.webp`;

    expect(fs.existsSync(ruta)).toBe(true);
    expect(fs.statSync(ruta).size).toBeLessThan(PESO_MAXIMO);
  });
});
