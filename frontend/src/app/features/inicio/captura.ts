import { Component, computed, input } from '@angular/core';

/** Medidas en píxeles CSS de cada captura, tal como las escribe `npm run capturas`. */
export const MEDIDAS = {
  asistente: { ancho: 628, alto: 510, movil: { ancho: 358, alto: 625 } },
  bandeja: { ancho: 1280, alto: 720, movil: { ancho: 390, alto: 720 } },
  cliente: { ancho: 390, alto: 499, movil: null },
};

export type Escena = keyof typeof MEDIDAS;

/** Captura del producto en el tema actual, con su recorte de móvil si lo tiene (design §4.0). */
@Component({
  selector: 'app-captura',
  template: `
    <picture class="captura">
      @if (medidas().movil; as movil) {
        <source media="(max-width: 40rem)" [attr.srcset]="ruta('-movil')" [attr.width]="movil.ancho" [attr.height]="movil.alto" />
      }
      <img
        [attr.loading]="principal() ? 'eager' : 'lazy'"
        [attr.fetchpriority]="principal() ? 'high' : null"
        [attr.width]="medidas().ancho"
        [attr.height]="medidas().alto"
        [attr.src]="ruta()"
        [attr.alt]="alt()" />
    </picture>
  `,
})
export class Captura {
  readonly escena = input.required<Escena>();
  readonly oscuro = input.required<boolean>();
  readonly alt = input.required<string>();
  /** La que se ve al abrir la página: se pide ya; el resto, al acercarse. */
  readonly principal = input(false);
  protected readonly medidas = computed(() => MEDIDAS[this.escena()]);

  protected ruta(variante = ''): string {
    return `/capturas/${this.escena()}${variante}-${this.oscuro() ? 'oscuro' : 'claro'}.webp`;
  }
}
