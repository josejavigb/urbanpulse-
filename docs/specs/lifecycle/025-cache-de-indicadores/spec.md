---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF02, RF12, RF18]
autor: Jose Javier
fecha: 2026-12-27
---

# 025 · Caché de indicadores

## Objetivo

Que el auditor y el administrador vean rápido cuánto pasan las incidencias en cada estado, aunque varias personas abran el panel a la vez.

Hoy cada petición de `state-durations` repite el mismo cálculo en la base de datos. Con un año de periodo y cuatro consultas a la vez, su p95 es de 617 ms, y el objetivo son 500 ([medición](../024-consultas-de-auditoria/medicion.md)). Los otros tres indicadores no pasan de 103 ms ni con diez a la vez.

Issue: [#388](https://github.com/josejavigb/urbanpulse-/issues/388). La decisión y sus alternativas, en el [ADR-0032](../../../architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md).

## Alcance

- Incluye:
  - Una caché en la memoria del servicio de auditoría para `GET /api/v1/audit-stats/state-durations`.
  - Sus métricas en Prometheus.
  - Un límite de 3 s para esperar una conexión a la base de datos.
  - Una medición antes y después, a través del servicio.
- Fuera de alcance:
  - Los otros indicadores de auditoría y el listado de acciones: ya son rápidos.
  - Los indicadores del panel de operación ([#245](https://github.com/josejavigb/urbanpulse-/issues/245)). Por eso esta spec no cierra la #388.
  - Cambiar cómo se calcula el indicador.
  - Paneles de Grafana y alertas sobre la caché.

## Decisiones de diseño

1. **El resultado se guarda 60 segundos** (**Cache-Aside**).
   - **Problema:** el mismo cálculo, caro, se repite aunque nada haya cambiado.
   - Son medianas y p90 de un periodo: un minuto de retraso apenas las mueve.
   - **Se descarta** borrar la caché con cada evento. Llegan de continuo, así que casi nunca habría un acierto.
2. **La clave es el periodo pedido**, con sus dos fechas. No lleva la persona ni el rol, porque el resultado es el mismo para todos los que pueden leerlo.
3. **Caben 100 periodos como mucho.**
   - **Problema:** se puede pedir cualquier par de fechas, y sin límite la memoria crecería con cada uno.
   - Leen pocas personas y suelen pedir los mismos periodos, así que 100 por minuto sobran. Ocupan unos 100 KB (estimación).
   - Si se piden más, sale alguno de los guardados y se vuelve a calcular cuando haga falta. La respuesta es igual de correcta.
4. **Varias peticiones a la vez del mismo periodo lo calculan una sola vez.** Si no, al caducar el dato todas irían a la vez a la base de datos, justo el caso que hoy es lento.
5. **El permiso se comprueba siempre antes** (**seguridad**). Lo hace el interceptor que ya protege `/api/**`, antes de llegar al servicio. En la caché solo está el resultado, nunca la decisión de dejar pasar.
6. **Un error no se guarda.** Si el cálculo falla, la siguiente petición lo intenta de nuevo (**resiliencia**).
7. **Se espera 3 s como mucho por una conexión a la base de datos** (**resiliencia**).
   - **Problema:** por defecto son 30 s. Las peticiones que esperan un mismo periodo reintentan de una en una, así que con la base de datos caída esas esperas se suman.
   - Vale para todo el servicio, también al recibir eventos. Es menos que los 5 s que la aplicación espera una respuesta ([ADR-0025](../../../architecture/adrs/0025-resiliencia-comun-con-resilience4j.md)): así recibe un error claro en vez de cansarse de esperar, y reenvía el evento después.
8. **Las métricas son las que Micrometer ya da para Caffeine**, sin contadores propios (**observabilidad**).

## Justificación del diseño

| Decisión | Mejora | Coste |
|---|---|---|
| Guardar 60 s | Repetir un periodo no llega a la base de datos (**rendimiento**) | La cifra puede ir un minuto por detrás (**fiabilidad**) |
| Un solo cálculo a la vez | Al caducar no se acumulan consultas iguales (**rendimiento**) | Si la base de datos no responde, las que esperan fallan de una en una (**resiliencia**) |
| Esperar 3 s por una conexión | Un fallo se conoce pronto (**resiliencia**) | En un pico, una petición que habría esperado más recibe un error (**disponibilidad**) |
| En la memoria del servicio | No hay otro proceso que mantener (**coste**) | Se pierde al reiniciar, y no se comparte si hay varias instancias (**escalabilidad**) |

## Criterios de aceptación

**La caché**

1. Dado un periodo ya consultado, cuando se vuelve a pedir antes de 60 s, entonces responde lo mismo y no llega a la base de datos.
2. Dado un periodo guardado y un evento nuevo que lo cambia, cuando pasa el plazo y se pide otra vez, entonces se recalcula y ya cuenta el evento.
3. Dados dos periodos que solo se diferencian en `from` o solo en `to`, cuando se piden seguidos, entonces cada uno se calcula y recibe su propio resultado.
4. Dado un periodo que no está guardado, cuando llegan 10 peticiones a la vez, entonces se calcula una sola vez y las 10 reciben el mismo resultado.
5. Dado un periodo sin datos, cuando se pide dos veces, entonces la lista vacía también se guarda.
6. Dado un cálculo que falla, cuando se vuelve a pedir el periodo, entonces se calcula de nuevo y responde 200.
7. Dada la configuración por defecto, entonces el resultado dura 60 s y caben 100 periodos.
8. Dada la caché llena, cuando se piden periodos nuevos, entonces responden bien y la caché no pasa de su máximo.
9. Dado otro indicador (`activity`, `reopened-rejected` o `staff-activity`), cuando se pide dos veces, entonces se consulta la base de datos las dos.

**Permisos y datos**

10. Dado un periodo ya guardado, cuando lo pide un `CITIZEN`, `OPERATOR` o `TECHNICIAN`, entonces recibe 403 `FORBIDDEN`; sin token, 401 `UNAUTHENTICATED`.
11. Dado un periodo guardado por un `ADMIN`, cuando lo pide un `AUDITOR`, entonces recibe el mismo resultado sin otro cálculo.
12. Dado lo que hay en la caché, entonces la clave solo tiene las dos fechas, y el valor, el estado, las horas y el número de periodos.

**Base de datos sin conexiones libres**

13. Dado el servicio sin conexiones libres, cuando llega una petición, entonces responde 500 `INTERNAL_ERROR` en unos 3 s, antes de los 5 s que espera la aplicación.

**Métricas y contrato**

14. Dadas una petición que calcula y otra que acierta, cuando se leen las métricas en el puerto de gestión, entonces hay un fallo y un acierto más, y aparece el contador de expulsiones.
15. Dadas esas métricas, entonces ninguna etiqueta lleva las fechas pedidas.
16. Dado el contrato OpenAPI del servicio, entonces no cambia.

**Rendimiento**

17. Dadas 100.000 incidencias y todos pidiendo el mismo año, cuando hay 1, 4 y 10 peticiones a la vez, entonces el p95 a través del servicio es de 500 ms como mucho y la consulta se ejecuta una vez por cada plazo de 60 s empezado, como mucho.
18. Dadas las mismas cargas, pero con periodos siempre distintos, entonces se publican las mismas cifras, aunque no mejoren: que sigan siendo lentos se acepta, porque leen pocas personas y suelen pedir lo mismo. La caché no debe empeorar el p95 más que la variación entre repeticiones.

## Contrato (ADR-0008)

No cambia: ni la ruta, ni los parámetros, ni la respuesta, ni los errores. Que la cifra puede tener hasta 60 s se explica en el README del servicio.

## Métricas

| Qué | En Prometheus |
|---|---|
| Aciertos y fallos | `cache_gets_total`, con `result="hit"` o `result="miss"` |
| Expulsiones | `cache_evictions_total` |
| Periodos guardados | `cache_size` |

- Todas llevan `cache="state-durations"`.
- **Las expulsiones incluyen los periodos caducados**, no solo los que salen por falta de sitio: Caffeine no los separa. Si `cache_size` está cerca de 100, falta sitio.
- Cada petición que espera el cálculo de otra cuenta como acierto. Los fallos son, por tanto, los cálculos hechos.

## Eventos (ADR-0004)

No cambian. Los eventos que llegan no tocan la caché.

## Datos (ADR-0005)

Sin tablas ni migraciones.

## Impacto en otros módulos

Ninguno. Todo queda en `services/audit/`: la aplicación, su contrato y Docker Compose no cambian. Prometheus ya lee las métricas del servicio.

Al reconstruir las tablas resumen, el indicador puede dar la cifra anterior hasta 60 s más, porque la reconstrucción es otro proceso y no vacía la caché.

## Supuestos

- `[CONFIRMADO]` Caffeine con Spring Cache, 60 s, solo en `state-durations` y con el periodo como clave.
- `[CONFIRMADO]` El servicio tiene una sola instancia.
- `[CONFIRMADO]` La caché de Spring solo actúa en métodos públicos: con uno que no lo sea, no avisa y no guarda nada.
- `[CONFIRMADO]` Los periodos distintos a la vez pueden seguir por encima de 500 ms.
- `[CONFIRMADO]` 3 s de espera por una conexión, en todo el servicio.
- `[INFERIDO]` 100 periodos bastan. Se comprueba en uso real con `cache_size`.
- `[CONFIRMADO]` Quien espera el cálculo de otro cuenta como acierto. Lo comprueba el test del criterio 4.

## Preguntas abiertas

Ninguna.
