// Experimento 1: línea base de una operación (spec shared/002, decisiones 11 a 13; DD-007, paso 6).
//
//   OPERATION=staff_inbox  una de las ocho del DD-007; run.sh las ejecuta de una en una, con reposo entre medias
//   MODE=measure           10 VUs, 30 s de calentamiento y 2 min de medida, pacing de 1 s (5 s en validate_incident)
//   MODE=smoke             1 VU, 10 s de medida sin calentamiento: el humo del CI
//   ACCOUNTS=volume|dev    cuentas generadas de la base de referencia, o las del perfil dev (humo)
import exec from 'k6/execution';
import { accountFor, accountSet } from '../kit/accounts.mjs';
import { loginAll, tokenFor } from '../kit/auth.js';
import { config } from '../kit/config.js';
import { request } from '../kit/http.js';
import * as op from '../kit/operations.js';
import { paced } from '../kit/pacing.js';
import { buildOptions, phased, seconds } from '../kit/scenarios.mjs';
import { handleSummaryTo } from '../kit/summary.js';

const OPERATION = __ENV.OPERATION;
const SMOKE = config.mode === 'smoke';
const VUS = SMOKE ? 1 : 10;
const WARMUP = SMOKE ? 0 : '30s';
const MEASURE = SMOKE ? '10s' : '2m';
// validate_incident gasta una incidencia en REPORTED por llamada: más despacio, para no agotarlas (decisión 12)
const PACING_SECONDS = OPERATION === 'validate_incident' ? 5 : 1;
// Caja fija de 0,5° por eje centrada en Málaga (36.7213, -4.4214): el máximo que admite el mapa
// (IncidentMapService.MAX_SPAN_DEGREES, comparado en decimal). Límite de 500 puntos
const MALAGA_BOX = { minLatitude: 36.4713, maxLatitude: 36.9713, minLongitude: -4.6714, maxLongitude: -4.1714 };
const NOT_FOUND_ID = 999999999;
// newIncident usa la celda (n · 7919) mod 10000, que es una biyección de n mod 10000 (7919 y 10000 son coprimos). Con
// la medida desplazada 5000, el calentamiento (unas 300 altas) y la medida (unas 1.200) caen en celdas distintas.
// Un múltiplo de 10000 (como 100000) no desplazaría nada.
const MEASURE_OFFSET = 5000;

const RUNNERS = {
  login: d => {
    const account = accountFor(d.accounts.citizen, __VU);
    op.login(account.email, account.password);
  },
  my_incidents: d => op.myIncidents(tokenFor(d.tokens, 'citizen')),
  incident_detail: d => {
    const ids = accountFor(d.ownIds, __VU);
    op.incidentDetail(tokenFor(d.tokens, 'citizen'), ids[exec.vu.iterationInScenario % ids.length]);
  },
  notifications: d => op.notifications(tokenFor(d.tokens, 'citizen')),
  staff_inbox: d => op.staffInbox(tokenFor(d.tokens, 'operator')),
  incident_map: d => op.incidentMap(tokenFor(d.tokens, 'operator'), MALAGA_BOX, 500),
  // El calentamiento y la medida no repiten posiciones: la medida empieza en MEASURE_OFFSET
  create_incident: d => op.createIncident(tokenFor(d.tokens, 'citizen'),
    newIncident(d.categories, exec.scenario.iterationInTest + (exec.scenario.name.endsWith('_measure') ? MEASURE_OFFSET : 0))),
  validate_incident: d => {
    const index = reportedIndex();
    if (index >= d.reported.length) {
      exec.test.abort(`validate_incident: se han acabado las incidencias en REPORTED (${d.reported.length}). ` +
        'Restaura la base de referencia o baja el pacing');
    }
    op.validateIncident(tokenFor(d.tokens, 'operator'), d.reported[index]);
  },
};

if (!RUNNERS[OPERATION]) throw new Error(`OPERATION no válida: "${OPERATION}" (${Object.keys(RUNNERS).join(', ')})`);

