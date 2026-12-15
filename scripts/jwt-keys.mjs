#!/usr/bin/env node
// Genera el par de claves RSA del token (ADR-0024, spec identity/015) y escribe dos líneas listas para .env:
//   node scripts/jwt-keys.mjs >> .env
// La privada en PKCS#8 y la pública en X.509, en Base64 en una sola línea. No escribe ningún fichero.
// JWT_PRIVATE_KEY solo la tiene el monolito; JWT_PUBLIC_KEY, también cada servicio que verifique tokens.
import { generateKeyPairSync } from 'node:crypto';
import { realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export const MODULUS_BITS = 2048;

export function generateJwtKeys() {
  const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: MODULUS_BITS });
  return {
    JWT_PRIVATE_KEY: privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64'),
    JWT_PUBLIC_KEY: publicKey.export({ type: 'spki', format: 'der' }).toString('base64'),
  };
}

// Solo escribe las claves si se ejecuta como script, no al importarlo (scripts/volume-data). Se comparan las rutas
// reales para que funcione también con enlaces simbólicos o con otras mayúsculas en Windows.
const invokedPath = process.argv[1] ? realpathSync.native(process.argv[1]) : null;
if (invokedPath === realpathSync.native(fileURLToPath(import.meta.url))) {
  const keys = generateJwtKeys();
  process.stdout.write(`JWT_PRIVATE_KEY=${keys.JWT_PRIVATE_KEY}\nJWT_PUBLIC_KEY=${keys.JWT_PUBLIC_KEY}\n`);
}
