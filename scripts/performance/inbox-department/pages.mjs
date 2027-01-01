#!/usr/bin/env node
// Guarda lo que responde la bandeja por departamento, para comparar las dos versiones (spec search/019, criterios 1 a 3).
//   node pages.mjs <url> <id del departamento> <fichero>
// Hasta 10 páginas por caso, para operador, administrador y técnico y con los tres órdenes. Los tokens, en el entorno.
import { writeFileSync } from 'node:fs';

const [url, department, file] = process.argv.slice(2);
const PAGES = 10;
const ROLES = {
  OPERATOR: `departmentId=${department}&statuses=ASSIGNED&statuses=IN_PROGRESS`,
  ADMIN: `departmentId=${department}`,
  TECHNICIAN: '',
};

const result = {};
let incidents = 0;
for (const [role, filters] of Object.entries(ROLES)) {
  for (const order of ['PRIORITY', 'NEWEST', 'OLDEST']) {
    const pages = [];
    let token = null;
    do {
      const query = `${filters}&order=${order}${token ? `&pageToken=${encodeURIComponent(token)}` : ''}`;
      const response = await fetch(`${url}/api/v1/search/incidents?${query}`, {
        headers: { Authorization: `Bearer ${process.env[`${role}_TOKEN`]}` },
      });
      if (!response.ok) throw new Error(`${role} ${order}: la bandeja responde ${response.status}`);
      const page = await response.json();
      pages.push(page);
      incidents += page.items.length;
      token = page.nextPageToken;
    } while (token && pages.length < PAGES);
    result[`${role} ${order}`] = pages;
  }
}
// Dos respuestas vacías también son iguales: así no se daría por buena una comparación sin datos
if (incidents === 0) throw new Error('ninguna página trae incidencias: no hay nada que comparar');
writeFileSync(file, JSON.stringify(result, null, 1));
console.log(`   ${Object.values(result).flat().length} páginas, ${incidents} incidencias`);