const scenarios = phased(OPERATION, {
  vus: VUS, warmup: WARMUP, measure: MEASURE, exec: 'run',
  tags: { experiment: config.experiment, condition: config.condition, repetition: config.repetition },
});

export const options = buildOptions({ scenarios, operations: [OPERATION] });
// La preparación no se mide, pero un 5xx en ella invalida la repetición; su 404 a propósito no cuenta (criterio 2)
options.thresholds['http_req_failed{operation:setup}'] = [{ threshold: 'rate==0', abortOnFail: false }];

// Índice de la incidencia en REPORTED de esta iteración: el calentamiento usa las primeras y la medida, las siguientes
function reportedIndex() {
  if (exec.scenario.name.endsWith('_warmup')) return exec.scenario.iterationInTest;
  const warmupSlots = VUS * (Math.ceil(seconds(WARMUP) / PACING_SECONDS) + 1);
  return warmupSlots + exec.scenario.iterationInTest;
}

function newIncident(categories, n) {
  // Posición repartida por un rectángulo de unos 9 × 9 km sobre Málaga, sin aleatoriedad (repetible): 10.000 posiciones
  // distintas, separadas unos 90 m, para que las altas no se amontonen sobre las mismas incidencias cercanas y la
  // detección de duplicados en segundo plano (radio de 100 m) no crezca de forma artificial durante la medida
  const cell = (n * 7919) % 10000;
  const lat = 36.68 + Math.floor(cell / 100) * 0.0008;
  const lon = -4.47 + (cell % 100) * 0.001;
  return {
    title: `Incidencia de la prueba de carga ${n}`,
    description: 'Farola apagada en la acera; creada por el experimento 1 (k6)',
    categoryId: categories[n % categories.length],
    latitude: Number(lat.toFixed(6)),
    longitude: Number(lon.toFixed(6)),
    locationSource: 'MAP',
  };
}

export function setup() {
  const accounts = accountSet(config.accounts);
  const tokens = loginAll(accounts);
  // Una incidencia que no existe: el 404 no cuenta como error HTTP (expectedStatuses 200-499; criterio 2)
  const missing = request('GET', `/api/v1/incidents/${NOT_FOUND_ID}`,
    { token: tokens.citizen[0], operation: 'setup', name: '/api/v1/incidents/{id}' });
  if (missing.status !== 404) throw new Error(`Se esperaba 404 para una incidencia inexistente y llegó ${missing.status}`);

  const categories = op.activeCategoryIds();
  const data = { accounts, tokens, categories, ownIds: [], reported: [] };
  if (OPERATION === 'incident_detail') {
    data.ownIds = tokens.citizen.map((token, i) => {
      let ids = op.collectIds(token, '/api/v1/incidents', { reporter: 'me' }, 50, '/api/v1/incidents?reporter=me');
      if (ids.length === 0 && SMOKE) {
        // En el humo la base es la de desarrollo, que puede estar vacía
        const created = request('POST', '/api/v1/incidents', {
          token, body: newIncident(categories, i), operation: 'setup', name: '/api/v1/incidents' });
        ids = [created.json('id')];
      }
      if (ids.length === 0) throw new Error(`El ciudadano ${i + 1} no tiene incidencias en la base de referencia`);
      return ids;
    });
  }
  if (OPERATION === 'validate_incident') {
    if (SMOKE) {
      for (let i = 0; i < 5; i++) {
        request('POST', '/api/v1/incidents', { token: tokens.citizen[0], body: newIncident(categories, i),
          operation: 'setup', name: '/api/v1/incidents' });
      }
    }
    data.reported = op.collectIds(tokens.operator[0], '/api/v1/search/incidents', { statuses: 'REPORTED' }, 5000,
      '/api/v1/search/incidents');
  }
  return data;
}

export function run(data) {
  paced(PACING_SECONDS, () => RUNNERS[OPERATION](data));
}

export const handleSummary = handleSummaryTo(config.resultsDir);
