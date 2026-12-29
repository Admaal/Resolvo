const CABECERAS_ERROR = {
  'x-content-type-options': 'nosniff',
  'cache-control': 'no-store',
};

const CABECERAS_DESCARTADAS = [
  'host',
  'x-cliente-ip',
  'x-resolvo-proxy',
  'x-forwarded-for',
  'x-forwarded-host',
  'x-forwarded-proto',
  'forwarded',
  'x-real-ip',
];

/**
 * Reenvía una petición de /api del origen de Pages a la API (Render).
 * Así la SPA y la API comparten origen: no hay CORS y la cookie de refresh
 * sigue siendo SameSite=Lax y Path=/api/sesion.
 */
export async function reenviar(
  entrada: Request,
  apiOrigin: string | undefined,
  fetchImpl: typeof fetch = fetch,
  secreto?: string,
): Promise<Response> {
  if (!apiOrigin) {
    return Response.json({ error: 'api-origin-no-configurado' }, { status: 500, headers: CABECERAS_ERROR });
  }

  const origen = apiOrigin.replace(/\/+$/, '');
  const url = new URL(entrada.url);
  const rutaValida =
    (url.pathname === '/api' || url.pathname.startsWith('/api/')) && !/(\.\.|%2e|%2f|%5c)/i.test(url.pathname);
  if (!rutaValida) {
    return Response.json({ error: 'ruta-invalida' }, { status: 400, headers: CABECERAS_ERROR });
  }

  const destino = `${origen}${url.pathname}${url.search}`;

  const headers = new Headers(entrada.headers);
  // Entre zonas de Cloudflare, CF-Connecting-IP llega a la API como la IP del Worker, la misma para
  // todos. La IP real viaja en X-Cliente-Ip, firmada con un secreto que solo conocen este proxy y la
  // API; lo que mande el navegador en esas cabeceras o en X-Forwarded-* se descarta.
  for (const cabecera of CABECERAS_DESCARTADAS) {
    headers.delete(cabecera);
  }
  const ipDelCliente = entrada.headers.get('cf-connecting-ip');
  if (secreto && ipDelCliente) {
    headers.set('x-cliente-ip', ipDelCliente);
    headers.set('x-resolvo-proxy', secreto);
  }

  const conCuerpo = entrada.method !== 'GET' && entrada.method !== 'HEAD';
  const peticion = new Request(destino, {
    method: entrada.method,
    headers,
    body: conCuerpo ? entrada.body : null,
    redirect: 'manual',
    ...(conCuerpo ? { duplex: 'half' } : {}),
  } as RequestInit);

  try {
    return await fetchImpl(peticion);
  } catch {
    return Response.json({ error: 'api-no-disponible' }, { status: 502, headers: CABECERAS_ERROR });
  }
}
