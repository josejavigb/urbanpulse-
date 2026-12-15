// Solo estructura y trazabilidad. Municipio, distribución y proximidad los valida José.
function validateSample(sample) {
  if (!sample || typeof sample.id !== 'string' || !sample.id || sample.id.length > 128
    || !Number.isSafeInteger(sample.categoryId) || sample.categoryId < 1
    || !Number.isFinite(sample.latitude) || Math.abs(sample.latitude) > 90
    || !Number.isFinite(sample.longitude) || Math.abs(sample.longitude) > 180) {
    throw new TypeError('Muestra no válida');
  }
}

// Ejecutar una vez en preflight, no recorrer el pool en cada petición.
export function validateSamples(samples) {
  if (!Array.isArray(samples) || samples.length === 0) throw new TypeError('Pool vacío');
  const ids = new Set(), points = new Set();
  for (const sample of samples) {
    validateSample(sample);
    const point = sample.latitude + ',' + sample.longitude;
    if (ids.has(sample.id) || points.has(point)) throw new TypeError('Muestras repetidas');
    ids.add(sample.id); points.add(point);
  }
  return true;
}

export function createPayload(samples, {runId, scenarioId, iteration}) {
  if (typeof runId !== 'string' || !/^[A-Za-z0-9_-]{1,32}$/.test(runId)
    || typeof scenarioId !== 'string' || !/^[A-Za-z0-9_-]{1,24}$/.test(scenarioId)) {
    throw new TypeError('Identificador de ensayo no válido');
  }
  if (!Array.isArray(samples) || !Number.isSafeInteger(iteration) || iteration < 0) {
    throw new TypeError('Índice global no válido');
  }
  if (iteration >= samples.length) throw new RangeError('Pool agotado: abortar e invalidar el ensayo');
  const sample = samples[iteration];
  validateSample(sample);
  return {
    title:'Ensayo ' + runId + '/' + scenarioId + '/' + iteration,
    description:'Dato sintético de ensayo; muestra ' + sample.id,
    categoryId:sample.categoryId,latitude:sample.latitude,longitude:sample.longitude,locationSource:'MAP',
  };
}
