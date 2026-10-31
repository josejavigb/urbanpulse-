---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: []                  # herramienta para la entrega: no implementa un RF
autor: Ignacio
fecha: 2026-10-31
---

# 010 · Datos sintéticos para la demo

Issue: #135

## Objetivo

Para la primera entrega, el profesor pide "datos sintéticos, bastantes en función de la tecnología usada". Hoy una base de datos nueva solo tiene los 4 usuarios de ejemplo del perfil `dev`, así que las pantallas, la paginación, el mapa y la auditoría salen vacíos.

Esta spec añade un script que llena la aplicación **llamando a la API**, como lo haría la gente. Así respeta las reglas de cada bloque y genera solos los efectos de los eventos: avisos, correos, auditoría, contexto urbano y candidatos a duplicado. Además, amplía el personal de ejemplo del perfil `dev`.

## Alcance

- Incluye:
  - **El script** `scripts/demo-data/generate.mjs`: Node 22, sin dependencias, con `fetch`. Con los valores por defecto crea:
    - unos 300 ciudadanos;
    - 2.000 incidencias en todos los estados del ciclo de vida, con fotos, comentarios, prioridades, asignaciones, peticiones de información y reaperturas;
    - un 5 % de incidencias casi repetidas, para que P4 tenga duplicados que detectar.
  - **Parámetros:** `--base-url`, `--incidents`, `--citizens`, `--seed` y `--concurrency`, más `--help`.
  - **Resumen final:** cuántas incidencias quedan en cada estado y cuántos errores ha habido.
  - **Más personal en el seed de `dev`:** 3 operadores y 8 técnicos más, con la misma contraseña de desarrollo.
  - **Tests de la lógica pura del script** con `node --test`: el plan de cada incidencia, las posiciones y el generador aleatorio con semilla. El job `frontend` del CI los ejecuta.
  - **Documentación:** cómo lanzarlo, en `scripts/demo-data/README.md`, y la deuda que deja. La tabla de usuarios de `dev` y el apartado de `docs/development.md` van en la PR del issue #132, que reorganiza esos documentos: así no hay conflictos entre las dos PR.
- Fuera de alcance:
  - **Fechas pasadas.** La API pone `createdAt` al guardar, así que todo lo generado es del momento en que se ejecuta el script (deuda D-I3).
  - **Escribir en la base de datos directamente.**
  - **Pantallas del frontend.**
  - **Activar la importación de los datos abiertos de Málaga:** se activa aparte, con `URBANPULSE_CONTEXT_IMPORT_ENABLED`.

## Criterios de aceptación

1. **Ejecución completa.** Dado el backend con el perfil `dev` sobre una base de datos recién creada, cuando se ejecuta `node scripts/demo-data/generate.mjs` sin parámetros:
   - crea 300 ciudadanos y 2.000 incidencias;
   - imprime cuántas incidencias quedan en cada estado;
   - termina con código 0.
2. **Mismo plan con la misma semilla.** Dada la misma `--seed`, el plan de cada incidencia es el mismo: categoría, posición, textos, estado final y pasos. El reparto por estado final queda a ±2 puntos del objetivo:

   | Estado final | Objetivo |
   |---|---|
   | `REPORTED` | 15 % (un tercio con petición de información y respuesta del ciudadano) |
   | `VALIDATED` | 10 % |
   | `REJECTED` | 8 % |
   | `ASSIGNED` | 15 % |
   | `IN_PROGRESS` | 15 % |
   | `RESOLVED` | 15 % |
   | `CLOSED` | 17 % |
   | `REOPENED` | 5 % |

3. **Respeta las reglas del backend.** Cada paso usa el rol y el orden que exige la API:
   - el operador valida, rechaza, pide información, asigna, prioriza, cierra y reabre;
   - un técnico empieza la incidencia, y ese mismo técnico la resuelve;
   - el ciudadano dueño responde y reabre.

   Una respuesta de error inesperada se cuenta, se informa con el `code` de su ProblemDetail y no detiene las demás incidencias. Si hay alguna, el script termina con código 1.
