#!/usr/bin/env node
// Claves de usar y tirar y un token de AUDITOR de 4 horas para la medición (spec lifecycle/025).
// Escribe JWT_PUBLIC_KEY=... y TOKEN=..., que lee run.sh. No guarda nada ni muestra la clave privada.
import { createPrivateKey, sign } from 'node:crypto';
import { generateJwtKeys } from '../../jwt-keys.mjs';

const keys = generateJwtKeys();
const privateKey = createPrivateKey({
  key: Buffer.from(keys.JWT_PRIVATE_KEY, 'base64'),
  format: 'der',
  type: 'pkcs8',
});

const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
const now = Math.floor(Date.now() / 1000);
const content = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({ sub: '1', roles: ['AUDITOR'], iat: now, exp: now + 4 * 3600 })}`;
const signature = sign('RSA-SHA256', Buffer.from(content), privateKey).toString('base64url');

process.stdout.write(`JWT_PUBLIC_KEY=${keys.JWT_PUBLIC_KEY}\nTOKEN=${content}.${signature}\n`);
