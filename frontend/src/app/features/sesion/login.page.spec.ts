import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../core/auth.service';
import { LoginPage } from './login.page';

function montar(volver: string | null = null) {
  const entrar = vi.fn().mockResolvedValue(undefined);
  TestBed.configureTestingModule({
    imports: [LoginPage],
    providers: [
      provideRouter([]),
      { provide: AuthService, useValue: { entrar } },
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: { get: () => volver } } } },
    ],
  });
  const ir = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
  const fixture = TestBed.createComponent(LoginPage);
  fixture.detectChanges();
  const nodo = fixture.nativeElement as HTMLElement;
  const acceso = (rol: string) =>
    Array.from(nodo.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.includes(`Entrar como ${rol}`));
  return { fixture, nodo, entrar, ir, acceso };
}

describe('LoginPage', () => {
  it('ofrece los tres accesos y no pide email ni contraseña', () => {
    const { nodo } = montar();

    expect(nodo.querySelector('form, input')).toBeNull();
    expect(nodo.querySelectorAll('button')).toHaveLength(3);
    expect(nodo.querySelector('h1')?.textContent).toContain('Elige cómo entrar');
  });

  it('destaca Entrar como Agente como único botón primario', () => {
    const primarios = montar().nodo.querySelectorAll('.btn.primario');

    expect(primarios).toHaveLength(1);
    expect(primarios[0].textContent).toContain('Entrar como Agente');
  });

  describe('volver', () => {
    it('tras entrar vuelve a la ruta pedida', async () => {
      const { fixture, entrar, ir, acceso } = montar('/tickets/abc?vista=mios');
      acceso('Cliente')?.click();
      await fixture.whenStable();

      expect(entrar).toHaveBeenCalledWith('cliente@acme.test', expect.any(String));
      expect(ir).toHaveBeenCalledWith('/tickets/abc?vista=mios');
    });

    it.each(['https://malo.example/', '//malo.example', 'tickets'])('ignora un volver externo o relativo: %s', async (volver) => {
      const { fixture, ir, acceso } = montar(volver);
      acceso('Agente')?.click();
      await fixture.whenStable();

      expect(ir).toHaveBeenCalledWith('/tickets');
    });
  });
});
