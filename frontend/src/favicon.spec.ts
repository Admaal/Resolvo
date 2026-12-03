// La SPA no tiene tipos de Node: los módulos se cargan con un import dinámico que el bundler no resuelve.
interface Fs {
  readFileSync(ruta: string, codificacion?: 'utf8'): string & Uint8Array;
  existsSync(ruta: string): boolean;
}
interface NodeCrypto {
  createHash(algoritmo: string): { update(datos: Uint8Array): { digest(formato: 'hex'): string } };
}
const moduloFs = 'node:fs';
const moduloCrypto = 'node:crypto';
let fs: Fs;
let nodeCrypto: NodeCrypto;

beforeAll(async () => {
  fs = (await import(/* @vite-ignore */ moduloFs)) as Fs;
  nodeCrypto = (await import(/* @vite-ignore */ moduloCrypto)) as NodeCrypto;
});

/** SHA-256 del favicon.ico que trae `ng new`: la pestaña de la demo no debe enseñar el logo de Angular. */
const FAVICON_DE_ANGULAR = 'f9102be80297c0529207607be5277b4f90bca89d65988fa1771b91c7894e815f';

function enlaces(html: string, rel: string): string[] {
  return [...html.matchAll(/<link\b[^>]*>/g)]
    .map(([etiqueta]) => etiqueta)
    .filter((etiqueta) => new RegExp(`rel="${rel}"`).test(etiqueta));
}

describe('favicon de Resolvo', () => {
  it('index.html enlaza el icono SVG de la marca, el ICO de respaldo y el de iOS', () => {
    const html = fs.readFileSync('src/index.html', 'utf8');

    const iconos = enlaces(html, 'icon');
    expect(iconos.some((e) => e.includes('href="favicon.svg"') && e.includes('type="image/svg+xml"'))).toBe(true);
    expect(iconos.some((e) => e.includes('href="favicon.ico"'))).toBe(true);
    expect(enlaces(html, 'apple-touch-icon').some((e) => e.includes('href="apple-touch-icon.png"'))).toBe(true);
  });

  it('los ficheros existen y el ICO ya no es el de Angular', () => {
    expect(fs.existsSync('public/favicon.svg')).toBe(true);
    expect(fs.existsSync('public/apple-touch-icon.png')).toBe(true);

    const ico = fs.readFileSync('public/favicon.ico');
    expect(nodeCrypto.createHash('sha256').update(ico).digest('hex')).not.toBe(FAVICON_DE_ANGULAR);
  });

  it('el SVG es la marca: check en círculo sobre terracota', () => {
    const svg = fs.readFileSync('public/favicon.svg', 'utf8');
    expect(svg).toContain('#c2552d');
    expect(svg).toContain('M22 11.08V12a10 10 0 1 1-5.93-9.14');
  });
});

export {};
