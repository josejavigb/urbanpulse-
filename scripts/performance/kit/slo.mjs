// SLO del DD-007 (7.2) y umbrales de k6 a partir de ellos (spec shared/002, decisiones 5 y 6). Módulo puro: lo importan
// k6 y Node. Si la línea base corrige un SLO, se cambia aquí y en el DD-007, y SLO_VERSION pasa a la fecha de esa revisión.

export const SLO_VERSION = '2026-12-08';

/** Objetivos de latencia por grupo, en milisegundos (DD-007, tabla de SLO). */
export const LATENCY_SLO = Object.freeze({
  read: Object.freeze({ p50: 200, p95: 500, p99: 1000 }),
  map: Object.freeze({ p50: 300, p95: 800, p99: 1500 }),
  write: Object.freeze({ p50: 300, p95: 800, p99: 1500 }),
  login: Object.freeze({ p50: 400, p95: 800, p99: 1500 }),
});

/** Grupo de cada operación medida (DD-007, "Operaciones que se miden"). Los nombres son la etiqueta `operation`. */
export const OPERATIONS = Object.freeze({
  incident_detail: 'read',
  my_incidents: 'read',
  staff_inbox: 'read',
  notifications: 'read',
  incident_map: 'map',
  create_incident: 'write',
  validate_incident: 'write',
  login: 'login',
});

/**
 * Variantes del experimento 4 (volumen, spec incidents/014 y issue #229): la misma operación con otros filtros o páginas,
 * cada una con su etiqueta `operation` para medirla por separado. Usan el SLO del grupo de la operación de la que salen.
 * Los nombres solo llevan minúsculas y guiones bajos (consoleSummary los lee así).
 */
export const VOLUME_OPERATIONS = Object.freeze({
  inbox_default: 'read', // C1
  inbox_filtered: 'read',
  inbox_cursor: 'read',
  inbox_department: 'read', // peor caso de D-L8
  map_center: 'map', // C2
  map_city: 'map',
  mine_filtered_desc: 'read', // C4
  mine_filtered_asc: 'read',
  mine_deep: 'read',
  attachments_first: 'read', // C5
  attachments_cursor: 'read',
  comments_first: 'read',
  comments_cursor: 'read',
});

/** Errores HTTP (5xx y de red) admitidos: 0 en la línea base y menos del 1 % en los demás experimentos. */
export const ERROR_RATE = Object.freeze({ baseline: 0, other: 0.01 });

export const MEASURE_PHASE = 'measure';

export function sloFor(operation) {
  const group = OPERATIONS[operation] ?? VOLUME_OPERATIONS[operation];
  if (!group) throw new Error(`Operación sin SLO: ${operation}`);
  return { group, latency: LATENCY_SLO[group] };
}

/** Submétrica de una operación en la fase de medida, p. ej. http_req_duration{operation:staff_inbox,phase:measure}. */
export function submetric(metric, operation, phase = MEASURE_PHASE) {
  return `${metric}{operation:${operation},phase:${phase}}`;
}

/**
 * Umbrales de k6 de las operaciones dadas, sobre su fase de medida. Ninguno aborta la prueba (DD-007, "Contrato del
 * kit"): se informan en el resumen. Con baseline, errores y fallos funcionales tienen que ser 0.
 */
export function thresholdsFor(operations, { baseline = true } = {}) {
  const thresholds = {};
  for (const operation of operations) {
    const { latency } = sloFor(operation);
    const keep = threshold => ({ threshold, abortOnFail: false });
    thresholds[submetric('http_req_duration', operation)] = [
      keep(`p(50)<${latency.p50}`), keep(`p(95)<${latency.p95}`), keep(`p(99)<${latency.p99}`)];
    thresholds[submetric('http_req_failed', operation)] = [
      keep(baseline ? 'rate==0' : `rate<${ERROR_RATE.other}`)];
    // Los fallos funcionales (checks) no se mezclan con los errores HTTP (DD-007, sli_functional_failures)
    thresholds[submetric('checks', operation)] = [keep(baseline ? 'rate==1' : 'rate>=0')];
  }
  return thresholds;
}
