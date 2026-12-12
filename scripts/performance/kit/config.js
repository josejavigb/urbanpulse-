// Configuración del kit desde variables de entorno de k6 (spec shared/002). Solo para k6: usa __ENV.
import { ACCOUNT_SETS } from './accounts.mjs';

const MODES = ['measure', 'smoke'];

function oneOf(name, value, allowed) {
  if (!allowed.includes(value)) throw new Error(`${name} no válido: "${value}" (${allowed.join(', ')})`);
  return value;
}

export const config = Object.freeze({
  baseUrl: __ENV.BASE_URL || 'http://backend:8080',
  experiment: __ENV.EXPERIMENT || 'adhoc',
  condition: __ENV.CONDITION || 'base',
  repetition: __ENV.REPETITION || '0',
  mode: oneOf('MODE', __ENV.MODE || 'measure', MODES),
  accounts: oneOf('ACCOUNTS', __ENV.ACCOUNTS || 'volume', ACCOUNT_SETS),
  // Carpeta de la repetición dentro del contenedor de k6 (el volumen de resultados); vacía, sin ficheros
  resultsDir: __ENV.RESULTS_DIR || '',
});
