// Inicio de sesión del kit (spec shared/002, decisión 4). Solo para k6. Se llama desde setup(), una vez por prueba y
// fuera de lo medido (operation=setup). Ningún token se escribe en el log ni en el resumen.
import { accountFor } from './accounts.mjs';
import { request } from './http.js';

export function loginOnce(email, password, operation = 'setup') {
  return request('POST', '/api/v1/auth/login', { body: { email, password }, operation, name: '/api/v1/auth/login' });
}

/** Tokens de todas las cuentas del conjunto: { citizen: [token…], operator: [token…] }. Falla si alguna no entra. */
export function loginAll(set) {
  const tokens = {};
  for (const [role, accounts] of Object.entries(set)) {
    tokens[role] = accounts.map(({ email, password }) => {
      const response = loginOnce(email, password);
      const token = response.status === 200 ? response.json('accessToken') : null;
      if (!token) {
        throw new Error(`No se pudo iniciar sesión con ${email} (HTTP ${response.status}). Si es una cuenta generada, ` +
          'regenera la plantilla con la versión de scripts/volume-data que les da contraseña (spec shared/002, decisión 12)');
      }
      return token;
    });
  }
  return tokens;
}

/** El token que le toca a este usuario virtual. */
export function tokenFor(tokens, role) {
  return accountFor(tokens[role], __VU);
}
