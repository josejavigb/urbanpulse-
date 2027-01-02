#!/usr/bin/env node
// Claves de usar y tirar y los tokens de 6 horas de una medición (specs search/015 y search/019).
//   node token.mjs <id del operador> <id del técnico> [<id del administrador>]
// Escribe líneas NOMBRE=valor, que lee run.sh. No guarda nada.
import { createPrivateKey, sign } from 'node:crypto';
import { generateJwtKeys } from '../../jwt-keys.mjs';

const [operator, technician, admin] = process.argv.slice(2);
const keys = generateJwtKeys();
const privateKey = createPrivateKey({
  key: Buffer.from(keys.JWT_PRIVATE_KEY, 'base64'),
  format: 'der',
  type: 'pkcs8',
});

const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');

function token(sub, role) {
  const now = Math.floor(Date.now() / 1000);
  const content = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({ sub, roles: [role], iat: now, exp: now + 6 * 3600 })}`;
  return `${content}.${sign('RSA-SHA256', Buffer.from(content), privateKey).toString('base64url')}`;
}

process.stdout.write(`JWT_PRIVATE_KEY=${keys.JWT_PRIVATE_KEY}
JWT_PUBLIC_KEY=${keys.JWT_PUBLIC_KEY}
OPERATOR_TOKEN=${token(operator, 'OPERATOR')}
TECHNICIAN_TOKEN=${token(technician, 'TECHNICIAN')}
`);
if (admin) process.stdout.write(`ADMIN_TOKEN=${token(admin, 'ADMIN')}\n`);
