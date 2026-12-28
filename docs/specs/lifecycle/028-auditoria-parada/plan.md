# Plan · 028 · Seguir funcionando con la auditoría parada

Spec: [spec.md](spec.md) · Issue: [#382](https://github.com/josejavigb/urbanpulse-/issues/382)

## Contexto

Un guion de Node levanta la aplicación y el servicio de auditoría en un entorno propio, provoca la caída y comprueba el resultado. No cambia código de la aplicación ni del servicio.

**Ficheros**, junto a la spec:

| Fichero | Qué es |
|---|---|
| `prueba.compose.yml` | El entorno: `postgres`, `backend`, `audit-db` y `audit-service` |
| `prueba.mjs` | El guion |
| `prueba.md` | El resultado y cómo repetirlo |

**El recorrido:**

| # | Qué hace | Qué comprueba |
|---|---|---|
| 1 | Construye, arranca y calienta con 20 incidencias que no se miden | — |
| 2 | Crea y valida 50 incidencias con todo en marcha, y espera a que no quede nada pendiente | Punto de partida limpio |
| 3 | Para `audit-service` | — |
| 4 | Crea y valida otras 50 | Criterios 1 y 2 |
| 5 | Corta `backend` con `docker compose kill` y lo arranca otra vez | Criterio 3 |
| 6 | Arranca `audit-service` y espera a que no quede nada pendiente | Criterios 4 y 5 |
| 7 | Espera el minuto que `audit-compare` deja sin mirar, y compara | Criterio 6 |
| 8 | Lee las tablas resumen | Criterio 7 |
| 9 | Enseña las cifras y quita los contenedores | Criterios 8 a 11 |

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| Los servicios se llaman `postgres` y `audit-db` | Son los nombres que busca `audit-compare`. El proyecto y el fichero le llegan por `COMPOSE_PROJECT_NAME` y `COMPOSE_FILE` |
| Solo se publica un puerto, `127.0.0.1:29080`, el de la API | Las bases se leen con `docker compose exec`. Menos puertos, menos choques |
| `backend` no depende de `audit-service` en el fichero de Compose | Si dependiera, al volver a arrancarlo Docker podría arrancar también la auditoría |
| Se apagan el cierre automático y la importación de datos urbanos | Así ninguna acción del sistema se mezcla con las N |
| Las claves y las contraseñas de las dos bases se generan en cada ejecución | Van solo por el entorno de los procesos. `COMPOSE_DISABLE_ENV_FILE` evita que Docker lea un `.env` |
| `audit-service` recibe también `JWT_PUBLIC_KEY` | La [#397](https://github.com/josejavigb/urbanpulse-/pull/397) la hace obligatoria. Así el guion sirve antes y después |
| Las incidencias se reparten por la ciudad | En el mismo punto, cada alta se compararía con todas las anteriores y la duración crecería |
| Las acciones van de una en una | Se mide una acción, no la carga |

**Las lecturas**, en lo esencial:

```sql
-- Envíos pendientes, en la aplicación
select serialized_event::jsonb ->> 'eventId'
from event_publication
where completion_date is null and listener_id like '%AuditDeliveryListener%';

-- Eventos guardados, en el servicio: se leen antes de parar y al final
select event_id from audit_events;

-- Tablas resumen, en el servicio
select type, sum(action_count) from activity_by_day group by type;
select sum(action_count) from staff_activity_by_day;
select status, count(*) from incident_state_periods group by status;
```

## Pasos

Van en una sola PR, con `Closes #382`. Los comandos se lanzan desde la raíz, en Bash.

### 1. El entorno aislado

- Ficheros: `prueba.compose.yml` y `prueba.mjs`, solo con preparar, arrancar y parar.
- Test que lo demuestra: el guion arranca los cuatro contenedores, los quita y dice qué dos volúmenes quedan. También con Ctrl+C a medias. El entorno de desarrollo sigue igual.
- Verificar: `node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs`, y después `docker ps` y `docker volume ls`
- [x] Hecho

### 2. La caída y la vuelta

- Ficheros: `prueba.mjs`.
- Test que lo demuestra: el recorrido completo, con los criterios 1 a 7 en verde.
- Verificar: `node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs; echo $?` da 0
- [ ] Hecho

### 3. Que la prueba sabe fallar

Una prueba que siempre sale bien no demuestra nada. Se estropea a propósito el entorno del guion, con cambios temporales que no se suben:

| Qué se estropea | Qué tiene que fallar |
|---|---|
| Se borra un envío pendiente, ya arrancada otra vez la aplicación | Criterios 5, 6 y 7: falta uno |
| Se suma 1 a una fila de `activity_by_day` | Criterio 7: uno contado dos veces |
| No se para el servicio | Criterio 2: no hay pendientes |

- Ficheros: ninguno.
- Verificar: las tres veces termina con 1 y nombra la comprobación.
- [ ] Hecho

### 4. El resultado y los documentos

- Ficheros:
  - `prueba.md`: las cifras de una ejecución, el equipo donde se hizo y cómo repetirla;
  - `CHANGELOG.md`;
  - una nota con fecha en el paso 7 del DD-003, con enlace a `prueba.md`. Dice también que la prueba crea sus propias incidencias, y no usa los datos de la demo.
- Test que lo demuestra: dos ejecuciones seguidas terminan con 0. Se publica la segunda.
- Verificar: que los enlaces funcionan y que el comando escrito se puede copiar y ejecutar.
- [ ] Hecho

## Verificación final

- [ ] CI en verde
- [ ] El guion termina con 0 dos veces seguidas
- [ ] Cada criterio tiene su comprobación:

| Criterios | Dónde |
|---|---|
| 1 a 7 | Comprobaciones de `prueba.mjs`, una por criterio |
| 8 | La tabla que enseña, copiada en `prueba.md` |
| 9 | Paso 3. Para el 70, con el puerto ocupado |
| 10 | Paso 1 |
| 11 | Buscar en la salida del guion cada secreto de esa ejecución, a mano en el paso 1 |

- [ ] `docs/api/openapi.json` y `workspace.dsl`, sin cambios

## ¿Qué haría fallar esto?

- **Quedan envíos de la fase anterior al parar el servicio** → el paso 2 del recorrido no sigue hasta que no queda ninguno.
- **La aplicación vuelve y los envíos llegan antes de tiempo** → tras arrancarla se comprueba que siguen los mismos N y que el servicio no tiene ninguno nuevo.
- **La recuperación tarda más de 3 minutos** → falla el criterio 4. Se mira por qué antes de subir el límite.
- **Los envíos fallidos ocupan los hilos y retrasan `audit_logs`** → las dos cosas comparten hilos. El guion espera hasta 60 s a que estén las N, y si no llegan falla el criterio 2.

## Riesgos y notas

- **La comparación de tiempos es orientativa.** La fase con el servicio parado va siempre la segunda, con la aplicación más caliente. Las 20 incidencias de calentamiento lo reducen, no lo eliminan.
- **Hay código parecido al de la medición de la spec 026**, que aún no está en `develop`: arrancar el entorno, llamar a la API y parar. No se comparte para no depender de esa rama.
- **Los volúmenes se acumulan.** Borrarlos lo decide la persona.
