// Experimento 4: volumen de datos e índices (issues #195 y #229; spec incidents/014). Una operación por ejecución, como
// el experimento 1 (run.sh las lanza de una en una, con reposo entre medias), con el kit común.
//
//   OPERATION=inbox_department  una de operations.json
//   MODE=measure                10 VUs, 30 s de calentamiento y 2 min de medida, pacing de 1 s
//   MODE=smoke                  1 VU, 10 s de medida sin calentamiento
//   C5_INCIDENT_ID, DEPARTMENT_ID, CATEGORY_ID, REFERENCE_DATE   los pone run.sh (kit/prepare.mjs)
//
// El alta (create_incident) repite la de exp1-baseline/baseline.js: ese fichero no se toca (el experimento 1 queda como
// está) y no se puede importar, porque ejecuta su configuración al cargarse.
import exec from 'k6/execution';
import { accountFor, accountSet } from '../kit/accounts.mjs';
import { loginAll, tokenFor } from '../kit/auth.js';
import { config } from '../kit/config.js';
import { queryString, request } from '../kit/http.js';
import * as op from '../kit/operations.js';
import { paced } from '../kit/pacing.js';
import { buildOptions, phased } from '../kit/scenarios.mjs';
import { handleSummaryTo } from '../kit/summary.js';
import {
  CENTER_BOX, CITY_BOX, DEEP_PAGE_SIZES, deepPages, inboxParams, MAP_LIMIT, mineFilters, mineParams,
} from './variants.mjs';

const OPERATION = __ENV.OPERATION;
const SMOKE = config.mode === 'smoke';
const VUS = SMOKE ? 1 : 10;
const WARMUP = SMOKE ? 0 : '30s';
const MEASURE = SMOKE ? '10s' : '2m';
const MEASURE_OFFSET = 5000; // como en exp1-baseline: el calentamiento y la medida no repiten celdas del alta

const env = () => ({
  c5IncidentId: __ENV.C5_INCIDENT_ID, departmentId: __ENV.DEPARTMENT_ID, categoryId: __ENV.CATEGORY_ID,
  referenceDate: __ENV.REFERENCE_DATE,
});
const need = (name, value) => {
  if (!value) throw new Error(`Falta ${name}: lo pone run.sh con kit/prepare.mjs (¿la condición declara seedC5?)`);
  return value;
};

const inbox = operation => d => op.staffInbox(tokenFor(d.tokens, 'operator'), d.inbox[operation], operation);
const mine = operation => d => {
  const own = accountFor(d.mine, __VU);
  op.myIncidents(tokenFor(d.tokens, 'citizen'), mineParams(operation, own), operation);
};

const RUNNERS = {
  inbox_default: inbox('inbox_default'),
  inbox_filtered: inbox('inbox_filtered'),
  inbox_cursor: inbox('inbox_cursor'),
  inbox_department: inbox('inbox_department'),
  map_center: d => op.incidentMap(tokenFor(d.tokens, 'operator'), CENTER_BOX, MAP_LIMIT, 'map_center'),
  map_city: d => op.incidentMap(tokenFor(d.tokens, 'operator'), CITY_BOX, MAP_LIMIT, 'map_city'),
  mine_filtered_desc: mine('mine_filtered_desc'),
  mine_filtered_asc: mine('mine_filtered_asc'),
  mine_deep: mine('mine_deep'),
  attachments_first: d => op.incidentAttachments(tokenFor(d.tokens, 'operator'), d.c5IncidentId, undefined, 'attachments_first'),
  attachments_cursor: d => op.incidentAttachments(tokenFor(d.tokens, 'operator'), d.c5IncidentId, d.c5Cursors.attachments, 'attachments_cursor'),
  comments_first: d => op.incidentComments(tokenFor(d.tokens, 'operator'), d.c5IncidentId, undefined, 'comments_first'),
  comments_cursor: d => op.incidentComments(tokenFor(d.tokens, 'operator'), d.c5IncidentId, d.c5Cursors.comments, 'comments_cursor'),
  create_incident: d => op.createIncident(tokenFor(d.tokens, 'citizen'),
    newIncident(d.categories, exec.scenario.iterationInTest + (exec.scenario.name.endsWith('_measure') ? MEASURE_OFFSET : 0))),
};

if (!RUNNERS[OPERATION]) throw new Error(`OPERATION no válida: "${OPERATION}" (${Object.keys(RUNNERS).join(', ')})`);

const scenarios = phased(OPERATION, {
  vus: VUS, warmup: WARMUP, measure: MEASURE, exec: 'run',
  tags: { experiment: config.experiment, condition: config.condition, repetition: config.repetition },
});

