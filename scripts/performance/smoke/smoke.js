// Prueba de humo del entorno de observabilidad (spec shared/001, criterio 13; DD-007). No es el kit de la #237: solo
// comprueba que las métricas del cliente (k6, por remote write) y las del servidor (Micrometer) se ven juntas en
// Grafana, y deja un X-Request-ID para buscar sus líneas en los logs.
//
//   docker compose --profile app --profile observability up -d
//   docker compose --profile loadtest run --rm k6 run /scripts/smoke/smoke.js
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://backend:8080';

export const options = {
  vus: 1,
  duration: '10s',
  // Solo 5xx y errores de red cuentan como fallo HTTP (DD-007, sli_error_rate)
  thresholds: { http_req_failed: ['rate<0.01'] },
};

// Usuario de ejemplo del perfil dev. setup() se ejecuta una sola vez y no escribe ningún token. Para demostrar la
// correlación por requestId, crea una incidencia y una cuenta de ciudadano de usar y tirar que la pide: el backend
// escribe entonces su aviso de acceso denegado, y su X-Request-ID se busca en los logs.
const JSON_HEADERS = { 'Content-Type': 'application/json' };

// Solo 5xx y errores de red cuentan en http_req_failed. Va en el contexto de inicio para que valga en setup() y en
// cada usuario virtual (spec shared/002)
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 499 }));

function login(email, password) {
  const response = http.post(`${BASE_URL}/api/v1/auth/login`, JSON.stringify({ email, password }),
    { headers: JSON_HEADERS, tags: { operation: 'login' } });
  check(response, { 'login 200': r => r.status === 200 });
  return response.json('accessToken');
}

export function setup() {
  const token = login('ciudadano@urbanpulse.dev', 'urbanpulse-dev');
  const incident = http.post(`${BASE_URL}/api/v1/incidents`,
    JSON.stringify({ title: 'Prueba de humo', latitude: 36.7196, longitude: -4.4214, locationSource: 'MAP' }),
    { headers: Object.assign({ Authorization: `Bearer ${token}` }, JSON_HEADERS), tags: { operation: 'setup' } });
  check(incident, { 'alta 201': r => r.status === 201 });

  const email = `humo-${Date.now()}@urbanpulse.dev`;
  http.post(`${BASE_URL}/api/v1/auth/register`, JSON.stringify({ email, password: 'prueba-de-humo', fullName: 'Prueba de humo' }),
    { headers: JSON_HEADERS, tags: { operation: 'setup' } });
  const other = login(email, 'prueba-de-humo');
  const denied = http.get(`${BASE_URL}/api/v1/incidents/${incident.json('id')}`,
    { headers: { Authorization: `Bearer ${other}` }, tags: { operation: 'setup' } });
  check(denied, { 'incidencia ajena 404': r => r.status === 404 });
  console.log(`X-Request-ID para buscar en los logs: ${denied.headers['X-Request-Id']}`);
  return { token };
}

export default function (data) {
  const auth = { headers: { Authorization: `Bearer ${data.token}` } };
  check(http.get(`${BASE_URL}/api/v1/incidents?reporter=me`, Object.assign({ tags: { operation: 'my_incidents' } }, auth)),
    { 'my_incidents 200': r => r.status === 200 });
  check(http.get(`${BASE_URL}/api/v1/notifications`, Object.assign({ tags: { operation: 'notifications' } }, auth)),
    { 'notifications 200': r => r.status === 200 });
}
