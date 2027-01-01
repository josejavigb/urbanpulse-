// Experimento 3 (pico de altas, #239): del perfil a los escenarios de k6 y al calendario de fases. Módulo puro: lo
// importan k6 (exp3-spike/spike.js) y Node (spike-analysis.mjs). La validación del perfil es la de buildScenarioPlan.
import { buildScenarioPlan } from './scenarios.mjs';

export const SPIKE_OPERATIONS = Object.freeze({ create: 'create_incident', map: 'incident_map' });
export const SPIKE_PHASES = Object.freeze(['baseline', 'ramp-up', 'spike', 'ramp-down', 'recovery']);
export const SPIKE_VARIANTS = Object.freeze({ control: 'create-control', mixed: 'mixed' });

/** Cuentas que deja entrar la base de referencia (scripts/volume-data, versión 2). */
export const VOLUME_ACCOUNTS = Object.freeze({ create: 50, map: 10 });

// Caja fija de 0,5° por eje centrada en Málaga, la misma del experimento 1: el máximo que admite el mapa
export const MALAGA_BOX = Object.freeze({ minLatitude: 36.4713, maxLatitude: 36.9713, minLongitude: -4.6714, maxLongitude: -4.1714 });
export const MAP_LIMIT = 500;

const SCENARIO = Object.freeze({ create: 'creates', map: 'map' });

function integer(value, name, minimum = 0) {
  if (!Number.isSafeInteger(value) || value < minimum) throw new TypeError(`${name} no válido`);
  return value;
}

/** Iteraciones que se pueden programar como mucho en una rampa o meseta de `seconds` s entre dos tasas. */
const maxIterations = (from, to, seconds) => Math.ceil(Math.max(from, to) * seconds) + 1;

/**
 * Los escenarios de una condición. Por operación, un calentamiento corto (1 VU, una iteración por segundo) y después un
 * ramping-arrival-rate con las cinco fases seguidas, sin huecos: base → subida → pico → bajada → recuperación. En el
 * control solo sube la tasa de altas; en el mixto, también la del mapa (search/009). La carga de altas es la misma en
 * las dos condiciones.
 *
 * Las fases no son escenarios distintos: cada escenario de llegada reserva sus propios VUs y diez escenarios
 * multiplicarían la memoria del generador. La fase de cada muestra se deduce del calendario (`timeline`).
 */
export function spikeExecution(profile, variantName, tags = {}) {
  const variant = SPIKE_VARIANTS[variantName];
  if (!variant) throw new TypeError(`Condición no válida: ${variantName} (${Object.keys(SPIKE_VARIANTS).join(', ')})`);
  const plan = buildScenarioPlan(Object.assign({}, profile, { experiment: 3, variant }));
  const warmupSeconds = integer(profile.warmupSeconds ?? 30, 'warmupSeconds');
  const graceSeconds = integer(profile.gracefulStopSeconds, 'gracefulStopSeconds');
  const startSeconds = warmupSeconds > 0 ? warmupSeconds + graceSeconds : 0;

  for (const [operation, limit] of Object.entries(VOLUME_ACCOUNTS)) {
    if (profile[operation].maxVUs > limit * 10) {
      // Varios VUs comparten cuenta (accountFor), pero no tantos que la cuenta se convierta en el cuello de botella
      throw new TypeError(`maxVUs de ${operation} demasiado alto para ${limit} cuentas`);
    }
  }

  const scenarios = {};
  if (warmupSeconds > 0) {
    for (const [operation, name] of Object.entries(SCENARIO)) {
      scenarios[`${name}_warmup`] = {
        executor: 'constant-vus', vus: 1, duration: `${warmupSeconds}s`, startTime: '0s', gracefulStop: `${graceSeconds}s`,
        exec: 'run', tags: Object.assign({}, tags, { operation: SPIKE_OPERATIONS[operation], phase: 'warmup' }),
      };
    }
  }
  for (const [name, original] of Object.entries(plan.scenarios)) {
    const operation = name === 'creates' ? 'create' : 'map';
    scenarios[name] = Object.assign({}, original, {
      exec: 'run', startTime: `${startSeconds}s`,
      tags: Object.assign({}, tags, { operation: SPIKE_OPERATIONS[operation], phase: 'timeline' }),
    });
  }

  const phases = plan.windows.map(w => ({ label: w.label, startSeconds: w.startSeconds, endSeconds: w.endSeconds }));
  const createStages = scenarios.creates.stages;
  let rate = scenarios.creates.startRate;
  let createUpperBound = warmupSeconds > 0 ? warmupSeconds + 1 : 0;
  for (const stage of createStages) {
    const seconds = Number(stage.duration.replace('s', ''));
    createUpperBound += maxIterations(rate, stage.target, seconds);
    rate = stage.target;
  }
  return {
    variant,
    scenarios,
    // Calendario relativo al inicio del escenario de llegada (no al de la prueba): 0 es el principio de la fase base
    timeline: {
      offsetSeconds: startSeconds,
      phases,
      peakEndSeconds: phases[2].endSeconds,
      rampDownEndSeconds: phases[3].endSeconds,
      observationEndSeconds: phases[4].endSeconds,
    },
    // Las altas del calentamiento usan las primeras posiciones; las del pico, las siguientes
    createOffsets: { creates_warmup: 0, creates: warmupSeconds > 0 ? warmupSeconds + 1 : 0 },
    createUpperBound,
  };
}

/**
 * Las altas usan el conjunto de posiciones del experimento 2 (pool-43750.json de José), una por alta y sin repetir en
 * la repetición. Se rechaza si el perfil puede programar más altas que posiciones.
 */
export function requireCreatePositions(execution, positions) {
  integer(positions, 'Número de posiciones');
  if (execution.createUpperBound > positions) {
    throw new TypeError(`El perfil puede programar ${execution.createUpperBound} altas y solo hay ${positions} ` +
      'posiciones distintas: acorta las fases o baja las tasas');
  }
  return true;
}

/** Cuerpo del alta número n con la posición y la categoría de su muestra del pool. */
export function incidentPayload(sample, n, runId) {
  integer(n, 'n');
  if (!sample || typeof sample.id !== 'string') throw new TypeError('Muestra no válida');
  return {
    title: `Incidencia del pico de altas ${runId}/${n}`,
    description: `Farola apagada en la acera; creada por el experimento 3 (k6), muestra ${sample.id}`,
    categoryId: sample.categoryId,
    latitude: sample.latitude,
    longitude: sample.longitude,
    locationSource: 'MAP',
  };
}
