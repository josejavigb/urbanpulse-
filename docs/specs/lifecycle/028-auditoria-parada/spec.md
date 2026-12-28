---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-28
---

# 028 · Seguir funcionando con la auditoría parada

## Objetivo

Demostrar, con los contenedores de verdad, que la aplicación sigue funcionando con el servicio de auditoría parado, y que al volver no falta ni se repite ningún registro.

Es el paso 7 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md) (RQ-1 y RQ-2). El envío ya está hecho ([spec 022](../022-envio-a-auditoria/spec.md)): aquí se prueba, no se cambia.

Issue: [#382](https://github.com/josejavigb/urbanpulse-/issues/382).

## Requisitos funcionales

| Requisito | Qué pide | Cómo se cumple aquí |
|---|---|---|
| RF18 | Registrar acciones administrativas, decisiones asistidas y cambios relevantes | Se comprueba que una caída del servicio no pierde ni repite ninguna |

## Qué está probado ya y qué falta

`AuditDeliveryIntegrationTest` prueba la caída con un receptor simulado, que responde 503 y luego 201.

| Criterio de la issue | Qué cubre ya ese test | Qué falta |
|---|---|---|
| Con el servicio caído, la acción termina bien y su evento queda pendiente | Cinco eventos publicados desde el test se guardan en `audit_logs` y quedan pendientes | Acciones reales por la API, con el contenedor parado |
| Al volver, el evento llega y se guarda una sola vez | Los cinco llegan sin intervención | Que se guarden una vez: el receptor simulado no guarda nada |
| CI en verde | Sí | — |

Otros tests cubren piezas sueltas: el servicio descarta un repetido (`AuditEventIngestionIntegrationTest`), y un evento pendiente de otro consumidor sobrevive a un reinicio (`UrbanContextRestartIntegrationTest`).

**Nadie prueba todo junto:** un contenedor que desaparece de la red, un corte brusco de la aplicación con envíos pendientes y las dos bases de datos al final.

## Alcance

- Incluye:
  - Un guion de Node que hace la prueba entera con un solo comando.
  - Su entorno de Docker Compose, separado del de desarrollo.
  - Un documento con el resultado.
- Fuera de alcance:
  - El servicio lento, en vez de parado. Los tiempos de espera ya tienen su test (`HttpServiceDeliveryClientTest`).
  - Una prueba de carga con el servicio caído.
  - La caída de `audit-db`, de los demás servicios o de fuentes externas.
  - Cambiar la aplicación o el servicio. Si la prueba encuentra un fallo, se arregla en su propia issue.

## Decisiones de diseño

1. **Es un guion con contenedores, y no otro test de Java.**
   - **Problema:** el test actual no para ningún proceso ni usa el servicio real.
   - **Se descarta** levantar las dos imágenes desde un test. Alargaría cada ejecución del CI para probar algo que cambia poco (**coste**).
   - **Coste:** hay que lanzarlo a mano (**mantenibilidad**).
2. **Entorno propio en cada ejecución** (**fiabilidad**): un proyecto de Docker Compose nuevo, con sus contenedores, volúmenes y puerto.
   - El registro de auditoría no se puede vaciar, así que repetir la prueba exige volúmenes nuevos.
   - No toca las bases de desarrollo: la suya se llama `urbanpulse_outage` y vive en otro contenedor.
   - **Se descarta** reutilizar `docker-compose.yml`. Fija los nombres de los contenedores y los puertos, y chocaría con el entorno de desarrollo.
3. **Se paran los contenedores, no se simula el fallo.** Solo se para `audit-service`. Su base sigue en pie, y así se comprueba que no entra nada durante la caída.
4. **La aplicación se corta de golpe con envíos pendientes** (**resiliencia**). Se para con `docker compose kill`, sin tiempo para terminar nada, y se vuelve a arrancar.
   - Es lo que distingue un envío guardado en la base de datos (**Transactional Outbox**) de uno que solo está en memoria.
   - **Se descarta** un reinicio ordenado: deja acabar lo que está en marcha, y es un caso más fácil.
5. **Se comparan los ids, no solo cuántos hay.** Los N eventos pendientes durante la caída tienen que ser los N que se guardan al volver. Con solo contar, uno perdido y otro de más se compensarían.
6. **Las tablas resumen se comparan con cifras conocidas** (**fiabilidad**). El guion sabe cuántas incidencias ha creado y validado.
   - El registro no admite dos filas con el mismo id. Donde se vería un evento contado dos veces es en los resúmenes.
   - **Se descarta** reconstruirlas y comparar: usa el mismo cálculo del servicio, y eso ya tiene su test.
7. **La duración de las acciones se mide, pero no decide el resultado** (**rendimiento**). Son pocas muestras en un equipo de trabajo. Un límite haría fallar la prueba por ruido.

## Justificación del diseño

| Decisión | Mejora | Coste |
|---|---|---|
| Contenedores de verdad | Prueba la red, los arranques y las dos bases juntos (**fiabilidad**) | Tarda minutos y necesita Docker (**coste**) |
| Entorno nuevo cada vez | Se repite sin limpiar nada y no toca el de desarrollo (**fiabilidad**) | Quedan dos volúmenes por ejecución (**coste**) |
| Fuera del CI | El CI no se alarga (**coste**) | Un fallo nuevo no se ve hasta que alguien lanza el guion (**mantenibilidad**) |

## Criterios de aceptación

N son las acciones hechas durante la caída: 50 altas y 50 validaciones, 100 en total.

**Con el servicio parado**

1. Dado el servicio parado, cuando se hacen N acciones por la API, entonces todas responden bien: 201 al crear y 200 al validar.
2. Dadas esas N acciones, entonces están las N en `audit_logs`, hay N envíos pendientes y al servicio no ha llegado ninguna.
3. Dados N envíos pendientes, cuando la aplicación se corta de golpe (`docker compose kill`) y se vuelve a arrancar con el servicio aún parado, entonces arranca y siguen pendientes los mismos N.

**Al volver**

4. Dado el servicio arrancado de nuevo, entonces los envíos pendientes llegan a cero solos, en 3 minutos como mucho.
5. Dado que ya no queda ninguno, entonces los eventos nuevos del servicio son exactamente los N que estaban pendientes.
6. Dados los dos registros completos, entonces `audit-compare` termina con 0. Eso incluye que el servicio no haya rechazado ninguno.
7. Dadas las tablas resumen, entonces cuadran con todo lo hecho en la prueba:
   - `activity_by_day` suma una acción por cada alta y otra por cada validación;
   - `staff_activity_by_day` suma solo las validaciones, porque las altas son de un ciudadano;
   - `incident_state_periods` tiene un periodo en `REPORTED` por incidencia.

**El guion**

8. Dada una ejecución, entonces enseña la mediana, el p95 y el máximo de cada acción, con el servicio en marcha y parado, y cuánto ha tardado en ponerse al día.
9. Dada una comprobación que falla, entonces dice cuál y termina con 1. Si no puede acabar la prueba o quitar sus contenedores, termina con 70.
10. Dado cualquier final, también con Ctrl+C, entonces quita sus contenedores y conserva sus volúmenes, y dice cómo se llaman.
11. Dada cualquier ejecución, entonces ningún secreto aparece en la salida ni se escribe en un fichero.

## Contrato (ADR-0008)

La API no cambia. El guion usa tres rutas que ya existen:

| Método | Ruta | Quién |
|---|---|---|
| POST | `/api/v1/auth/login` | Los usuarios de ejemplo del perfil `dev` |
| POST | `/api/v1/incidents` | Ciudadano |
| POST | `/api/v1/incidents/{id}:validate` | Operador |

**El comando** no tiene parámetros:

```bash
node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs
```

## Eventos (ADR-0004)

No cambia ninguno. Se observan los envíos pendientes de `AuditDeliveryListener` en `event_publication`.

## Datos (ADR-0005)

No cambia ninguna tabla. El guion solo lee las dos bases, y escribe a través de la API.

## Impacto en otros módulos

Ninguno. Se usan sin cambiarlos `scripts/audit-compare`, `scripts/jwt-keys.mjs` y el lector de `psql` de `scripts/volume-data`.

## Supuestos

- `[CONFIRMADO]` Las tablas resumen ya están en `develop`. No hace falta la [#397](https://github.com/josejavigb/urbanpulse-/pull/397), que añade las consultas.
- `[CONFIRMADO]` Crear y validar publican un evento de auditoría cada una. Por eso N acciones son N registros.
- `[CONFIRMADO]` `audit-service` recibe también `JWT_PUBLIC_KEY`. Hoy no la usa, pero la [#397](https://github.com/josejavigb/urbanpulse-/pull/397) la hace obligatoria: así el guion sirve antes y después de que entre.
- `[CONFIRMADO]` La prueba se lanza a mano, fuera del CI.
- `[CONFIRMADO]` Cuenta como la comparación tras parar y arrancar el servicio que pide la [spec 022](../022-envio-a-auditoria/spec.md) (decisión 7).
- `[INFERIDO]` 3 minutos bastan para ponerse al día. El reenvío pasa cada 15 s y espera 30 s entre intentos del mismo evento. Tras la caída, el **Circuit Breaker** deja pasar primero dos llamadas de prueba, así que pueden hacer falta dos vueltas.
- `[INFERIDO]` El objetivo de 60 s del [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md) es con el servicio en pie, y no mide esta recuperación. El tiempo real se anota.

## Preguntas abiertas

Ninguna.
