// Las operaciones del DD-007 (7.2), cada una con sus respuestas esperadas (spec shared/002, decisión 3). Solo para k6.
// Un 4xx inesperado no cuenta como error HTTP, pero falla su check: es un fallo funcional (sli_functional_failures).
import { check } from 'k6';
import { loginOnce } from './auth.js';
import { queryString, request } from './http.js';

function json(response, path) {
  try {
    return response.json(path);
  } catch (e) {
    return undefined;
  }
}

function verify(response, operation, expectations) {
  const named = {};
  for (const [label, fn] of Object.entries(expectations)) named[`${operation}: ${label}`] = fn;
  check(response, named, { operation });
  return response;
}

const isPage = r => r.status === 200 && Array.isArray(json(r, 'items'));

export function login(email, password) {
  return verify(loginOnce(email, password, 'login'), 'login', {
    '200 con accessToken': r => r.status === 200 && typeof json(r, 'accessToken') === 'string',
  });
}

// El último parámetro de las lecturas con variantes es la etiqueta `operation`: el experimento 1 usa la de siempre y el 4
// (volumen) una por variante, para medirlas por separado (slo.mjs, VOLUME_OPERATIONS)
export function myIncidents(token, params = {}, operation = 'my_incidents') {
  return verify(request('GET', '/api/v1/incidents', {
    token, query: queryString(Object.assign({ reporter: 'me' }, params)), operation, name: '/api/v1/incidents?reporter=me',
  }), operation, { '200 con items': isPage });
}

export function incidentDetail(token, id) {
  return verify(request('GET', `/api/v1/incidents/${id}`, {
    token, operation: 'incident_detail', name: '/api/v1/incidents/{id}',
  }), 'incident_detail', { '200 con la incidencia pedida': r => r.status === 200 && json(r, 'id') === id });
}

export function notifications(token) {
  return verify(request('GET', '/api/v1/notifications', {
    token, operation: 'notifications', name: '/api/v1/notifications',
  }), 'notifications', { '200 con items': isPage });
}

export function staffInbox(token, params = {}, operation = 'staff_inbox') {
  return verify(request('GET', '/api/v1/search/incidents', {
    token, query: queryString(params), operation, name: '/api/v1/search/incidents',
  }), operation, { '200 con items': isPage });
}

export function incidentMap(token, box, limit = 500, operation = 'incident_map') {
  return verify(request('GET', '/api/v1/search/map-incidents', {
    token, query: queryString(Object.assign({}, box, { limit })), operation, name: '/api/v1/search/map-incidents',
  }), operation, {
    '200 con items y truncated': r => r.status === 200 && Array.isArray(json(r, 'items')) && typeof json(r, 'truncated') === 'boolean',
  });
}

/** Adjuntos de una incidencia, una página (C5). `operation` es attachments_first o attachments_cursor. */
export function incidentAttachments(token, id, pageToken, operation = 'attachments_first') {
  return verify(request('GET', `/api/v1/incidents/${id}/attachments`, {
    token, query: queryString({ pageSize: 20, pageToken }), operation, name: '/api/v1/incidents/{id}/attachments',
  }), operation, { '200 con items': isPage });
}

/** Comentarios de una incidencia, una página (C5). `operation` es comments_first o comments_cursor. */
export function incidentComments(token, id, pageToken, operation = 'comments_first') {
  return verify(request('GET', `/api/v1/incidents/${id}/comments`, {
    token, query: queryString({ pageSize: 20, pageToken }), operation, name: '/api/v1/incidents/{id}/comments',
  }), operation, { '200 con items': isPage });
}

export function createIncident(token, body) {
  return verify(request('POST', '/api/v1/incidents', {
    token, body, operation: 'create_incident', name: '/api/v1/incidents',
  }), 'create_incident', { '201 con Location': r => r.status === 201 && !!r.headers.Location });
}

export function validateIncident(token, id, reason = 'Validada en la prueba de carga') {
  return verify(request('POST', `/api/v1/incidents/${id}:validate`, {
    token, body: { reason }, operation: 'validate_incident', name: '/api/v1/incidents/{id}:validate',
  }), 'validate_incident', { '200 y VALIDATED': r => r.status === 200 && json(r, 'status') === 'VALIDATED' });
}

// ---------------------------------------------------------------- preparación (operation=setup, no se mide)

/** Ids de todas las páginas de un listado paginado por cursor, hasta `max`. */
export function collectIds(token, path, params, max, name) {
  const ids = [];
  let pageToken;
  do {
    const response = request('GET', path, {
      token, query: queryString(Object.assign({}, params, { pageSize: 100, pageToken })), operation: 'setup', name,
    });
    if (response.status !== 200) throw new Error(`No se pudo leer ${name} en la preparación (HTTP ${response.status})`);
    const items = json(response, 'items');
    if (!Array.isArray(items)) throw new Error(`${name} respondió 200 sin la lista items: ¿ha cambiado el contrato?`);
    for (const item of items) ids.push(item.id);
    pageToken = json(response, 'nextPageToken') || undefined;
  } while (pageToken && ids.length < max);
  return ids.slice(0, max);
}

export function activeCategoryIds() {
  const response = request('GET', '/api/v1/categories', { operation: 'setup', name: '/api/v1/categories' });
  if (response.status !== 200) throw new Error(`No se pudieron leer las categorías (HTTP ${response.status})`);
  return response.json().filter(c => c.active !== false).map(c => c.id);
}
