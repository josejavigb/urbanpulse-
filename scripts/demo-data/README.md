# Datos sintéticos de la demo

Llena UrbanPulse con datos de demostración **llamando a la API**, como lo haría la gente (spec [`identity/010`](../../docs/specs/identity/010-datos-sinteticos/spec.md)). Al pasar por la API se respetan las reglas de cada bloque, y salen solos los avisos, los correos, la auditoría, el contexto urbano y, cuando exista, la detección de duplicados.

## Uso

Con Node 22 y el backend arrancado con el perfil `dev`, desde la raíz del repositorio:

```bash
node scripts/demo-data/generate.mjs
```

Con los valores por defecto tarda alrededor de un minuto en un portátil. Al final imprime cuántas incidencias quedan en cada estado y los errores, si los hay.

| Parámetro | Por defecto | Qué hace |
|---|---|---|
| `--base-url <url>` | `http://localhost:8080` | Dirección del backend |
| `--incidents <n>` | `2000` | Incidencias que se crean |
| `--citizens <n>` | `300` | Ciudadanos que se registran |
| `--seed <n>` | `42` | Semilla: con la misma sale el mismo plan |
| `--concurrency <n>` | `8` | Incidencias que se trabajan a la vez (de 1 a 64). Bájalo si el backend va justo |
| `--help` | | La ayuda |

**Código de salida:**
- `0`: todo bien.
- `1`: el backend no responde, el personal no puede entrar, un departamento de alguna categoría activa no tiene técnicos o alguna incidencia ha dado un error. Se ven en el resumen, con el paso y el `code`.
- `2`: algún parámetro no es válido.

## Qué crea

- **300 ciudadanos:** de `ciudadano.demo001@urbanpulse.dev` a `ciudadano.demo300@urbanpulse.dev`, con la contraseña **`urbanpulse-demo`**, que solo existe en datos de demostración. Un 3 % tiene activado el correo, así que sus avisos llegan a Mailpit (http://localhost:8025).
- **2.000 incidencias** repartidas por los 11 distritos de Málaga y las 8 categorías, con títulos y descripciones que encajan con su categoría. Así quedan los estados finales:

  | Estado | % |
  |---|---|
  | `REPORTED` | 15 (un tercio con petición de información y la respuesta del ciudadano) |
  | `VALIDATED` | 10 |
  | `REJECTED` | 8 |
  | `ASSIGNED` | 15 |
  | `IN_PROGRESS` | 15 |
  | `RESOLVED` | 15 |
  | `CLOSED` | 17 |
  | `REOPENED` | 5 |

- **Además:**
  - un 30 % con una foto;
  - prioridad en un 70 % de las validadas;
  - asignación al departamento de su categoría;
  - comentarios del personal en un 25 % de las que ya están en curso;
  - un 5 % casi repetidas: misma categoría, a menos de 30 m y con un título parecido.
- **El trabajo del personal** lo reparte entre los 4 operadores (`operador@`, y de `operador2@` a `operador4@`) y los 9 técnicos (`tecnico@`, y de `tecnico2@` a `tecnico9@`) del perfil `dev`, todos con la contraseña `urbanpulse-dev`. Cada incidencia la empieza un técnico de su departamento asignado, elegido al azar entre los que tienen ese departamento en `GET /api/v1/users/me` (spec `lifecycle/010`): `:start` da 403 a los demás. Si un departamento de una categoría activa no tiene técnicos, el script lo dice y termina con `1` antes de registrar a nadie.

## Límites

- **Todo es de "ahora":** la API pone la fecha al guardar, así que no hay histórico de semanas atrás (deuda D-I3 de `identity`).
- **No borra nada.** Si se ejecuta dos veces, los ciudadanos que ya existen entran, pero las incidencias se añaden de nuevo. Para empezar de cero: `docker compose down -v` y `docker compose up -d`.
- **Contexto urbano:** para que salgan el barrio, el distrito y los activos cercanos, activa la importación de los datos abiertos (`URBANPULSE_CONTEXT_IMPORT_ENABLED=true`) y espera a que termine **antes** de lanzar el script. El contexto se calcula al crear cada incidencia.

## Tests

Solo la lógica, sin backend. Los ejecuta el CI, en el job `frontend`:

```bash
node --test 'scripts/demo-data/**/*.test.mjs'
```

| Fichero | Qué hace |
|---|---|
| `generate.mjs` | Punto de entrada |
| `lib/args.mjs` | Parámetros |
| `lib/plan.mjs` | Qué se crea y en qué orden |
| `lib/random.mjs` | Azar con semilla |
| `lib/places.mjs` | Posiciones en Málaga |
| `lib/texts.mjs` | Textos |
| `lib/png.mjs` | La foto |
| `lib/api.mjs` | Cliente HTTP |
| `lib/runner.mjs` | Ejecución con concurrencia |

Si cambia una regla del ciclo de vida, se ajusta en `lib/plan.mjs`.
