# Plan · 021 · Máximo de cierres por ejecución

Spec: [spec.md](spec.md)

## Pasos

### 1. Máximo en la tarea y su propiedad

- Ficheros:
  - `src/main/java/com/urbanpulse/backend/lifecycle/AutoCloseTask.java`: parámetro `maxPerRun` en el constructor, con su validación (1 o más). En el bucle de `closeExpired`, antes de tratar cada candidata, si ya se han hecho `maxPerRun` cierres, escribe la línea de log y termina.
  - `src/main/resources/application.yml`: `auto-close-max-per-run`, con su comentario.
  - `AutoCloseTaskTest`: el parámetro nuevo en las tres construcciones que ya existen, con un valor que no limite, y los tests nuevos.
  - `AutoCloseWarningDaysStartupTest`: la propiedad nueva entre las comunes. Este test no carga `application.yml`.
  - `AutoCloseMaxPerRunStartupTest` (nuevo).
- Test que lo demuestra:
  - `AutoCloseTaskTest`: criterios 1, 3, 4, 5 y 6.
  - `AutoCloseMaxPerRunStartupTest`: criterio 7, con 0 y con -1, y que arranca con 1.
- Verificar: `./mvnw -q "-Dtest=AutoCloseTaskTest,AutoCloseWarningDaysStartupTest,AutoCloseMaxPerRunStartupTest" test`
- [x] Hecho

### 2. Integración: el resto se cierra en la siguiente ejecución

- Ficheros: `AutoCloseDeadlinePropertyIntegrationTest`, que ya prueba las propiedades de la tarea. Se añade `auto-close-max-per-run=2` y un test nuevo, sin levantar otro contexto de Spring.
- Test que lo demuestra: `closeExpired_withMoreThanTheMaximum_closesTheOldestAndLeavesTheRestForTheNextRun` (criterios 1 y 2): tres incidencias resueltas hace 5, 4 y 3 días y dos ejecuciones seguidas.
- Verificar: `./mvnw -q "-Dtest=AutoCloseDeadlinePropertyIntegrationTest,AutoCloseIntegrationTest,AutoCloseByCategoryIntegrationTest" test`
- [x] Hecho

### 3. Documentación y cierre de la deuda

- Ficheros:
  - `docs/deployment.md`: fila `URBANPULSE_AUTO_CLOSE_MAX_PER_RUN`.
  - `docs/specs/lifecycle/deuda-tecnica.md`: D-L23 pasa a `Cerrada (spec 021, #384)`.
  - `docs/specs/lifecycle/README.md`: fila de la spec 021 y una frase en "Cierre automático".
  - `CHANGELOG.md`: entrada en `[Unreleased]`, `Changed`.
  - `spec.md`: `estado: implementada`.
- Test que lo demuestra: no aplica, solo cambia documentación.
- Verificar: `git diff --check` y repaso de los enlaces.
- [x] Hecho

## Verificación final

- [ ] Suite completa en verde en el CI
- [x] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `AutoCloseTaskTest` y `AutoCloseDeadlinePropertyIntegrationTest`
  - Criterio 2 → `AutoCloseDeadlinePropertyIntegrationTest`
  - Criterios 3 a 6 → `AutoCloseTaskTest`
  - Criterio 7 → `AutoCloseMaxPerRunStartupTest`
  - Criterio 8 → los tests de las specs 006 y 017
- `docs/api/openapi.json`, `workspace.dsl` y ADR: no cambian

## ¿Qué haría fallar esto?

- Contar intentos en lugar de cierres: unas incidencias que fallan siempre bloquearían a las demás → se detecta con el criterio 3.
- Cortar justo al llegar al máximo aunque no quede nada: el log hablaría de un atraso que no existe → se detecta con el criterio 6.
- Un contexto de test que no cargue `application.yml` no arrancaría sin la propiedad → se detecta con los tests de arranque.

## Riesgos y notas

- El máximo acota los cierres, no la consulta ni la revisión de las candidatas que aún no vencen. En el día a día suman unos 14 s.
- Si en AWS los cierres van más lentos, se baja `URBANPULSE_AUTO_CLOSE_MAX_PER_RUN`.