export const options = buildOptions({ scenarios, operations: [OPERATION] });
options.thresholds['http_req_failed{operation:setup}'] = [{ threshold: 'rate==0', abortOnFail: false }];

function newIncident(categories, n) {
  // Igual que exp1-baseline: 10.000 posiciones repartidas por un rectángulo de unos 9 × 9 km, sin aleatoriedad
  const cell = (n * 7919) % 10000;
  const lat = 36.68 + Math.floor(cell / 100) * 0.0008;
  const lon = -4.47 + (cell % 100) * 0.001;
  return {
    title: `Incidencia de la prueba de carga ${n}`,
    description: 'Farola apagada en la acera; creada por el experimento 4 (k6)',
    categoryId: categories[n % categories.length],
    latitude: Number(lat.toFixed(6)),
    longitude: Number(lon.toFixed(6)),
    locationSource: 'MAP',
  };
}

// Una página de un listado en la preparación (operation=setup, no se mide). Falla si no es un 200 con la lista.
function setupPage(token, path, params, name) {
  const response = request('GET', path, { token, query: queryString(params), operation: 'setup', name });
  if (response.status !== 200) throw new Error(`No se pudo leer ${name} en la preparación (HTTP ${response.status})`);
  return response.json();
}

// El pageToken de una página profunda: se avanza hasta DEEP_MAX_ROWS filas y se queda el último que dio la lista, sin pasarse
// del final. Con tamaños de página decrecientes: con pocas incidencias por ciudadano (1.000 en total) solo sirve uno pequeño
function deepToken(token, params) {
  for (const pageSize of DEEP_PAGE_SIZES) {
    let pageToken;
    for (let i = 0; i < deepPages(pageSize); i++) {
      const page = setupPage(token, '/api/v1/incidents', Object.assign({ reporter: 'me', pageSize, pageToken }, params),
        '/api/v1/incidents?reporter=me');
      if (!page.nextPageToken) break;
      pageToken = page.nextPageToken;
    }
    if (pageToken) return pageToken;
  }
  throw new Error('El ciudadano tiene una sola incidencia: no hay página profunda para mine_deep');
}

export function setup() {
  const accounts = accountSet(config.accounts);
  const tokens = loginAll(accounts);
  const data = { accounts, tokens, categories: [], inbox: {}, mine: [], c5IncidentId: null, c5Cursors: {} };
  const e = env();

  if (OPERATION === 'create_incident') data.categories = op.activeCategoryIds();

  if (OPERATION.startsWith('inbox_')) {
    const base = { categoryId: e.categoryId, referenceDate: e.referenceDate, departmentId: e.departmentId };
    if (OPERATION === 'inbox_filtered') need('CATEGORY_ID y REFERENCE_DATE', e.categoryId && e.referenceDate);
    if (OPERATION === 'inbox_department') need('DEPARTMENT_ID', e.departmentId);
    if (OPERATION === 'inbox_cursor') {
      const first = setupPage(tokens.operator[0], '/api/v1/search/incidents', {}, '/api/v1/search/incidents');
      base.pageToken = need('la segunda página de la bandeja (¿hay más de una página de incidencias abiertas?)', first.nextPageToken);
    }
    data.inbox[OPERATION] = inboxParams(OPERATION, base);
  }

  if (OPERATION.startsWith('mine_')) {
    data.mine = tokens.citizen.map(token => {
      if (OPERATION === 'mine_deep') return { deepToken: deepToken(token, { sort: 'createdAtDesc' }) };
      return { filters: mineFilters(setupPage(token, '/api/v1/incidents', { reporter: 'me', pageSize: 1 }, '/api/v1/incidents?reporter=me')) };
    });
  }

  if (OPERATION.startsWith('attachments_') || OPERATION.startsWith('comments_')) {
    data.c5IncidentId = need('C5_INCIDENT_ID', e.c5IncidentId);
    for (const kind of ['attachments', 'comments']) {
      if (!OPERATION.startsWith(kind)) continue;
      const first = setupPage(tokens.operator[0], `/api/v1/incidents/${data.c5IncidentId}/${kind}`, { pageSize: 20 },
        `/api/v1/incidents/{id}/${kind}`);
      if (OPERATION.endsWith('_cursor')) {
        data.c5Cursors[kind] = need(`la segunda página de ${kind} (¿se sembró C5?)`, first.nextPageToken);
      } else if (!Array.isArray(first.items) || first.items.length === 0) {
        throw new Error(`La incidencia ${data.c5IncidentId} no tiene ${kind}: ¿la condición declara seedC5?`);
      }
    }
  }
  return data;
}

export function run(data) {
  paced(1, () => RUNNERS[OPERATION](data));
}

export const handleSummary = handleSummaryTo(config.resultsDir);
