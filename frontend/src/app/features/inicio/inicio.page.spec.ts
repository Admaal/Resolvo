import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { InicioPage } from './inicio.page';

function crear(rol: string | null) {
  TestBed.configureTestingModule({
    imports: [InicioPage],
    providers: [provideRouter([]), { provide: AuthService, useValue: { rol: () => rol, entrar: vi.fn() } }],
  });
  const fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  return fixture;
}

function montar(rol: string | null): HTMLElement {
  return crear(rol).nativeElement as HTMLElement;
}

function capturas(nodo: HTMLElement): HTMLImageElement[] {
  return Array.from(nodo.querySelectorAll<HTMLImageElement>('main img'));
}

describe('InicioPage', () => {
  afterEach(() => {
    delete document.documentElement.dataset['theme'];
    localStorage.removeItem('resolvo.tema');
  });

  it('tiene un titular como único h1', () => {
    const nodo = montar(null);

    expect(nodo.querySelectorAll('h1')).toHaveLength(1);
    expect(nodo.querySelector('h1')?.textContent?.length).toBeGreaterThan(10);
  });

  it('sin sesión ofrece entrar como Cliente, Agente y Admin', () => {
    const nodo = montar(null);
    const botones = Array.from(nodo.querySelectorAll('app-accesos-demo button span')).map((s) => s.textContent?.trim());

    expect(botones).toEqual(['Entrar como Agente', 'Entrar como Cliente', 'Entrar como Admin']);
  });

  it('destaca Entrar como Agente como único botón primario', () => {
    const primarios = Array.from(montar(null).querySelectorAll('.btn.primario'));

    expect(primarios).toHaveLength(1);
    expect(primarios[0].tagName).toBe('BUTTON');
    expect(primarios[0].textContent).toContain('Entrar como Agente');
  });

  it('sin sesión no repite la entrada en la cabecera', () => {
    const nodo = montar(null);

    expect(nodo.querySelector('a[href="/login"]')).toBeNull();
    expect(nodo.querySelector('.inicio-acciones a')).toBeNull();
  });

  it('con sesión abierta enlaza a la bandeja y no repite los accesos demo', () => {
    const nodo = montar('AGENTE');
    const enlace = nodo.querySelector('a[href="/tickets"]');

    expect(enlace?.textContent).toContain('Ir a la bandeja');
    expect(nodo.querySelector('app-accesos-demo')).toBeNull();
  });

  it('enseña el producto con tres capturas descritas', () => {
    const imagenes = capturas(montar(null));

    expect(imagenes).toHaveLength(3);
    for (const imagen of imagenes) {
      expect(imagen.alt.length).toBeGreaterThan(30);
      expect(Number(imagen.getAttribute('width'))).toBeGreaterThan(0);
      expect(Number(imagen.getAttribute('height'))).toBeGreaterThan(0);
      expect(imagen.closest('[aria-hidden="true"]')).toBeNull();
    }
  });

  it('las capturas siguen al tema', () => {
    document.documentElement.dataset['theme'] = 'light';
    const fixture = crear(null);
    const nodo = fixture.nativeElement as HTMLElement;
    const rutas = () =>
      Array.from(nodo.querySelectorAll('main img, main source')).map((e) => e.getAttribute('src') ?? e.getAttribute('srcset') ?? '');

    expect(rutas().length).toBeGreaterThanOrEqual(3);
    expect(rutas().every((ruta) => /^\/capturas\/[a-z-]+-claro\.webp$/.test(ruta))).toBe(true);

    nodo.querySelector<HTMLButtonElement>('button.tema')?.click();
    fixture.detectChanges();

    expect(rutas().every((ruta) => /^\/capturas\/[a-z-]+-oscuro\.webp$/.test(ruta))).toBe(true);
  });

  it('no repite el mensaje en tarjetas ni pasos', () => {
    const nodo = montar(null);

    expect(nodo.querySelector('.etiqueta, .maqueta, .valor, .pasos')).toBeNull();
    expect(nodo.textContent).not.toContain('Cómo funciona');
  });

  it('explica el valor del producto con citas, SLA y aprobación humana', () => {
    const texto = montar(null).textContent ?? '';

    expect(texto).toContain('citas');
    expect(texto).toContain('SLA');
    expect(texto).toContain('apruebas');
  });
});