4. **Posiciones en Málaga.** Todas las posiciones están dentro de los límites de la ciudad, repartidas entre los distritos. El `locationSource` es `MAP` o `GPS`, y `accuracyMeters` solo se envía con `GPS`.
5. **Contenido coherente.** Cada incidencia usa una categoría activa de `GET /api/v1/categories`, y su título y descripción tienen sentido para esa categoría. Al asignar se usa el departamento de la categoría. Un 30 % lleva una foto PNG válida, y un 5 % son casi repetidas de otra (misma categoría, a menos de 30 m y con un título parecido).
6. **Se puede repetir.** Dados ciudadanos que ya existen (por ejemplo, al ejecutarlo dos veces), cuando el registro responde `409 EMAIL_ALREADY_REGISTERED`, el script entra con ellos en lugar de fallar. Las incidencias sí se añaden de nuevo.
7. **Más personal.** Dado el perfil `dev`, entonces existen y pueden entrar `operador2@`, `operador3@` y `operador4@urbanpulse.dev` (`OPERATOR`) y de `tecnico2@` a `tecnico9@urbanpulse.dev` (`TECHNICIAN`), con la contraseña `urbanpulse-dev`. El seed sigue sin dejar nada en el historial de Flyway.
8. **Parámetros.** `--help` explica los parámetros y sus valores por defecto. Un parámetro desconocido o un valor no válido termina con código 2 y un mensaje claro, sin llamar a la API.
9. **Sin backend.** Si no responde, el script lo dice y termina con código 1 antes de crear nada.
10. **Tests y CI.** `node --test 'scripts/demo-data/**/*.test.mjs'` pasa en local y en el job `frontend` del CI, y `./mvnw -B verify` sigue en verde.

## Contrato (ADR-0008)

No cambia la API. El script usa:

| Paso | Endpoint | Quién |
|---|---|---|
| Registrar o entrar | `POST /api/v1/auth/register`, `POST /api/v1/auth/login` | Cada ciudadano; el personal, solo entrar |
| Categorías | `GET /api/v1/categories` | Sin token |
| Crear | `POST /api/v1/incidents` | Ciudadano |
| Foto | `POST /api/v1/incidents/{id}/attachments` (multipart, `file`) | Ciudadano |
| Comentar | `POST /api/v1/incidents/{id}/comments` | Ciudadano o personal |
| Ciclo de vida | `:validate`, `:reject`, `:request-info`, `:assign`, `:set-priority`, `:start`, `:resolve`, `:close`, `:reopen` | Su rol |
| Correo | `PUT /api/v1/notification-preferences` | Un 3 % de los ciudadanos, para que haya correos en Mailpit sin llenarlo |

Ejemplo de uso:

```bash
node scripts/demo-data/generate.mjs                                    # valores por defecto
node scripts/demo-data/generate.mjs --incidents 200 --citizens 40 --seed 7
```

## Eventos (ADR-0004)

- Publica: ninguno directamente. Las llamadas a la API disparan los eventos habituales: `IncidentCreated`, `IncidentStatusChanged`, `InformationRequested`, `CommentAdded` y `AuditableAction`.
- Consume: ninguno.

## Datos (ADR-0005)

- **Sin migraciones nuevas.**
- **Seed de `dev`:** `src/main/resources/db/seed/afterMigrate.sql` gana 11 filas de personal en `users`, una tabla de P1. Es un callback, así que no queda en el historial de Flyway.

## Impacto en otros módulos

- **Ninguno en el código.** El script solo llama a la API pública de cada bloque.
- **P4:** las casi repetidas le dan material a la detección de duplicados en cuanto se fusione.
- **P5:** con la importación activada, cada incidencia recibe su contexto urbano.
- **Todos:** si un bloque cambia una regla del ciclo de vida, el plan del script se ajusta en este mismo fichero.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Un script Node sin dependencias que llama a la API, no SQL ni Java (decisión de Ignacio, 2026-10-31).
- `[CONFIRMADO]` Por defecto, unas 2.000 incidencias y 300 ciudadanos, configurables por parámetro (decisión de Ignacio, 2026-10-31).
- `[CONFIRMADO]` 3 operadores y 8 técnicos más en el seed de `dev` (decisión de Ignacio, 2026-10-31).
- `[INFERIDO]` La spec va en `identity` porque P1 lleva las herramientas transversales y el seed de `dev`.
- `[INFERIDO]` **Ciudadanos de la demo:** se llaman `ciudadano.demo001@urbanpulse.dev` y siguientes, y su contraseña es `urbanpulse-demo`. Solo existe en datos de demostración y se documenta igual que la de `dev`.
- `[INFERIDO]` **Fechas:** todas son del momento de la generación. No se reescriben con SQL, porque tocaría tablas de todos los bloques y `audit_logs` no admite `UPDATE`. Se registra como deuda D-I3.
- `[INFERIDO]` **Concurrencia por defecto: 8.** Cada incidencia sigue sus pasos en orden, pero se trabajan varias a la vez. Con eso, 2.000 incidencias tardan unos minutos sin saturar el backend local.
- `[INFERIDO]` **El script no borra nada:** para empezar de cero, se recrea la base de datos (`docker compose down -v`).

## Preguntas abiertas

- Ninguna.
