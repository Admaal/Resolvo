import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { AccesosDemo } from '../../core/accesos-demo';
import { Icono } from '../../shared/icono';

/** Adonde se llega sin sesión o al caducar: se entra con una cuenta de la demo y se vuelve a lo que se pedía. */
@Component({
  selector: 'app-login',
  imports: [RouterLink, AccesosDemo, Icono],
  template: `
    <div class="acceso">
      <aside class="acceso-lateral">
        <a class="marca" routerLink="/" aria-label="Resolvo, inicio">
          <span class="marca-logo" aria-hidden="true"><rs-icono nombre="check-circle" [tam]="14" /></span>
          Resolvo
        </a>
        <div class="acceso-pitch">
          <p class="acceso-titular">Responde antes de que venza el plazo, con la fuente a la vista.</p>
          <ul>
            <li><rs-icono nombre="file-text" /> Borradores de IA con citas a la base de conocimiento</li>
            <li><rs-icono nombre="clock" /> Bandeja agrupada por urgencia y SLA</li>
            <li><rs-icono nombre="shield-check" /> Nada se publica sin aprobación humana</li>
          </ul>
        </div>
        <p class="ayuda">Proyecto de portfolio · datos de demostración</p>
      </aside>
      <main class="acceso-principal">
        <a class="btn fantasma volver" routerLink="/"><rs-icono nombre="arrow-left" /> Volver al inicio</a>
        <div class="acceso-demo">
          <h1>Elige cómo entrar</h1>
          <p class="ayuda">Demostración con datos de ejemplo: sin registro y sin contraseñas.</p>
          <app-accesos-demo [destino]="destino()" destacado="Agente" />
        </div>
      </main>
    </div>
  `,
})
export class LoginPage {
  private readonly route = inject(ActivatedRoute);

  destino(): string {
    return rutaDeVuelta(this.route.snapshot.queryParamMap.get('volver'));
  }
}

/** Solo se vuelve a rutas internas absolutas: nunca a otro sitio. */
export function rutaDeVuelta(volver: string | null): string {
  return volver && volver.startsWith('/') && !volver.startsWith('//') ? volver : '/tickets';
}
