// La SPA no tiene tipos de Node: el fichero se lee con un import dinámico que el bundler no resuelve.
interface Fs {
  readFileSync(ruta: string, codificacion: 'utf8'): string;
}
const modulo = 'node:fs';
let readFileSync: Fs['readFileSync'];

beforeAll(async () => {
  ({ readFileSync } = (await import(/* @vite-ignore */ modulo)) as Fs);
});

/**
 * Cabeceras de seguridad de la SPA en Cloudflare Pages (`public/_headers`). Los scripts inline los
 * cubre la CSP que Angular genera en cada build (`security.autoCsp`), con sus hashes; la cabecera
 * pone lo que una meta no puede (`frame-ancestors`) y cierra el resto de orígenes.
 */
function cabecerasDe(ruta: string): Map<string, string> {
  const texto = readFileSync('public/_headers', 'utf8');
  const bloques = texto.split(/\r?\n(?=\S)/);
  const bloque = bloques.find((b: string) => b.split(/\r?\n/)[0].trim() === ruta);
  const cabeceras = new Map<string, string>();
  for (const linea of (bloque ?? '').split(/\r?\n/).slice(1)) {
    const separador = linea.indexOf(':');
    if (separador > 0) {
      cabeceras.set(linea.slice(0, separador).trim().toLowerCase(), linea.slice(separador + 1).trim());
    }
  }
  return cabeceras;
}

function directivas(csp: string): Map<string, string> {
  return new Map(
    csp
      .split(';')
      .map((d) => d.trim())
      .filter(Boolean)
      .map((d) => {
        const [nombre, ...valores] = d.split(/\s+/);
        return [nombre, valores.join(' ')] as [string, string];
      }),
  );
}

describe('cabeceras de la SPA', () => {
  let cabeceras: Map<string, string>;
  beforeAll(() => {
    cabeceras = cabecerasDe('/*');
  });

  it('ninguna otra web puede incrustar la SPA en un marco', () => {
    const csp = directivas(cabeceras.get('content-security-policy') ?? '');
    expect(csp.get('frame-ancestors')).toBe("'none'");
    expect(cabeceras.get('x-frame-options')).toBe('DENY');
  });

  it('la CSP solo permite conectar, cargar fuentes e imágenes del propio origen', () => {
    const csp = directivas(cabeceras.get('content-security-policy') ?? '');
    expect(csp.get('connect-src')).toBe("'self'");
    expect(csp.get('font-src')).toBe("'self'");
    expect(csp.get('img-src')).toBe("'self' data:");
    expect(csp.get('object-src')).toBe("'none'");
    expect(csp.get('base-uri')).toBe("'self'");
    expect(csp.get('form-action')).toBe("'self'");
  });

  it('manda HSTS, nosniff, referrer y permisos mínimos', () => {
    expect(cabeceras.get('strict-transport-security')).toMatch(/^max-age=\d{8,}/);
    expect(cabeceras.get('x-content-type-options')).toBe('nosniff');
    expect(cabeceras.get('referrer-policy')).toBe('strict-origin-when-cross-origin');
    expect(cabeceras.get('permissions-policy')).toContain('camera=()');
  });

  it('Angular genera en cada build la CSP con los hashes de los scripts inline', () => {
    const angular = JSON.parse(readFileSync('angular.json', 'utf8'));
    const opciones = angular.projects.frontend.architect.build.options;
    expect(opciones.security?.autoCsp).toBe(true);
  });
});
