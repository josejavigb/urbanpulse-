---
estado: implementada        # borrador | aprobada | implementada
modulo: search       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF15, RF17]
autor: Jose Javier
fecha: 2026-12-28
---

# 015 · Caché de los indicadores del panel

Issue: [#388](https://github.com/josejavigb/urbanpulse-/issues/388) · Decisión: [ADR-0033](../../../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md) · Revisor: @Javier-Hernando, dueño de `search`

## Objetivo

Que el operador y el administrador vean rápido los indicadores del panel aunque varias personas lo abran a la vez.

Hoy cada petición repite ocho consultas. Con 100.000 incidencias, un año de periodo y cuatro peticiones a la vez, el p95 es de 1.484 ms, y el objetivo son 500 (RQ-02 del [DD-006](../../../design-docs/DD-006-panel-operacion.md)). Todas las cifras, en el [ADR-0033](../../../architecture/adrs/0033-guardar-en-cache-los-indicadores-del-panel.md#contexto).

**Lo que esta spec no arregla:** el técnico también es lento (1.255 ms en el mismo caso) y se queda igual. El motivo, en la decisión 1.

## Alcance

- Incluye:
  - Una caché en memoria para `GET /api/v1/search/indicators` cuando la consulta no tiene límite de departamento.
  - Que todas las consultas de un cálculo vean los mismos datos, también para el técnico.
  - Las métricas de la caché en Prometheus.
  - Una medición antes y después.
- Fuera de alcance:
  - Guardar resultados de un técnico o de un filtro por departamento.
  - Cambiar cómo se calcula cada indicador, o sus índices.
  - La pantalla `/panel`.
  - Paneles de Grafana y alertas sobre la caché.

## Decisiones de diseño

1. **Solo se guarda lo que no tiene límite de departamento** (**seguridad**).
   - Es la consulta del `OPERATOR` y del `ADMIN` sin `departmentId`. Su resultado es el mismo para los dos.
   - El técnico, y quien filtra por un departamento, dependen de lo asignado en ese momento. Se calculan siempre.
   - Así un técnico no puede recibir un resultado guardado: su petición no pasa por la caché.
   - **Se descarta** guardarlo con sus incidencias en la clave. Es seguro, pero cada clave llevaría decenas de miles de ids y cambiaría con cada asignación del departamento.
2. **El permiso va primero.** En cada petición se comprueban el rol y los filtros y se resuelve el ámbito. Solo después se decide si se mira la caché.
3. **El resultado dura 30 s** (**Cache-Aside**).
   - RQ-03 da 60 s en total, contando lo que tarda el evento. En el peor caso medido se usan 41.
   - **Se descartan** 60 s, porque no dejan sitio para lo demás. También borrar la caché con cada evento: llegan de continuo y casi nunca habría un acierto.
4. **La clave son todos los filtros.** Los estados ya son un conjunto: `RESOLVED,CLOSED` y `CLOSED,RESOLVED` son la misma clave.
5. **Varias peticiones a la vez con los mismos filtros calculan una sola vez.** Si no, al caducar irían todas a la base de datos, justo el caso lento.
6. **Un cálculo ve siempre los mismos datos** (`REPEATABLE_READ`, **fiabilidad**).
   - Hoy cada consulta ve lo último confirmado. Si llega un evento entre dos, los grupos no suman lo mismo que los totales.
   - Con la caché, ese descuadre se repetiría durante 30 s.
7. **La caché se mira antes de abrir la transacción** (**rendimiento**). Si no, diez peticiones en espera ocuparían las diez conexiones que tiene la aplicación.
8. **Caben 100 resultados.** Hay millones de filtros posibles, y sin límite la memoria crecería con lo que se pida. Si hay más, sale alguno y se vuelve a calcular cuando haga falta.
9. **Un error no se guarda** (**resiliencia**). La siguiente petición lo intenta de nuevo.
10. **Se guarda la respuesta entera.** Las consultas rápidas, como `dataAsOf` (8 ms), van con las demás: por separado hablarían de momentos distintos.
11. **Calcular un filtro no debe hacer esperar a otro distinto** (**rendimiento**). Por eso la caché nace con sitio de sobra (`initialCapacity=1024`): con la capacidad por defecto, dos filtros distintos podían bloquearse, y el p95 empeoraba (criterio 21). Ahora es raro, aunque no imposible. Las cifras, en [medicion.md](medicion.md#operador-filtros-distintos).

## Criterios de aceptación

**La caché**

1. Dada una consulta de un `OPERATOR` sin `departmentId`, cuando se repite antes de 30 s, entonces responde lo mismo, con el mismo `dataAsOf`, y no se consulta la base de datos.
2. Dadas dos consultas que se diferencian en un solo filtro (`createdFrom`, `createdTo`, `statuses`, `categoryId`, `priority`, `districtId` o `series`), entonces cada una se calcula y recibe su propio resultado.
3. Dados los mismos `statuses` en otro orden o repetidos, entonces se usa el resultado ya guardado.
4. Dada una consulta que no está guardada, cuando llegan 10 peticiones iguales a la vez, entonces se calcula una sola vez y las 10 reciben el mismo resultado.
5. Dado un cálculo que falla, cuando se repite la consulta, entonces se calcula de nuevo y responde 200.
6. Dada la configuración por defecto, entonces el resultado dura 30 s y caben 100.
7. Dada la caché llena, cuando se piden filtros nuevos, entonces responden bien y la caché no pasa de su máximo.
8. Dada la caché apagada (`SPRING_CACHE_TYPE=none`), entonces la respuesta es la misma y cada petición se calcula.

**Permisos y ámbito (RQ-07)**

9. Dado un resultado guardado, cuando lo pide un `CITIZEN` o un `AUDITOR`, entonces recibe 403 `FORBIDDEN`; sin token, 401.
10. Dado un resultado guardado por un `OPERATOR`, cuando lo pide un `ADMIN`, entonces recibe el mismo sin otro cálculo.
11. Dado ese mismo resultado, cuando un `TECHNICIAN` pide los mismos filtros, entonces solo cuenta lo suyo y no se guarda nada.
12. Dados dos técnicos de departamentos distintos que consultan seguidos con los mismos filtros, entonces cada uno recibe solo lo suyo.
13. Dado un técnico que acaba de consultar, cuando una incidencia suya se reasigna a otro departamento, entonces su siguiente petición ya no la cuenta, aunque sea inmediata.
14. Dado un `OPERATOR` con `departmentId`, entonces se calcula en cada petición y no se guarda.

**Frescura y coherencia**

15. Dado un resultado guardado y un cambio de estado posterior, cuando pasa el plazo, entonces la siguiente petición ya cuenta el cambio y su `dataAsOf` es más reciente.
16. Dado un cambio de estado confirmado entre dos consultas del mismo cálculo, entonces los totales y los grupos por estado, categoría y prioridad suman lo mismo. Vale para el operador y para el técnico.

**Conexiones, métricas y contrato**

17. Dado un resultado guardado y ninguna conexión libre, cuando se pide, entonces responde 200.
18. Dadas una petición que calcula y otra que acierta, cuando se leen las métricas, entonces hay un fallo y un acierto más, y existe el contador de expulsiones. Ninguna etiqueta lleva los filtros.
19. Dado el contrato OpenAPI, entonces no cambia.

**Rendimiento**

20. Dadas 100.000 incidencias y todas las peticiones con los mismos filtros de un operador, con 1, 4 y 10 a la vez, entonces el p95 es de 500 ms como mucho, y se calcula como mucho una vez por cada 30 s empezados.
21. Dadas las mismas cargas con filtros siempre distintos y con un técnico, entonces se publican también sus cifras. No tienen que mejorar, pero tampoco empeorar más que la variación entre repeticiones.

## Contrato (ADR-0008)

No cambia: ni la ruta, ni los parámetros, ni la respuesta, ni los errores.

## Métricas

| Qué | En Prometheus |
|---|---|
| Aciertos y fallos | `cache_gets_total`, con `result="hit"` o `result="miss"` |
| Expulsiones, también por caducar | `cache_evictions_total` |
| Resultados guardados | `cache_size` |

Todas llevan `cache="indicators"`. Quien espera el cálculo de otro cuenta como acierto. Las peticiones de los técnicos no cuentan: no pasan por la caché.

## Eventos (ADR-0004)

No cambian. Los eventos que llegan no tocan la caché.

## Datos (ADR-0005)

Sin tablas ni migraciones.

## Impacto en otros módulos

- **`search` (@Javier-Hernando):** todo el cambio está en su módulo. Revisa esta spec, el plan y el ADR.
- **La aplicación entera:** gana dos dependencias y Spring Cache activado. Solo existe la caché `indicators`.
- **Pantalla `/panel`:** sin cambios. "Actualizar" puede devolver el mismo resultado hasta 30 s, y `dataAsOf` lo dice.

## Documentos que dejan de ser ciertos

Se corrigen en el mismo PR que el código:

| Documento | Qué dice hoy | Qué se hace |
|---|---|---|
| [`docs/architecture.md`](../../../architecture.md), "Principio" | "No hay colas ni cachés" | Se corrige la frase |
| [DD-007](../../../design-docs/DD-007-observabilidad-sli-slo.md), N6 | "No hay cachés" en esta iteración | Nota con fecha |
| [DD-006](../../../design-docs/DD-006-panel-operacion.md), RC-01 | "Ni piezas nuevas en el backend" | Nota con fecha |
| [DD-006](../../../design-docs/DD-006-panel-operacion.md), R-4 | El coste del técnico está por medir | Nota con fecha y la cifra |
| [ADR-0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md) | "Sin cachés salvo que una medición lo justifique" | Sigue siendo cierto. Nota con fecha que enlaza la excepción |

## Deuda técnica

| ID | Decisión | Riesgo | Se resuelve con |
|---|---|---|---|
| D-S5 | El técnico y el filtro por departamento no tienen caché | Con 4 peticiones a la vez o más no cumplen los 500 ms | Una sola pasada por la tabla en vez de ocho consultas, en su propia spec |
| D-S6 | La caché vive en la memoria de una instancia | Con varias, cada una daría cifras de momentos distintos | Una caché compartida |
| D-S7 | La espera por una conexión a la base de datos sigue en 30 s, los de por defecto | Con la base de datos caída, las peticiones que esperan el mismo resultado fallan de una en una, y cada una puede tardar 30 s | Bajar esa espera en toda la aplicación. Afecta a todos los módulos |

## Supuestos

- `[CONFIRMADO]` Caffeine con Spring Cache, en memoria.
- `[CONFIRMADO]` La aplicación tiene una sola instancia.
- `[CONFIRMADO]` La pantalla ([#401](https://github.com/josejavigb/urbanpulse-/pull/401), abierta) pide siempre la serie semanal y abre con los últimos 30 días, así que quien la abre sin tocar nada comparte filtros con los demás.
- `[CONFIRMADO]` El técnico queda fuera de este cambio (D-S5).
- `[CONFIRMADO]` El plazo de RQ-03 es "en condiciones normales", así que no incluye el reenvío de un evento que falla (de 30 a 45 s).
- `[INFERIDO]` 100 resultados bastan. Se comprueba en uso real con `cache_size`.

## Preguntas abiertas

Ninguna.
