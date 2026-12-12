// Peticiones del kit (spec shared/002, decisiones 2 a 4). Solo para k6.
import http from 'k6/http';
import { config } from './config.js';

// Solo los 5xx y los errores de red cuentan en http_req_failed (DD-007, sli_error_rate). Al importarse, esto corre en
// el contexto de inicio, así que vale para setup() y para cada usuario virtual.
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }));

const JSON_HEADERS = { 'Content-Type': 'application/json' };

/**
 * Una petición etiquetada. `operation` es la del DD-007 (o setup, que no se mide) y `name` la ruta como plantilla, sin
 * ids (riesgo R-3): k6 agrupa por ella y el kit no manda la etiqueta url. El token va solo en la cabecera.
 */
export function request(method, path, { token, body, operation, name, query } = {}) {
  if (!operation || !name) throw new Error(`Petición sin operation o name: ${method} ${path}`);
  const headers = Object.assign({}, body === undefined ? {} : JSON_HEADERS, token ? { Authorization: `Bearer ${token}` } : {});
  const url = `${config.baseUrl}${path}${query ? `?${query}` : ''}`;
  const payload = body === undefined ? null : JSON.stringify(body);
  return http.request(method, url, payload, { headers, tags: { operation, name } });
}

/** Cadena de consulta a partir de un objeto; los arrays se repiten (statuses=A&statuses=B). */
export function queryString(params) {
  const parts = [];
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue;
    for (const v of Array.isArray(value) ? value : [value]) parts.push(`${encodeURIComponent(key)}=${encodeURIComponent(v)}`);
  }
  return parts.join('&');
}
