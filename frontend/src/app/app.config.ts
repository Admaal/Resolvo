import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, withNavigationErrorHandler } from '@angular/router';
import { authInterceptor } from './core/auth.interceptor';
import { recargarSiFaltaUnChunk } from './core/recarga-chunks';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(
      routes,
      withNavigationErrorHandler((fallo) =>
        recargarSiFaltaUnChunk(fallo.error, sessionStorage, () => location.reload(), Date.now()),
      ),
    ),
    provideHttpClient(withInterceptors([authInterceptor])),
  ],
};
