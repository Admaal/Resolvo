import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AccesosDemo } from '../../core/accesos-demo';
import { AuthService } from '../../core/auth.service';
import { alternarTema } from '../../core/tema';
import { Icono } from '../../shared/icono';
import { Captura } from './captura';

@Component({
  selector: 'app-inicio',
  imports: [RouterLink, AccesosDemo, Captura, Icono],
  template: `
    <div class="inicio">
      <header class="inicio-cabecera">
        <a class="marca" routerLink="/" aria-label="Resolvo, inicio">
          <span class="marca-logo" aria-hidden="true"><rs-icono nombre="check-circle" [tam]="14" /></span>
          Resolvo
        </a>
        <div class="inicio-acciones">
          <button class="btn fantasma tema" type="button" (click)="tema()">
            <rs-icono [nombre]="oscuro() ? 'sun' : 'moon'" />
            <span class="solo-ancho">Tema {{ oscuro() ? 'claro' : 'oscuro' }}</span>
          </button>
          @if (conSesion()) {
            <a class="btn secundario" routerLink="/tickets">Ir a la bandeja</a>
          } @else {
            <a class="btn secundario" routerLink="/login">Iniciar sesión</a>
          }
        </div>
      </header>

      <main>
        <section class="heroe">
          <div class="heroe-texto">
            <h1>Respuestas de soporte que enseñan su fuente</h1>
            <p class="lead">La IA redacta el borrador con sus citas y una persona lo aprueba antes de enviarlo.</p>
            @if (conSesion()) {
              <a class="btn primario grande" routerLink="/tickets">Ir a la bandeja</a>
            } @else {
              <app-accesos-demo destacado="Agente" />
              <p class="ayuda">Demostración con datos de ejemplo: sin registro y sin contraseñas que recordar.</p>
            }
          </div>
          <app-captura
            escena="asistente"
            [oscuro]="oscuro()"
            [principal]="true"
            alt="Borrador de respuesta de la IA con su fuente, el artículo «Errores al iniciar sesión en el panel», abierto debajo y los botones Aprobar y publicar y Descartar" />
        </section>

        <section class="escena" aria-labelledby="urgente-titulo">
          <div class="escena-texto">
            <h2 id="urgente-titulo">Lo urgente, primero</h2>
            <p>La bandeja agrupa los tickets por urgencia y cada fila enseña cuánto queda de SLA.</p>
          </div>
          <app-captura
            escena="bandeja"
            [oscuro]="oscuro()"
            alt="Bandeja de tickets agrupada en SLA incumplido, en riesgo y resto, con el tiempo restante en cada fila" />
        </section>

        <section class="escena escena-partida" aria-labelledby="cliente-titulo">
          <div class="escena-texto">
            <h2 id="cliente-titulo">Al cliente solo le llega lo que apruebas</h2>
            <p>Editas el borrador, lo publicas o lo descartas. Si no hay fuentes, la IA no inventa una respuesta.</p>
          </div>
          <app-captura
            escena="cliente"
            [oscuro]="oscuro()"
            alt="El mismo ticket visto por el cliente: su mensaje, la respuesta publicada por soporte y su confirmación de que ya puede entrar" />
        </section>
      </main>

      <footer class="inicio-pie">
        <p>Resolvo es un proyecto de portfolio. <a href="https://github.com/Admaal/Resolvo" rel="noopener">Código en GitHub</a>.</p>
      </footer>
    </div>
  `,
})
export class InicioPage {
  private readonly auth = inject(AuthService);
  protected readonly conSesion = computed(() => this.auth.rol() !== null);
  protected readonly oscuro = signal(document.documentElement.dataset['theme'] !== 'light');

  protected tema(): void {
    this.oscuro.set(alternarTema() === 'dark');
  }
}
