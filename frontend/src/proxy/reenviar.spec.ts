import { reenviar } from './reenviar';

type Captura = { peticion?: Request };

function falsoFetch(captura: Captura, respuesta: Response): typeof fetch {
  return ((entrada: Request) => {
    captura.peticion = entrada;
    return Promise.resolve(respuesta);
  }) as unknown as typeof fetch;
}

describe('reenviar (proxy de /api hacia la API)', () => {
  it('reenvía método, ruta, query, cuerpo y Cookie a la API', async () => {
    const captura: Captura = {};
    const entrada = new Request('https://resolvo.pages.dev/api/sesion/refresh?x=1', {
      method: 'POST',
      headers: { cookie: 'refresh=abc', 'content-type': 'application/json' },
      body: '{"a":1}',
    });

    await reenviar(entrada, 'https://api.onrender.com', falsoFetch(captura, new Response('{}')));

    const enviada = captura.peticion!;
    expect(enviada.url).toBe('https://api.onrender.com/api/sesion/refresh?x=1');
    expect(enviada.method).toBe('POST');
    expect(enviada.headers.get('cookie')).toBe('refresh=abc');
    expect(await enviada.text()).toBe('{"a":1}');
  });

  it('devuelve estado, cuerpo y Set-Cookie tal cual los da la API', async () => {
    const respuesta = new Response('{"access":"t"}', {
      status: 201,
      headers: { 'set-cookie': 'refresh=zzz; Path=/api/sesion; HttpOnly; Secure; SameSite=Lax' },
    });

    const salida = await reenviar(
      new Request('https://resolvo.pages.dev/api/sesion', { method: 'POST', body: '{}' }),
      'https://api.onrender.com',
      falsoFetch({}, respuesta),
    );

    expect(salida.status).toBe(201);
    expect(salida.headers.get('set-cookie')).toBe(
      'refresh=zzz; Path=/api/sesion; HttpOnly; Secure; SameSite=Lax',
    );
    expect(await salida.json()).toEqual({ access: 't' });
  });

  it('no sigue redirecciones: las devuelve al navegador', async () => {
    const captura: Captura = {};
    await reenviar(
      new Request('https://resolvo.pages.dev/api/tickets'),
      'https://api.onrender.com',
      falsoFetch(captura, new Response(null, { status: 302, headers: { location: '/otra' } })),
    );

    expect(captura.peticion!.redirect).toBe('manual');
  });

  it('tolera una barra final en API_ORIGIN', async () => {
    const captura: Captura = {};
    await reenviar(
      new Request('https://resolvo.pages.dev/api/salud'),
      'https://api.onrender.com/',
      falsoFetch(captura, new Response('{}')),
    );

    expect(captura.peticion!.url).toBe('https://api.onrender.com/api/salud');
  });

  it('responde 500 con un error claro si API_ORIGIN no está configurado', async () => {
    const salida = await reenviar(
      new Request('https://resolvo.pages.dev/api/salud'),
      undefined,
      falsoFetch({}, new Response('{}')),
    );

    expect(salida.status).toBe(500);
    expect(await salida.json()).toEqual({ error: 'api-origin-no-configurado' });
  });

  describe('IP del cliente firmada', () => {
    const entradaDesde = (cabeceras: Record<string, string>) =>
      new Request('https://resolvo.pages.dev/api/sesion', { method: 'POST', body: '{}', headers: cabeceras });

    it('con secreto envia la IP real en X-Cliente-Ip y el secreto en X-Resolvo-Proxy', async () => {
      const captura: Captura = {};

      await reenviar(
        entradaDesde({ 'cf-connecting-ip': '203.0.113.9' }),
        'https://api.onrender.com',
        falsoFetch(captura, new Response('{}')),
        'secreto-de-prueba',
      );

      expect(captura.peticion!.headers.get('x-cliente-ip')).toBe('203.0.113.9');
      expect(captura.peticion!.headers.get('x-resolvo-proxy')).toBe('secreto-de-prueba');
    });

    it('descarta lo que el navegador mande en X-Cliente-Ip y X-Resolvo-Proxy', async () => {
      const captura: Captura = {};

      await reenviar(
        entradaDesde({
          'cf-connecting-ip': '203.0.113.9',
          'x-cliente-ip': '1.2.3.4',
          'x-resolvo-proxy': 'adivinado',
        }),
        'https://api.onrender.com',
        falsoFetch(captura, new Response('{}')),
        'secreto-de-prueba',
      );

      expect(captura.peticion!.headers.get('x-cliente-ip')).toBe('203.0.113.9');
      expect(captura.peticion!.headers.get('x-resolvo-proxy')).toBe('secreto-de-prueba');
    });

    it('sin secreto configurado no firma nada y borra las cabeceras que vengan de fuera', async () => {
      const captura: Captura = {};

      await reenviar(
        entradaDesde({
          'cf-connecting-ip': '203.0.113.9',
          'x-cliente-ip': '1.2.3.4',
          'x-resolvo-proxy': 'adivinado',
        }),
        'https://api.onrender.com',
        falsoFetch(captura, new Response('{}')),
      );

      expect(captura.peticion!.headers.has('x-cliente-ip')).toBe(false);
      expect(captura.peticion!.headers.has('x-resolvo-proxy')).toBe(false);
    });

    it('sin CF-Connecting-IP no envia X-Cliente-Ip ni el secreto', async () => {
      const captura: Captura = {};

      await reenviar(
        entradaDesde({ 'x-cliente-ip': '1.2.3.4' }),
        'https://api.onrender.com',
        falsoFetch(captura, new Response('{}')),
        'secreto-de-prueba',
      );

      expect(captura.peticion!.headers.has('x-cliente-ip')).toBe(false);
      expect(captura.peticion!.headers.has('x-resolvo-proxy')).toBe(false);
    });
  });

  describe('endurecimiento del proxy', () => {
    it('rechaza con 400 rutas fuera de /api o con traversal codificado', async () => {
      const fetchEspia = vi.fn();
      const rutas = [
        'https://resolvo.pages.dev/admin',
        'https://resolvo.pages.dev/api/%2e%2e/secreto',
        'https://resolvo.pages.dev/api/tickets/..%2fadmin',
        'https://resolvo.pages.dev/api/tickets/%5cadmin',
      ];

      for (const ruta of rutas) {
        const salida = await reenviar(
          new Request(ruta),
          'https://api.onrender.com',
          fetchEspia as unknown as typeof fetch,
        );
        expect(salida.status).toBe(400);
        expect(await salida.json()).toEqual({ error: 'ruta-invalida' });
      }
      expect(fetchEspia).not.toHaveBeenCalled();
    });

    it('descarta cabeceras X-Forwarded-* y Forwarded enviadas por el cliente', async () => {
      const captura: Captura = {};
      const entrada = new Request('https://resolvo.pages.dev/api/tickets', {
        headers: {
          'x-forwarded-for': '1.2.3.4',
          'x-forwarded-host': 'evil.example',
          'x-forwarded-proto': 'http',
          forwarded: 'for=1.2.3.4',
          'x-real-ip': '1.2.3.4',
        },
      });

      await reenviar(entrada, 'https://api.onrender.com', falsoFetch(captura, new Response('{}')));

      const cabeceras = captura.peticion!.headers;
      expect(cabeceras.has('x-forwarded-for')).toBe(false);
      expect(cabeceras.has('x-forwarded-host')).toBe(false);
      expect(cabeceras.has('x-forwarded-proto')).toBe(false);
      expect(cabeceras.has('forwarded')).toBe(false);
      expect(cabeceras.has('x-real-ip')).toBe(false);
    });

    it('devuelve 502 JSON con cabeceras defensivas si el origen no responde', async () => {
      const fallo = (() => Promise.reject(new TypeError('red'))) as unknown as typeof fetch;

      const salida = await reenviar(
        new Request('https://resolvo.pages.dev/api/salud'),
        'https://api.onrender.com',
        fallo,
      );

      expect(salida.status).toBe(502);
      expect(await salida.json()).toEqual({ error: 'api-no-disponible' });
      expect(salida.headers.get('x-content-type-options')).toBe('nosniff');
      expect(salida.headers.get('cache-control')).toBe('no-store');
    });
  });
});
