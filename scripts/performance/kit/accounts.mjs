// Cuentas de prueba del kit (spec shared/002, decisión 12). Módulo puro: lo importan k6 y Node.
//
//   volume: usuarios generados por la carga por SQL de José (scripts/volume-data), que pueden iniciar sesión con la
//           contraseña del perfil dev desde su versión 2 del script. Es lo que usan las mediciones.
//   dev:    las cuentas del perfil dev (db/seed/afterMigrate.sql). Las usa el humo del CI, que no restaura la plantilla.
//
// La contraseña es la del perfil dev, que ya es pública (docs/development.md): no es un secreto.

export const DEV_PASSWORD = 'urbanpulse-dev';
export const ACCOUNT_SETS = Object.freeze(['volume', 'dev']);

const VOLUME_DOMAIN = 'volumen.urbanpulse.invalid';
const VOLUME_ROLES = Object.freeze({ citizen: 'citizen', operator: 'operator', technician: 'technician' });

/** Correo de un usuario generado: carga-citizen-0000001@volumen.urbanpulse.invalid (scripts/volume-data/sql/10-users.sql). */
export function volumeEmail(role, n) {
  const kind = VOLUME_ROLES[role];
  if (!kind) throw new Error(`Rol sin usuarios generados: ${role}`);
  if (!Number.isInteger(n) || n < 1) throw new Error(`Número de usuario no válido: ${n}`);
  return `carga-${kind}-${String(n).padStart(7, '0')}@${VOLUME_DOMAIN}`;
}

const DEV_ACCOUNTS = Object.freeze({
  citizen: ['ciudadano@urbanpulse.dev'],
  operator: ['operador@urbanpulse.dev', 'operador2@urbanpulse.dev', 'operador3@urbanpulse.dev', 'operador4@urbanpulse.dev'],
});

/**
 * Las cuentas de un conjunto, por rol: { citizen: [{ email, password }], operator: [...] }. Con volume, `counts` dice
 * cuántas de cada rol (como mucho, las que la carga deja entrar: 50 ciudadanos y 10 operadores).
 */
export function accountSet(name, counts = { citizen: 10, operator: 10 }) {
  if (!ACCOUNT_SETS.includes(name)) throw new Error(`Conjunto de cuentas desconocido: ${name} (${ACCOUNT_SETS.join(' o ')})`);
  const withPassword = emails => emails.map(email => ({ email, password: DEV_PASSWORD }));
  if (name === 'dev') return { citizen: withPassword(DEV_ACCOUNTS.citizen), operator: withPassword(DEV_ACCOUNTS.operator) };
  const set = {};
  for (const [role, count] of Object.entries(counts)) {
    set[role] = withPassword(Array.from({ length: count }, (_, i) => volumeEmail(role, i + 1)));
  }
  return set;
}

/** Lo que le toca a un usuario virtual (__VU empieza en 1); con más VUs que elementos, vuelve a empezar. */
export function accountFor(list, vu) {
  if (!list || list.length === 0) throw new Error('No hay cuentas que repartir');
  if (!Number.isInteger(vu) || vu < 1) throw new Error(`__VU no válido: ${vu}`);
  return list[(vu - 1) % list.length];
}
