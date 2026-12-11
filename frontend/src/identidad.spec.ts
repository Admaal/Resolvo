// La SPA no tiene tipos de Node: el módulo se carga con un import dinámico que el bundler no resuelve.
interface Fs {
  readFileSync(ruta: string, codificacion: 'utf8'): string;
  readdirSync(ruta: string): string[];
}
const moduloFs = 'node:fs';
let fs: Fs;

type Tokens = Record<string, string>;
let temas: Record<'claro' | 'oscuro', Tokens>;
let fuentes: string;

const declaraciones = (css: string): Tokens =>
  Object.fromEntries([...css.matchAll(/--([\w-]+):\s*([^;]+);/g)].map(([, nombre, valor]) => [nombre, valor.trim()]));

beforeAll(async () => {
  fs = (await import(/* @vite-ignore */ moduloFs)) as Fs;
  fuentes = fs.readFileSync('src/styles/fuentes.css', 'utf8');
  const claro = { ...declaraciones(fs.readFileSync('src/styles/tokens.css', 'utf8')), ...declaraciones(fs.readFileSync('src/styles/semantic.css', 'utf8')) };
  temas = { claro, oscuro: { ...claro, ...declaraciones(fs.readFileSync('src/styles/themes.css', 'utf8')) } };
});

/** Resuelve un token hasta su color, siguiendo los `var(--…)`. */
function color(tema: Tokens, nombre: string): string {
  const valor = tema[nombre];
  const referencia = /^var\(--([\w-]+)\)$/.exec(valor ?? '');
  if (referencia) {
    return color(tema, referencia[1]);
  }
  if (!/^#[0-9a-f]{6}$/i.test(valor ?? '')) {
    throw new Error(`--${nombre} no es un color de seis cifras: ${valor}`);
  }
  return valor;
}
const canales = (hex: string): number[] => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));

function luminancia(rgb: number[]): number {
  const [r, g, b] = rgb.map((v) => v / 255).map((v) => (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}
function contraste(a: number[], b: number[]): number {
  const [clara, oscura] = [luminancia(a), luminancia(b)].sort((x, y) => y - x);
  return (clara + 0.05) / (oscura + 0.05);
}
/** Lo que pinta un chip: su color al 12 % (`--tint`) sobre la superficie. */
const tinte = (frente: number[], fondo: number[]): number[] => frente.map((v, i) => v * 0.12 + fondo[i] * 0.88);

function tono(hex: string): number {
  const [r, g, b] = canales(hex);
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  const h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return (h * 60 + 360) % 360;
}

const SUPERFICIES = ['bg-0', 'bg-1', 'bg-2', 'bg-3', 'bg-4', 'bg-5', 'bg-sidebar'];
const TEXTOS = ['text-1', 'text-2', 'text-3', 'accent'];
const ESTADOS = ['status-open', 'status-pending', 'status-resolved', 'status-closed', 'sla-ok', 'sla-risk', 'sla-breached', 'priority-urgent', 'priority-high', 'ai'];

describe.each(['claro', 'oscuro'] as const)('identidad en el tema %s', (nombre) => {
  it('todo texto y todo chip de estado llega a 4,5:1 sobre cualquier superficie', () => {
    const tema = temas[nombre];
    const flojos: string[] = [];
    const exige = (que: string, frente: number[], fondo: number[]): void => {
      const c = contraste(frente, fondo);
      if (c < 4.5) {
        flojos.push(`${que}: ${c.toFixed(2)}`);
      }
    };
    for (const superficie of SUPERFICIES) {
      const fondo = canales(color(tema, superficie));
      for (const t of [...TEXTOS, ...ESTADOS]) {
        exige(`${t} sobre ${superficie}`, canales(color(tema, t)), fondo);
      }
      for (const e of ESTADOS) {
        const frente = canales(color(tema, e));
        exige(`chip ${e} sobre ${superficie}`, frente, tinte(frente, fondo));
      }
    }
    expect(flojos).toEqual([]);
  });

  it('se leen el botón primario, también al pasar el ratón, la cita y el logo', () => {
    const tema = temas[nombre];
    const par = (frente: string, fondo: string): number => contraste(canales(color(tema, frente)), canales(color(tema, fondo)));

    expect(par('on-accent', 'accent-solid')).toBeGreaterThanOrEqual(4.5);
    expect(par('on-accent', 'accent-hover')).toBeGreaterThanOrEqual(4.5);
    expect(par('accent', 'accent-tint')).toBeGreaterThanOrEqual(4.5);
    expect(par('on-marca', 'marca')).toBeGreaterThanOrEqual(4.5);
  });

  it('ningún estado del ticket se confunde con el amarillo de la marca', () => {
    const tema = temas[nombre];
    const marca = tono(color(tema, 'marca'));

    for (const estado of ['status-open', 'status-pending', 'status-resolved']) {
      const distancia = Math.abs(tono(color(tema, estado)) - marca);
      expect(Math.min(distancia, 360 - distancia), estado).toBeGreaterThan(60);
    }
  });
});

describe('piezas de la identidad fuera de los tokens', () => {
  it('el favicon lleva los colores del logo', () => {
    const svg = fs.readFileSync('public/favicon.svg', 'utf8');

    expect(svg).toContain(`fill="${color(temas.claro, 'marca')}"`);
    expect(svg).toContain(`stroke="${color(temas.claro, 'on-marca')}"`);
  });

  it('la barra del navegador usa los fondos de cada tema', () => {
    const html = fs.readFileSync('src/index.html', 'utf8');

    expect(html).toContain(`content="${color(temas.claro, 'bg-sidebar')}" media="(prefers-color-scheme: light)"`);
    expect(html).toContain(`content="${color(temas.oscuro, 'bg-0')}" media="(prefers-color-scheme: dark)"`);
  });

  it('interfaz y titulares comparten Schibsted Grotesk, y no se sirve ninguna fuente que sobre', () => {
    expect(temas.claro['font-ui']).toMatch(/^"Schibsted Grotesk"/);
    expect(temas.claro['font-display']).toBe('var(--font-ui)');

    const declaradas = [...fuentes.matchAll(/url\("\/fonts\/([^"]+)"\)/g)].map(([, f]) => f).sort();
    const servidas = fs.readdirSync('public/fonts').filter((f) => f.endsWith('.woff2')).sort();
    expect(servidas).toEqual(declaradas);

    const precargadas = [...fs.readFileSync('src/index.html', 'utf8').matchAll(/rel="preload" href="\/fonts\/([^"]+)"/g)].map(([, f]) => f);
    expect(declaradas).toEqual(expect.arrayContaining(precargadas));
  });
});

export {};
