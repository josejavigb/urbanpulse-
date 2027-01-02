# DD-003 — Servicio de auditoría y rol de auditor

| Metadato | Valor |
|---|---|
| Estado | En revisión (validado por el profesor el 1 de diciembre; ADR derivados en propuesta: 0020 y 0021) |
| Autoría | José Javier (P3 · `lifecycle`) |
| Fecha / última revisión | 2026-11-21 / 2026-12-05 |
| Iteración | Segunda iteración: servicio de auditoría con base de datos propia, panel de análisis y rol de auditor (F5) |
| Revisores | Nacho (la auditoría actual y los roles están en `identity`) y Javi (paneles), y Fernando en la última revisión; validado por el profesor en la sesión del 1 de diciembre (versión preliminar entregada en el Campus Virtual el 30 de noviembre) |
| Enlaces | [Issue #215](https://github.com/josejavigb/urbanpulse-/issues/215) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · [DD-004](DD-004-incidencias-normalizadas.md) · [DD-006](DD-006-panel-operacion.md) · [DD-007](DD-007-observabilidad-sli-slo.md) · [Reparto de los DD](README.md) · Spec [identity/008](../specs/identity/008-registro-de-auditoria/spec.md) · Spec [frontend/008](../specs/frontend/008-pantallas-de-administracion/spec.md) · ADR [0004](../architecture/adrs/0004-eventos-de-dominio-en-proceso.md) · [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md) · [ADR-0021](../architecture/adrs/0021-rol-auditor-de-solo-lectura.md) |

## 1. Resumen ejecutivo

Se pide un servicio de auditoría con su propia base de datos que recoja todos los estados por los que pasa una incidencia, los cambios que se le hacen y quién los hizo, con un panel de análisis para un rol nuevo, el auditor, y para los administradores. Hoy la auditoría es una tabla dentro de `identity`, no guarda el alta de las incidencias y no permite ningún análisis.

Proponemos un servicio aparte que recibe del monolito un evento por cada acción, por el canal que fija el DD-001. Cada evento se guarda tal cual en un registro que no se puede modificar, y además se actualizan unas tablas resumen de las que lee el panel. Del personal se guarda también el nombre; del ciudadano, solo su id.

Así la auditoría queda separada del resto, no se pierde ni se altera, y el panel funciona aunque el monolito esté caído. El riesgo principal es que las tablas resumen se descuadren si un evento llega dos veces o fuera de orden; la sección 7.4 explica cómo se evita.

## 2. Contexto y problema

**Situación actual verificable**

- **Cómo se guarda la auditoría hoy** (spec `identity/008`):
  - Cada módulo, cuando hace un cambio, publica un evento `AuditableAction` con quién lo hizo, qué hizo, sobre qué y cuándo.
  - `identity` recibe ese evento y lo guarda en la tabla `audit_logs`.
  - En esa tabla solo se pueden añadir filas: la base de datos rechaza cualquier modificación o borrado. Cada evento tiene un identificador único, así que si llega dos veces se guarda una sola.
  - En `audit_logs` la incidencia se identifica por su id numérico (`resourceId`), porque `AuditableAction` todavía no lleva el UUID (#287). La incidencia ya tiene UUID ([ADR-0018](../architecture/adrs/0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md), #292): la columna `incidents.uuid`, `IncidentService.uuidOf` e `idOf` para pasar de uno a otro, y el evento `IncidentCreated` lleva `incidentUuid`.
- **Qué se audita hoy:**
  - Del ciclo de vida: validar, rechazar, pedir información, asignar, empezar, resolver, cerrar, reabrir y cambiar la prioridad. El cierre automático por plazo se guarda sin actor, como "Sistema" (spec `lifecycle/006`).
  - De administración: crear, editar y dar de baja categorías y departamentos.
  - Del contexto urbano: cuando el operador elige un activo urbano para la incidencia.
- **Qué no se audita hoy:** el alta de la incidencia, los adjuntos, los comentarios y las decisiones sobre duplicados. Se pide registrar todos los estados de una incidencia, y el primero, el alta, no queda registrado.
- **Cómo se consulta hoy:**
  - Solo el administrador, con `GET /api/v1/audit-logs`, paginado y con filtros por tipo de recurso, recurso, persona y fechas.
  - El nombre de quien hizo la acción no se guarda: se busca al consultar. Por eso la pantalla enseña el nombre que la persona tiene ahora, no el que tenía cuando hizo la acción.
  - La pantalla del administrador es una lista (spec `frontend/008`). No hay indicadores ni gráficas.
- **Roles:** ciudadano, operador, técnico y administrador. No existe el auditor, aunque el enunciado inicial ya hablaba de "analistas" (RF02).
- Todo funciona en el mismo proceso y con la misma base de datos que el resto del monolito.

**Problema**

- La auditoría no tiene una **base de datos independiente**, que es lo que se pide.
- **Le faltan cosas**: el alta de cada incidencia y, cuando lleguen las incidencias normalizadas (DD-004), la unión y la separación de reportes.
- **No sirve para analizar**: es solo una lista.
- **Solo la ve el administrador**: falta el rol de auditor.
- Una incidencia **no se puede seguir entre servicios**, porque su id numérico solo existe en el monolito.

**Motivación**

Es una de las cinco funcionalidades nuevas de la segunda iteración (F5). El DD-001 ya fija lo que comparten todos los servicios (cómo se comunican, el UUID de la incidencia, el formato de los eventos y cómo se identifican los usuarios); este documento se centra en el servicio de auditoría.

**Glosario**

| Término | Qué significa aquí |
|---|---|
| Registro de auditoría | La tabla del servicio donde se guarda cada evento tal cual llega. Solo se añaden filas: nunca se modifican ni se borran |
| Tabla resumen | Una tabla con datos ya calculados para el panel, que se rellena a partir del registro y se puede reconstruir desde él en cualquier momento |
| Periodo | El tiempo que pasa una incidencia en un estado, desde que entra hasta que sale |
| Mediana y p90 | La mediana es el valor que deja a la mitad de los casos por debajo; el p90, el que deja al 90 %. A diferencia de la media, no se distorsionan por unos pocos casos muy largos |
| UUID | El identificador de la incidencia que comparten todos los servicios (DD-001). El id numérico solo existe dentro del monolito |
| Registro de eventos del monolito | La tabla donde el monolito guarda cada evento en la misma transacción que el cambio, para enviarlo después y reintentarlo si falla (ADR-0004). Es la tabla *outbox* del *Transactional Outbox* |
| *Transactional Outbox* con *Polling Publisher* | Guardar el cambio y el evento pendiente en la misma transacción local, y enviarlo después: tras el commit y, si falla, con un reenvío periódico que consulta la tabla. Resuelve las escrituras duales: guardar en la base del monolito y avisar a otro servicio son dos escrituras en sistemas distintos, y por separado una podría salir bien y la otra no (DD-001, 7.4) |
| *Idempotent Consumer* | Un receptor que descarta los eventos que ya tiene, por su `eventId`, porque la entrega es al menos una vez |
| *Event-Carried State Transfer* | El evento lleva los datos de otra entidad que el receptor necesita, para que no tenga que pedírselos a su dueño |
| Consistencia eventual | La auditoría y el panel pueden ir unos segundos por detrás del monolito, y se ponen al día cuando llegan los eventos |
| CQRS | Separar el modelo con el que se escribe del modelo con el que se consulta. Aquí, el registro es el de escritura y las tablas resumen, el de consulta |
| Huella | Un resumen del texto (SHA-256 con una sal aleatoria por evento) que permite comprobar que no se ha cambiado, pero no leerlo ni adivinarlo |

## 3. Objetivos, no objetivos y alcance

**Objetivos**

- O1. **Todo cambio de una incidencia queda registrado** (qué pasó, quién lo hizo y cuándo), desde el alta hasta el cierre, y se puede consultar con el UUID de la incidencia.
- O2. **Auditores y administradores pueden analizar la actividad** en un panel: la historia completa de una incidencia y cuatro indicadores (sección 7.3).
- O3. **Ninguna acción de un usuario falla ni se pierde** porque el servicio de auditoría esté caído o vaya lento.
- O4. **Nadie puede modificar ni borrar un registro**, y se guardan los mínimos datos personales posibles.

**No objetivos**

- N1. No se registran los inicios de sesión ni las consultas.
- N2. No hay informes exportables: RF19 va en su propio issue (#45), fuera de este DD.
- N3. No hay alertas sobre la actividad de las incidencias (por ejemplo, "muchas reaperturas hoy"). Las alertas técnicas del servicio son las del DD-007.
- N4. En esta iteración no se borra nada por antigüedad: los plazos de conservación de los textos libres y del registro dependen de la normativa (Q-2 y Q-4, sección 7.3).
- N5. Cómo se comunican los servicios y cómo se identifican los usuarios no se decide aquí: lo fija el DD-001.

**Escenario de uso**

1. Un vecino reabre una incidencia de alumbrado que se había dado por resuelta, porque la farola sigue apagada.
2. Días después, Marta, auditora, quiere saber por qué tardó tanto. Busca la incidencia y ve su historia completa: cuándo se creó, quién la validó, a qué departamento se asignó, qué técnico la empezó y la resolvió, la reapertura del vecino y el segundo cierre.
3. En los indicadores ve que el p90 del tiempo que pasan las incidencias en "Asignada" ha subido este mes, y se lo comunica al responsable.
4. Ni ella ni el administrador pueden modificar nada de lo que consultan.

**Dentro del alcance:** el servicio y su base de datos, los eventos que recibe, su API de consulta, el panel, el rol de auditor, el traspaso de la auditoría que ya existe y los eventos que faltan por publicar (el alta y, con el DD-004, unir y separar).

**Fuera del alcance:** el canal entre servicios, el UUID y la firma de los tokens (DD-001), y las métricas técnicas del servicio, como su latencia o sus errores (DD-007).

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF18, RF12 | Funcional | Todo cambio de una incidencia queda auditado: alta, cada cambio de estado, prioridad, asignación, unión y separación | Para una incidencia que pasa por todo su ciclo, el servicio devuelve un registro por cada acción, con quién la hizo, cuándo y el UUID de la incidencia. Prueba de extremo a extremo con Docker Compose | Alta |
| F5 | Funcional | Un auditor analiza la actividad en un panel | El panel enseña la historia de una incidencia y los cuatro indicadores de la sección 7.3 con datos reales. Pruebas de la API y de la pantalla | Alta |
| RF02 | Funcional | Rol nuevo de auditor que, junto con el administrador, accede a la auditoría | Auditor y administrador pueden leer; el resto recibe un 403. Nadie puede modificar. Pruebas de 401 y 403 | Alta |
| RQ-1 | Calidad (fiabilidad) | No se pierde ni se duplica ningún registro, aunque el servicio esté caído o un evento llegue dos veces | Con el servicio parado se hacen N acciones; al arrancarlo hay exactamente N registros. Un evento que llega dos veces cuenta una sola vez, también en las tablas resumen. Prueba de integración y prueba parando el contenedor | Alta |
| RQ-2 | Calidad (disponibilidad) | El servicio de auditoría está caído mientras se usa la aplicación | Las acciones de los usuarios siguen funcionando (DD-001, RQ-02) | Alta |
| RQ-3 | Calidad (integridad) | Nadie modifica ni borra un registro | La base de datos rechaza modificaciones y borrados en el registro, como hoy, y la API no permite escribir desde fuera | Alta |
| RQ-4 | Calidad (escalabilidad) | Toda lectura de muchos datos va paginada | Los listados del servicio van paginados y las estadísticas aceptan como mucho un año. Revisión del contrato OpenAPI | Alta |
| RQ-5 | Calidad (rendimiento) | El panel responde rápido aunque haya muchos registros | El SLO de lecturas del DD-007: p95 ≤ 500 ms, con 10.000 y 100.000 incidencias. Es una hipótesis que confirma o corrige la línea base del DD-007 | Media |
| RQ-6 | Privacidad | Los mínimos datos personales en la base de datos de auditoría, y los que se pueden borrar, separados del registro | Del ciudadano solo se guarda el id; del personal, el id, el rol y el nombre, que son lo necesario para saber quién hizo cada cambio y se conservan durante el plazo que fije la normativa (Q-4). Los textos libres van en una tabla aparte que se puede borrar sin tocar el registro. Revisión del esquema | Alta |
| RQ-7 | Calidad (fiabilidad) | Con el servicio en pie, la auditoría no se queda atrás | El SLO del DD-007: un evento llega al servicio en menos de 1 minuto (`sli_outbox_oldest_age_seconds` < 60 s). Se mide con la antigüedad del evento pendiente más viejo, y hay alertas de eventos pendientes y fallidos | Media |
| RC-1 | Restricción | Lo que fija el DD-001: envío por HTTP desde el registro de eventos y formato común de los eventos ([ADR-0023](../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)), UUID, tokens firmados con RS256 ([ADR-0024](../architecture/adrs/0024-firmar-los-tokens-con-rs256.md)), sin Spring Security, y la resiliencia común: el *Circuit Breaker* del monolito hacia la auditoría (DD-001, 7.4) | Revisión cruzada con el DD-001 | Alta |
| RC-2 | Restricción | La solución más sencilla que cumpla y entrega final a principios de enero (confirmada por el profesor) | Ninguna tecnología nueva fuera de las del DD-001, y cada una con su ADR. El servicio de auditoría no lleva Resilience4j, porque solo recibe y no llama a nadie (DD-001, 7.4) | Alta |

## 5. Arquitectura actual y dependencias

- **C4:** [`workspace.dsl`](../architecture/workspace.dsl). Hoy la auditoría forma parte de `identity`, dentro del backend, y usa la base de datos compartida.
- **Flujo actual:**
  1. Un módulo hace un cambio (por ejemplo, validar una incidencia) y publica el evento de auditoría en la misma transacción.
  2. Cuando la transacción se confirma, `identity` lo guarda en `audit_logs`. Si falla, el registro de eventos (ADR-0004) lo vuelve a intentar al arrancar.
  3. El administrador lo consulta y `identity` añade los nombres de las personas al responder.
- **De qué depende este documento:**
  - **DD-001 (Nacho):** el envío por HTTP desde el registro de eventos, con reenvío periódico; el formato común de los eventos; la ruta interna con su clave de servicio, y los tokens firmados con RS256.
  - **La auditoría del alta (Fernando):** que `incidents` publique `AuditableAction` al crear la incidencia. La parte del UUID ya está hecha (#292).
  - **El rol de auditor, el nombre de cada usuario y los estados en el evento (Nacho):** el rol nuevo en `identity` y en el token; que `UserDirectory` dé el nombre de un usuario igual que ya da su correo, y que `AuditableAction`, en `shared`, lleve el estado de origen y el de destino como campos propios, porque hoy van como texto dentro del detalle.
  - **DD-004 (Fernando):** los eventos de unir y separar reportes, con los dos UUID.
  - **Decisiones sobre duplicados (Javi):** que `search` publique la confirmación y el rechazo de cada candidato a duplicado.
  - **DD-007 (Nacho, observabilidad):** un `postgres_exporter` también sobre `audit-db`. El DD-007 solo exige el de la base del monolito, y para medir el panel (RQ-5) hay que ver dentro de la base de la auditoría.
  - **DD-006 (Javi):** el panel de operación usa componentes propios para las gráficas, sin librería; el de auditoría reutiliza los mismos, así que no hace falta ningún ADR para esto.

## 6. Alternativas consideradas

Hay cuatro decisiones que cuestan caro si se toman mal. Cada una con sus alternativas.

### 6.1. Cómo llegan los datos al servicio

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | El monolito envía cada evento al servicio, por HTTP y desde el registro de eventos (el canal del DD-001) | Si el servicio está caído, el evento espera y se reenvía. Ninguna acción del usuario espera al servicio | El mismo evento puede llegar más de una vez, así que el servicio tiene que descartar los repetidos | El registro de eventos ya reenvía lo pendiente al arrancar (ADR-0004), y se escribe en la misma transacción que el cambio, así que no puede quedar una acción sin su evento |
| B | El servicio lee directamente de la base de datos del monolito | No hay que enviar nada | Rompe la base de datos independiente que se pide, y ata el servicio a las tablas de otro | — |
| C | El servicio pregunta cada poco al monolito qué ha cambiado | El monolito no necesita saber que el servicio existe | Más retraso y más carga, y hace falta una API nueva en el monolito solo para esto | — |

**Elección:** A, que es lo que ya propone el DD-001 para todo lo que no se puede perder. Es el patrón *Transactional Outbox* con *Polling Publisher*, y resuelve el problema de las escrituras duales: guardar el cambio en la base del monolito y enviar el evento al servicio son dos escrituras en sistemas distintos, y si se hicieran por separado podría guardarse el cambio y perderse el evento. Al guardar los dos en la misma transacción, no puede quedar una acción sin su evento.

### 6.2. Qué guarda el servicio

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | Un registro con cada evento tal cual llega, y tablas resumen que se actualizan con cada evento | El registro conserva fielmente lo que pasó. El panel lee datos ya calculados y está siempre al día | Hay que controlar que un evento repetido o desordenado no descuadre los resúmenes, y más código por cada indicador | Es el patrón CQRS del tema de microservicios: una base de datos solo para consultas, construida con eventos |
| B | El mismo registro y vistas materializadas de PostgreSQL que se recalculan cada pocos minutos | Sin código por evento; recalcularlas es una sola orden | El panel va unos minutos por detrás, y cada recálculo recorre todo el registro, así que tarda más cuantos más datos hay | — |
| C | Solo el registro, y el panel calcula los indicadores en cada consulta | Lo más sencillo | Con muchos registros el panel se vuelve lento, porque cada petición recorre todo el registro | — |
| D | Solo los datos ya preparados para el panel, sin el evento original | Panel rápido | Se pierde el registro fiel de lo que pasó, que es justo el objetivo de una auditoría | — |

**Criterios:** que el registro sea fiel (O1, O4), que el panel responda rápido con muchos datos (RQ-5), que no haya descuadres (RQ-1) y que sea sencillo (RC-2).

**Elección:** A, porque es el patrón CQRS del tema de microservicios: el servicio de auditoría es una base de datos solo para consultas, construida con eventos, y las tablas resumen son su modelo de consulta. El registro es la fuente de verdad y las tablas se pueden reconstruir a partir de él en cualquier momento. Se elige frente a B porque el panel está al día y el coste de cada actualización no crece con el tamaño del registro. Los riesgos de A (repetidos y desorden) se resuelven en la sección 7.4, y D se descarta porque no sirve como auditoría.

Las tablas resumen son el modelo de lectura de CQRS, no una caché en el sentido de la N6 del DD-007: no copian una lectura cara para servirla más rápido, sino que son el modelo con el que consulta el panel, construido con eventos. Y el registro no es *Event Sourcing*: guarda lo que pasó para auditarlo, pero la verdad de la incidencia sigue en el monolito, que no se reconstruye a partir de estos eventos.

Lo que todavía no se ha medido es cuánto más rápido es A que C. Es una hipótesis, y se comprueba al medir el RQ-5 (sección 10), con las consultas de C sobre la misma carga como referencia. Si la diferencia no compensa el código de más, se simplifica a C, y el cambio se justifica con esa medición en el ADR del servicio.

Un matiz: los contadores se pueden ir sumando con cada evento, pero la mediana y el p90 no. Por eso el tiempo en cada estado no se guarda ya calculado: se guarda cada periodo por separado y los percentiles se calculan al consultar, sobre esa tabla y con el periodo acotado (sección 7.3). Es la parte analítica del panel, y se mide antes de complicarla.

### 6.3. Cómo se sabe el nombre de quien hizo cada acción

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | El monolito incluye en el evento el nombre del personal; del ciudadano, solo el id | Se ve quién era la persona en ese momento, aunque luego cambie su nombre o se borre la cuenta. El panel no depende de `identity`. El ciudadano no deja datos personales | Hay nombres del personal en una segunda base de datos | Los eventos de dominio del tema de microservicios ya llevan datos de otra entidad, como el nombre del restaurante junto a su id |
| B | Lo mismo, pero con el nombre de todos, ciudadanos incluidos | El auditor ve el nombre de todos | Más datos personales en una base de datos de la que no se puede borrar nada | — |
| C | No se guarda ningún nombre: el servicio se lo pide a `identity` al consultar | Ningún dato personal en la auditoría | Si `identity` está caído, el panel no enseña nombres, y además enseña el nombre de ahora, no el que tenía la persona entonces | Es como funciona hoy |

**Elección:** A. Una auditoría tiene que reflejar quién hizo cada cosa en su momento, y para el auditor lo importante es saber qué operador o técnico actuó. Con el ciudadano basta con el id. Es el patrón *Event-Carried State Transfer*: el evento lleva el nombre que necesita la auditoría, para no tener que pedírselo a `identity`.

### 6.4. Qué se hace con la auditoría que ya existe

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos |
|---|---|---|---|
| A | Se copia una vez al servicio nuevo, cada registro con su identificador, y después `identity` deja de guardar auditoría | No se pierde nada y queda un solo sitio donde mirar. Si la copia se repite, no se duplica nada | Los registros antiguos no tienen el nombre de la persona de entonces: se pondrá el que tenga al copiarlos |
| B | `audit_logs` se queda en `identity` como histórico y el servicio empieza vacío | Más sencillo | El panel no ve nada de lo anterior y hay dos sitios donde mirar |

**Elección:** A.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** aparece un actor nuevo, el auditor. El resto, sin cambios.
- **Contenedores (L2):** un contenedor nuevo, el servicio de auditoría (Spring Boot), con su propia base de datos `audit`, en su propio contenedor PostgreSQL (`audit-db`). El monolito le envía eventos por una ruta interna, y la aplicación web le hace las consultas del panel. El modelo C4 del repositorio se actualiza con los ADR, tras la validación del 1 de diciembre.

```mermaid
flowchart LR
  auditor[Auditor o administrador] --> web[Aplicación web]
  web -->|consultas del panel| audit[Servicio de auditoría]
  web -->|resto de la aplicación| mono[Monolito]
  mono -->|eventos, por la ruta interna| audit
  mono --> dbm[(Base de datos del monolito)]
  audit --> dba[(Base de datos audit)]
```

- **Recorrido de un evento:**
  1. Un usuario hace una acción, por ejemplo validar una incidencia. El monolito la guarda y, en la misma transacción, deja apuntado el evento de auditoría.
  2. Cuando la transacción se confirma, el monolito envía el evento al servicio de auditoría. El usuario ya tiene su respuesta y no espera a este envío.
  3. El servicio guarda el evento en el registro y actualiza las tablas resumen, todo en una misma transacción, y responde.
  4. Si el envío falla, el evento queda pendiente en el monolito y se vuelve a enviar más tarde (DD-001).

### 7.2. Interfaces y contratos

**Lo que recibe el servicio**

`POST /internal/v1/audit-events`, solo desde la red interna y con la clave de servicio (DD-001). El cuerpo es el formato común de eventos del DD-001 ([ADR-0023](../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)); lo propio de la auditoría va dentro de `data`:

```json
{
  "eventId": "6f1c…",
  "type": "INCIDENT_VALIDATED",
  "version": 1,
  "occurredAt": "2026-11-18T10:15:30Z",
  "incidentUuid": "0b8e…",
  "actor": { "id": 42, "role": "OPERATOR", "name": "Laura Gómez" },
  "data": { "fromStatus": "REPORTED", "toStatus": "VALIDATED", "detail": "Validada sin cambios" }
}
```

- `fromStatus` y `toStatus` salen de los dos campos nuevos de `AuditableAction` (sección 5), no del texto del detalle.
- `actor.name` solo va cuando actúa el personal. Si actúa un ciudadano, va vacío; si es una acción del sistema, como el cierre automático, todo `actor` va vacío.
- `incidentUuid` lo lleva `AuditableAction`, porque el envío sale de `identity` ([ADR-0023](../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)). Va vacío cuando la acción no es sobre una incidencia (por ejemplo, editar una categoría); entonces `data` lleva el tipo y el id del recurso.
- Respuestas: `201` si el evento es nuevo, `200` si ya lo tenía (así el reenvío no da error), `400` si está mal formado (no tiene sentido reintentarlo) y `401` sin la clave de servicio.
  - *(26 de diciembre de 2026)* También `422`, si el JSON se lee pero algún dato no vale. Tampoco tiene sentido reintentarlo.

**Eventos que se auditan** (los códigos de acción son los de hoy, más los que faltan):

| Qué | Código | Quién lo publica |
|---|---|---|
| Alta de la incidencia | `INCIDENT_CREATED`, el mismo código que usan el DD-001 y el DD-002 | `incidents` (nuevo) |
| Validar, rechazar y pedir información | `INCIDENT_VALIDATED`, `INCIDENT_REJECTED`, `INCIDENT_INFO_REQUESTED` | `lifecycle` (ya existe) |
| Asignar, empezar y resolver | `INCIDENT_ASSIGNED`, `INCIDENT_STARTED`, `INCIDENT_RESOLVED` | `lifecycle` (ya existe) |
| Cerrar (también el cierre automático) y reabrir | `INCIDENT_CLOSED`, `INCIDENT_REOPENED` | `lifecycle` (ya existe) |
| Cambiar la prioridad | `INCIDENT_PRIORITY_CHANGED` | `lifecycle` (ya existe) |
| Unir y separar reportes | `INCIDENT_MERGED` e `INCIDENT_SPLIT` (DD-004). La auditoría necesita que cada uno lleve los dos UUID (`incidentUuid` y `data.absorbedUuid` o `data.newUuid`), el actor y el motivo | `incidents` (nuevo) |
| Confirmar o rechazar un candidato a duplicado | `DUPLICATE_CANDIDATE_CONFIRMED`, `DUPLICATE_CANDIDATE_REJECTED`, con los UUID de las dos incidencias | `search` (nuevo) |
| Catálogo y cuentas del personal | Los de hoy, y el alta de cuentas cuando exista | `identity` |
| Elegir un activo urbano | `URBAN_CONTEXT_ASSET_SELECTED` | `urbancontext` (ya existe) |

> **Nota (2026-12-28):** `lifecycle` publica también `INCIDENT_RETURNED`, cuando el técnico devuelve una incidencia (spec [`lifecycle/027`](../specs/lifecycle/027-rechazar-devolver-y-cerrar/spec.md)).

> **Nota (2027-01-01):** al unir y al separar, el otro UUID va en un solo campo, `data.relatedIncidentUuid`, en lugar de `absorbedUuid` y `newUuid`. El tipo del evento dice cuál es. El motivo no se envía, porque hoy no se guarda (spec [`lifecycle/030`](../specs/lifecycle/030-uniones-y-separaciones-en-auditoria/spec.md)).

**Lo que consulta el panel** (solo auditor y administrador, paginado por cursor y con errores ProblemDetail, como el resto de la API, ADR-0008). Las rutas llevan el prefijo `/audit` que pone el proxy (DD-001, 6.4); dentro del servicio son `/api/v1/...`:

| Ruta | Para qué |
|---|---|
| `GET /audit/api/v1/audit-events` | La lista de registros, con filtros por incidencia (`incidentUuid`), tipo de recurso, persona, acción y fechas. Filtrada por una incidencia, es su historia completa |
| `GET /audit/api/v1/audit-stats/activity` | Cuántas acciones de cada tipo hubo por día o por semana en un periodo |
| `GET /audit/api/v1/audit-stats/state-durations` | La mediana y el p90 del tiempo que pasan las incidencias en cada estado, en un periodo |
| `GET /audit/api/v1/audit-stats/staff-activity` | Cuántas acciones hizo cada persona del personal en un periodo, paginado |
| `GET /audit/api/v1/audit-stats/reopened-rejected` | Cuántas incidencias se reabrieron y cuántas se rechazaron por periodo. Los rechazos por duplicado se separan de los demás en cuanto el rechazo indique de qué incidencia es duplicada (deuda D-L18); hasta entonces cuentan todos como rechazos |

- Las estadísticas piden un periodo de como mucho un año, que basta para comparar meses como en el escenario de uso y acota lo que recorre cada consulta. Si se pide más, responden `422`, igual que cualquier parámetro no válido (ADR-0008). El límite se revisa con la medición del RQ-5.
- *(26 de diciembre de 2026)* `reopened-rejected` cuenta acciones, no incidencias distintas: dos reaperturas de la misma incidencia cuentan dos ([spec `lifecycle/024`](../specs/lifecycle/024-consultas-de-auditoria/spec.md)).
- Los días se cuentan en hora de Madrid (`Europe/Madrid`), como la bandeja, el mapa y el panel de operación, para que las cifras cuadren entre paneles.
- El servicio publica su propio contrato OpenAPI y tiene su prueba de contrato, como el monolito.

**El panel** es una pantalla nueva para el auditor y el administrador, con dos partes: la historia de una incidencia y los cuatro indicadores con su selector de periodo. El servicio solo conoce el UUID, así que se busca por él; si se parte del número de una incidencia, la pantalla saca su UUID del detalle del monolito. La maqueta está en el issue #206.

*(27 de diciembre de 2026)* El UUID no sale del detalle de la incidencia, porque el auditor no puede leerlo. La historia se abre desde un evento del panel o desde el registro de la aplicación (`/audit-logs`), que se filtra por el número y devuelve ya el UUID de cada entrada ([spec `frontend/022`](../specs/frontend/022-panel-de-auditoria/spec.md)).

**Qué enseña cada panel:** el de auditoría muestra la actividad y la trazabilidad (quién hizo qué y cuándo); el de operación (DD-006) muestra cómo va el trabajo. Si los dos enseñan algo parecido, se calcula con la misma definición, para que no salgan dos cifras distintas para lo mismo.

### 7.3. Modelo y gestión de datos

**El registro**

Una tabla `audit_events` en la que solo se pueden añadir filas, con la misma protección que tiene hoy `audit_logs`: la base de datos rechaza cualquier modificación o borrado. Cada fila guarda el identificador del evento (único), el tipo, la versión, cuándo pasó y cuándo llegó, el UUID de la incidencia (o el tipo y el id del recurso), quién lo hizo (id, rol y nombre si es personal), los estados de origen y destino si los hay, la huella del texto libre si lo había, y el evento original sin ese texto. Se proponen índices para lo que se consulta: por incidencia y fecha, por fecha y por persona. Como el de la tabla de periodos, se confirman con `EXPLAIN ANALYZE` al medir el RQ-5, y el que no aporte se quita.

*(26 de diciembre de 2026)* El registro no guarda el evento original, sino sus datos propios: lo que tiene columna va en su columna, y `payload` guarda el contenido de `data` sin el texto libre.

**Las tablas resumen**

| Tabla | Qué guarda | Indicador |
|---|---|---|
| `activity_by_day` | Cuántas acciones de cada tipo hubo cada día | Actividad por periodo, y reabiertas y rechazadas |
| `incident_state_periods` | Cada periodo de cada incidencia en un estado: cuándo entró y cuándo salió | Mediana y p90 del tiempo en cada estado |
| `staff_activity_by_day` | Cuántas acciones de cada tipo hizo cada persona del personal cada día | Actividad por persona |

- Los cuatro indicadores salen de tres tablas, porque reabiertas y rechazadas son dos tipos de acción que ya cuenta la primera.
- *(26 de diciembre de 2026)* Al implementarlas ([spec `lifecycle/024`](../specs/lifecycle/024-consultas-de-auditoria/spec.md)), tres diferencias:
  - `staff_activity_by_day` no guarda el tipo de acción, porque ninguna ruta lo lee. Tiene una fila por día y persona.
  - `incident_state_periods` solo guarda periodos terminados. Los de una incidencia se recalculan todos con cada cambio de estado.
  - De los índices propuestos no entra el de periodos por estado y fecha de salida: medido, no aporta ([medicion.md](../specs/lifecycle/024-consultas-de-auditoria/medicion.md#índices-de-las-consultas)).
- Las dos tablas de contadores se actualizan sumando con cada evento. La de periodos no guarda nada ya calculado, porque la mediana y el p90 no se pueden ir sumando: se calculan al consultar. Para que esa consulta no recorra toda la tabla, se propone un índice por estado y fecha de salida, y el periodo está acotado a un año. Cada evento añade una sola fila, así que el índice apenas encarece las escrituras. El índice se confirma con `EXPLAIN ANALYZE` al medir el RQ-5 con datos representativos (sección 10): si no aporta, se quita, porque todo índice cuesta espacio y escrituras.
- Solo cuentan los periodos que ya han terminado dentro del intervalo. Una incidencia que sigue en un estado todavía no tiene duración, y si se contara, la cifra cambiaría en cada consulta.
- Las fechas se guardan en UTC. El día de los contadores se calcula en hora de Madrid al actualizarlos, así que los cambios de hora no descuadran nada.
- Unir y separar (DD-004): el registro guarda los dos UUID de cada evento, así que la historia se encuentra buscando por cualquiera de ellos. Al unir, el periodo abierto de la incidencia absorbida termina en ese momento, marcado como terminado por unión: no cuenta como resuelta ni cerrada y no entra en la mediana ni en el p90, porque no es un tiempo real de trámite y, como las uniones suelen ser rápidas, acortaría la mediana sin que el trámite haya ido más rápido. Al separar, la incidencia nueva empieza un periodo en `REPORTED` en ese momento, porque desde ahí empieza su propio trámite. Unir y separar cuentan como acciones en la actividad por día y por persona.
  - *(1 de enero de 2027)* Implementado en la spec [`lifecycle/030`](../specs/lifecycle/030-uniones-y-separaciones-en-auditoria/spec.md). La columna `related_incident_uuid` se calcula desde `payload`, y el periodo que corta una unión lleva la marca `ended_by_merge`. Las uniones y separaciones anteriores se quedan con el UUID en el texto: solo se encuentran por `incidentUuid`.

**Propiedad de los datos:** solo el servicio de auditoría lee y escribe su base de datos, con su propio Flyway, como dice el DD-001.

**Traspaso de la auditoría actual** (6.4):

1. La incidencia ya tiene UUID (`incidents.uuid`, [ADR-0018](../architecture/adrs/0018-uuid-estable-de-la-incidencia-junto-al-id-numerico.md), #292). El monolito vuelve a enviar una vez cada fila de `audit_logs` como evento, con su identificador original y el UUID de su incidencia, que saca de `incidents.uuid` a partir del id numérico, porque `AuditableAction` todavía no lleva el UUID (#287). Si el envío se repite, el servicio no duplica nada.
2. Los periodos de cada estado de los datos antiguos no se sacan del texto del detalle, sino de `status_changes`, que ya guarda el estado de origen y el de destino de cada cambio.
3. Se sigue el orden de transición del DD-001: durante un tiempo se guarda en los dos sitios, después el panel lee del servicio y al final se retira `audit_logs` con una migración nueva, nunca editando la antigua.

**Textos libres**

Algunas acciones llevan un texto que escribe una persona: el motivo de un rechazo, de una reapertura, de una petición de información o de unir y separar reportes. Lo puede escribir el personal o un ciudadano, y en los dos casos podría incluir datos personales, por ejemplo la dirección de un vecino. Para que el auditor tenga toda la información sin que esos datos se queden guardados para siempre:

- El texto no va en el registro, sino en una tabla aparte, `audit_event_texts`, enlazada al evento por su identificador.
- El registro guarda la huella del texto: el SHA-256 del texto con una sal aleatoria propia de cada evento. La sal se guarda junto al texto, en la tabla que se puede borrar. Sin la sal no se puede adivinar el texto probando frases, que con textos cortos sería fácil, y no hay ninguna clave secreta que guardar.
- Mientras el texto existe, la huella permite comprobar que no se ha cambiado. Al borrarlo se borra también su sal, y la huella que queda ya no se puede relacionar con nadie.
- El panel junta los dos y el auditor ve el evento con su motivo.
- El texto también pasa por el monolito antes de llegar. Para que no se quede allí: los eventos ya entregados se borran del registro de eventos (opción de borrado al completar de Spring Modulith; hoy se conservan), y los de la tabla de eventos fallidos se borran al reenviarlos. Es configuración del canal del DD-001.
- Esa tabla sí se puede borrar. Si una persona pide que se borren sus datos, se borra su texto y el registro sigue intacto; el panel muestra "texto eliminado". Cuando el ayuntamiento fije el plazo de conservación (Q-2), una tarea borrará los textos más antiguos: el diseño ya lo permite.

**Privacidad y retención:** del ciudadano solo se guarda el id, y los textos libres van aparte y se pueden borrar. El registro guarda los ids y, del personal, el rol y el nombre, que son lo necesario para la auditoría. En esta iteración no se borra; el plazo real de conservación en producción lo fija la normativa del ayuntamiento, y el diseño ya lo permite (Q-2 y Q-4, resueltas).

### 7.4. Fallos, concurrencia y resiliencia

- **Eventos repetidos** (patrón *Idempotent Consumer*): el evento se inserta en el registro solo si su identificador no existe ya. Las tablas resumen se actualizan en la misma transacción y solo si la inserción ha sido nueva, así que un evento repetido no cuenta dos veces.
- **Eventos desordenados:** con los reintentos, un evento puede llegar después que otro posterior. Los resúmenes se calculan siempre con el momento en que pasó la acción (`occurredAt`), no con el de llegada. Si llega un cambio de estado anterior al último que ya se tenía, se recalculan los periodos de esa incidencia a partir del registro; es solo una incidencia, así que es barato.
  - *(26 de diciembre de 2026)* Se recalculan siempre, no solo si el evento llega desordenado: un solo camino, y el orden de llegada da igual ([spec `lifecycle/024`](../specs/lifecycle/024-consultas-de-auditoria/spec.md)).
- **Reconstrucción:** si cambia cómo se calcula un indicador o se detecta un error, las tablas resumen se vacían y se vuelven a calcular a partir del registro. Por eso el registro es la fuente de verdad y nunca se toca.
- **Qué pasa si algo falla:**

| Situación | Qué pasa | Qué ve el usuario |
|---|---|---|
| El servicio de auditoría está caído | Los eventos quedan pendientes en el monolito y se reenvían al volver. Con el *Circuit Breaker* del monolito (DD-001, 7.4), mientras está abierto el monolito deja de llamar al servicio y el reenvío periódico recoge lo pendiente. Un evento rechazado por no ser válido no abre el circuito | Nada en la aplicación. El panel muestra un error con "Reintentar" |
| La base de datos de auditoría está caída | El servicio responde con error y el monolito lo reintenta más tarde | Igual que arriba |
| El monolito está caído | No llegan eventos nuevos | El panel sigue funcionando con lo que ya tiene |
| El servicio responde `401` o `403` (clave de servicio mal configurada) | No es un fallo del evento, porque afectaría a todos. Se trata como un error temporal: el monolito reintenta y salta una alerta crítica hasta que se corrige la clave (DD-001) | Nada en la aplicación. Los eventos esperan en el registro y llegan al corregirlo |
| Llega un evento mal formado | Se responde `400` y no se reintenta. El monolito lo guarda en su tabla de eventos fallidos (DD-001), así que no se pierde. Cuando se corrige el fallo, se vuelve a enviar; como el servicio descarta los repetidos, reenviarlo es seguro | Nada. Se ve en la métrica de eventos fallidos (sección 7.6) |

### 7.5. Seguridad

- **Entrada de eventos:** la ruta interna solo se publica en la red interna de Docker y exige la clave de servicio (DD-001).
- **Consultas:** el servicio comprueba la firma del token con la clave pública (DD-001, [ADR-0024](../architecture/adrs/0024-firmar-los-tokens-con-rs256.md)) y deja pasar solo al auditor y al administrador; cualquier otro rol recibe un 403. El auditor solo puede leer la auditoría: no gestiona incidencias, catálogo ni cuentas.
- **Nadie puede modificar ni borrar registros:** no hay ninguna ruta de escritura pública, y la base de datos rechaza las modificaciones y los borrados aunque se intenten desde SQL.
- **Cuentas de auditor:** las crea el administrador, cuando exista el alta de cuentas del personal (issue #210).
- **Secretos:** la clave de servicio y la contraseña de la base de datos, en variables de entorno.
- **Protección de datos (RGPD):** el nombre del personal es un dato personal. Se guarda solo para la auditoría, solo lo ven el auditor y el administrador, y no sale en los logs. Del ciudadano solo se guarda el id. Los textos libres van aparte y se pueden borrar si alguien lo pide, y su huella lleva sal para que no se puedan adivinar: un SHA-256 sin sal de un texto corto seguiría siendo un dato seudónimo (sección 7.3). El plazo de conservación de los textos (Q-2) y el del registro (Q-4) los fija la normativa del ayuntamiento.

### 7.6. Operación y despliegue

- Un contenedor más en Docker Compose, con su base de datos `audit` en su propio contenedor PostgreSQL (`audit-db`, DD-001). Configuración por variables de entorno: la conexión a la base de datos, la clave pública de los tokens y la clave de servicio.
- Comprobación de salud para que Docker Compose sepa cuándo está listo, y métricas según el DD-007. Además, el monolito publica cuántos eventos de auditoría tiene pendientes de enviar, cuánto lleva esperando el más antiguo y cuántos han fallado, para ver enseguida si la auditoría se está quedando atrás.
- **SLO y alertas:** los del DD-007. Un evento llega en menos de 1 minuto con el servicio en pie (RQ-7). Hay una advertencia si el evento pendiente más antiguo pasa de 60 s durante 5 minutos, y una alerta crítica si pasa de 10 minutos o ante cualquier evento fallido. Además, la alerta de *Circuit Breaker* abierto del DD-007 para el circuito del monolito hacia la auditoría: advertencia si está abierto durante 1 minuto y crítica si sigue abierto durante 10.
- Cada evento recibido deja una línea en el log con su identificador y su tipo, sin datos personales.
- En AWS es un contenedor más, y su base de datos va en su propia instancia o contenedor, como pidió el profesor en la validación (DD-001).

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Servicio de auditoría con su propia base de datos, que recibe los eventos del monolito (6.1) | Auditoría independiente; ninguna acción del usuario espera al servicio | Un contenedor más y un traspaso desde `identity` | Sí: [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md), el servicio de auditoría y su base de datos |
| Registro de solo añadir más tablas resumen (6.2) | Registro fiel y panel al día. Que sea más rápido que calcular al consultar se comprueba al medir el RQ-5 | Más código y controlar repetidos y desorden | Sí, dentro del [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md), con la medición |
| Nombre del personal en el evento; del ciudadano, solo el id (6.3) | Historia fiel y panel sin depender de `identity`; sin datos personales del ciudadano | Nombres del personal en una segunda base de datos | No: queda en el contrato del evento |
| Rol de auditor, de solo lectura, con el mismo acceso a la auditoría que el administrador | Cumple el requisito sin dar más permisos de los necesarios | Un rol más en `identity` y en el token | Sí: [ADR-0021](../architecture/adrs/0021-rol-auditor-de-solo-lectura.md), el rol `AUDITOR` |
| Copiar una vez la auditoría actual (6.4) | No se pierde la historia | Los registros antiguos llevan el nombre actual de la persona | No |
| Mediana y p90 del tiempo en cada estado, calculados al consultar sobre los periodos y con el intervalo acotado a un año | Cifras que no esconden los casos lentos, como pasa con la media | Más trabajo en cada consulta; se mide antes de complicarlo (R-5) | No |
| Sin librería de gráficas: se reutilizan los componentes del panel de operación | Ninguna dependencia nueva | Gráficas sencillas | No |
| Textos libres en una tabla aparte, con su huella con sal en el registro | El auditor tiene toda la información y los datos personales se pueden borrar sin tocar el registro | Una tabla más y juntarla al consultar | No: va en el [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md) |

Siguen vigentes el ADR-0004 (eventos con registro) y el ADR-0008 (convenciones de la API). El ADR-0003 se sustituye en parte con el [ADR-0022](../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md), que sale del DD-001. La parte de auditoría de la spec `identity/008` quedará sustituida por el [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md).

## 9. Plan de implementación y migración

Se hace en la etapa 4 del reparto, después de terminar la primera versión y de medirla.

1. **Antes de empezar** (de otros DD): los tokens con RS256, el rol de auditor, el reenvío periódico del registro de eventos y los estados en `AuditableAction` (DD-001, Nacho), y la auditoría del alta (Fernando). El UUID de la incidencia ya existe (`incidents.uuid`, ADR-0018, #292) y `IncidentCreated` lleva `incidentUuid`. Los eventos de los duplicados (Javi) y de unir y separar (Fernando) pueden llegar después: el servicio los guarda en cuanto empiecen a publicarse.
2. **Servicio mínimo:** el proyecto, su base de datos con Flyway, el registro, la tabla de textos libres y la ruta interna que recibe eventos sin duplicarlos, con sus pruebas. *Se puede enseñar:* un evento enviado dos veces queda guardado una sola vez.
3. **El monolito envía los eventos al servicio** y, durante un tiempo, los sigue guardando también en `audit_logs`. Se comparan los dos para comprobar que no falta ni sobra nada. *Se puede enseñar:* validar una incidencia y ver su registro en las dos bases de datos.
4. **Tablas resumen, rutas de consulta y reconstrucción**, con sus pruebas. *Se puede enseñar:* los indicadores por la API, y que salen iguales después de reconstruir.
5. **El panel en la aplicación web** (issue #206) y el acceso del auditor. *Se puede enseñar:* el escenario de uso de la sección 3, entrando como auditor.
6. **Traspaso:** se copia `audit_logs` al servicio, la pantalla de auditoría del administrador pasa a leer del servicio y se retira la tabla local con una migración nueva. *Se puede enseñar:* la historia anterior de la demo dentro del panel nuevo.
7. **Pruebas de resiliencia** con el servicio caído (sección 10). *Se puede enseñar:* parar el servicio, seguir usando la aplicación y ver que al volver no falta ningún registro. *(28 de diciembre)* Hecha: con 100 acciones durante la caída, no falta ni se repite ninguna ([resultado](../specs/lifecycle/028-auditoria-parada/prueba.md)). La prueba crea sus propias incidencias y no usa los datos de la demo.

Todos los pasos son de la etapa 4 del reparto. Fecha objetivo: la entrega final, a principios de enero, sin entregas intermedias (confirmado por el profesor).

**Dependencias:** el paso 1 bloquea los demás. El panel (paso 5) se puede empezar antes con datos simulados.

**Impacto en lo que ya existe:** la pantalla de auditoría del administrador cambia de dónde lee los datos, pero no lo que enseña. Las demás pantallas y rutas no cambian.

**Reversión:** mientras exista `audit_logs`, se puede volver a leer de ella con la opción de transición del DD-001.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba / experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| RF18, RF12 | Recorrer una incidencia desde el alta hasta el cierre y consultar su historia | Docker Compose | Un registro por acción, con actor, fecha y UUID | Prueba de extremo a extremo |
| RQ-1 (caída) | Parar el servicio, hacer N acciones y arrancarlo | Docker Compose y datos de la demo | Exactamente N registros nuevos | Script y su salida |
| RQ-1 (repetidos) | Enviar dos veces el mismo evento | Testcontainers | Un registro y los resúmenes sin cambios | Prueba de integración |
| RQ-1 (desorden) | Enviar los cambios de estado de una incidencia fuera de orden | Testcontainers | Los periodos de cada estado son los mismos que en orden | Prueba de integración |
| Reconstrucción | Vaciar las tablas resumen y reconstruirlas a partir del registro | Testcontainers | Mismos resultados que antes | Prueba de integración |
| RF02 | Consultar con cada rol | Pruebas web | Auditor y administrador, 200; el resto, 403; sin token, 401 | Pruebas web |
| RQ-3 | Intentar modificar o borrar un registro desde SQL | Testcontainers | La base de datos lo rechaza | Prueba de integración |
| RQ-6 | Borrar el texto libre de un evento | Testcontainers | El registro sigue intacto, la transición y los resúmenes se siguen consultando igual que antes, el panel muestra "texto eliminado" y la huella deja comprobar que los textos que quedan no se han cambiado | Prueba de integración |
| RQ-4 | Revisar el contrato | CI | Ningún listado sin paginar | Prueba de contrato |
| RQ-5 | Carga sobre las rutas del panel con 10.000 y 100.000 incidencias. La base de la auditoría se llena ejecutando el traspaso (sección 7.3) sobre la carga por SQL del experimento 4: los periodos de cada estado salen de `status_changes` y la actividad, de `audit_logs`, que la carga también llena para esta medición. Así la medición prueba también el traspaso con volumen | Máquina de medición (DD-007), con `postgres_exporter` también sobre `audit-db`, no solo sobre la base del monolito (dependencia de Nacho, sección 5) | p95 ≤ 500 ms (SLO de lecturas del DD-007) | Informe de k6, planes de ejecución (`EXPLAIN ANALYZE`) de las consultas del panel con y sin cada índice propuesto, comparación con las consultas de C sobre el registro y tiempo del traspaso |
| Unir y separar | Recibir `INCIDENT_MERGED` e `INCIDENT_SPLIT` de una incidencia con periodos abiertos | Testcontainers | La historia se encuentra por cualquiera de los dos UUID y el periodo cortado por la unión no entra en los percentiles | Prueba de integración |
| Cambio de día | Guardar una acción a las 00:30 de Madrid | Testcontainers | Cuenta en ese día y no en el anterior, también con el cambio de hora | Prueba de integración |
| Periodo máximo | Pedir estadísticas de más de un año | Pruebas web | `422` | Prueba web |

Todo se puede probar en local menos la latencia real entre servicios en AWS, que se medirá al desplegar.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | El registro de eventos reintenta el envío cuando el servicio no responde (H-1 del DD-001) | Si no, se podrían perder registros | Se comprueba en el paso 1 del DD-001 (Nacho) |
| R-1 | Riesgo | Un error de código descuadra las tablas resumen | Indicadores falsos | Reconstrucción a partir del registro, y una prueba que compara los resúmenes con el cálculo directo sobre el registro (José) |
| R-2 | Riesgo | Un evento mal formado se rechaza y no se reintenta | No se pierde, porque queda en la tabla de eventos fallidos del monolito, pero falta en la auditoría hasta que alguien lo corrige y lo reenvía | El monolito ya valida cada evento al crearlo; además, prueba de contrato, métrica de eventos fallidos y reenvío seguro, porque el servicio descarta los repetidos (José) |
| R-3 | Riesgo | Plazo: el servicio depende de piezas de otros (RS256, rol de auditor, auditoría del alta) | Llegar a la entrega final (principios de enero) sin el servicio | Servicio mínimo primero y transición que permite seguir con `audit_logs` (José) |
| R-5 | Riesgo | La mediana y el p90 del tiempo en cada estado se calculan en cada consulta y podrían ir lentos con muchos datos | El panel no cumple el RQ-5 | Se mide con la carga del experimento 4. Si no cumple, se guarda cada día cuántos periodos caen en cada tramo de duración (menos de 1 hora, de 1 a 24 horas, de 1 a 7 días…), y con esos tramos, que sí se pueden ir sumando, se sacan percentiles aproximados (José). *(27 de diciembre de 2026)* La medición no cumple con cuatro consultas a la vez. Antes que los tramos se prueba una caché de 60 s, que mantiene las cifras exactas ([ADR-0032](../architecture/adrs/0032-guardar-en-cache-el-tiempo-en-cada-estado.md)). Los tramos quedan para si no basta |

**Resueltas**

| ID | Pregunta | Decisión |
|---|---|---|
| Q-1 | El DD-001 llamaba a la ruta de consulta de dos formas (`audit-events` y `audit-logs`) | Nacho lo ha unificado en el DD-001: las rutas son `/audit/api/v1/audit-events` y las del panel llevan el mismo prefijo (sección 7.2) |
| Q-3 | ¿Se guarda el texto libre que escriben el personal o los ciudadanos (por ejemplo, el motivo de una reapertura)? Si se guarda en el registro, sus datos personales no se podrían borrar nunca; si no se guarda, el auditor pierde información | Se guarda, pero en una tabla aparte que se puede borrar, con su huella con sal en el registro (sección 7.3). El auditor lo ve todo y los datos personales de los textos se pueden borrar |
| Q-2 | ¿Cuánto tiempo hay que conservar los textos libres de la auditoría en producción? | Fuera del alcance de esta iteración (N4): no se borra nada por antigüedad. En producción el plazo lo fija la normativa del ayuntamiento, y el diseño ya lo permite: los textos están en una tabla aparte que se puede borrar sin tocar el registro |
| Q-4 | ¿Cuánto tiempo hay que conservar el registro de eventos de la auditoría en producción? | Fuera del alcance de esta iteración (N4): el registro no se borra. En producción el plazo lo fija la normativa del ayuntamiento; el registro solo guarda ids y, del personal, el rol y el nombre |

## 12. Revisión y resultado

- **Comentarios de revisión:** Nacho y Javi han aprobado el borrador, con sugerencias que no bloqueaban. Se han incorporado todas:
  - De Nacho: buscar solo por UUID, los estados como campos propios de `AuditableAction`, los periodos antiguos desde `status_changes`, el prefijo `/audit`, el periodo máximo de las estadísticas y la tabla de eventos fallidos.
  - De Nacho, en la segunda revisión: el `401` o `403` de la clave de servicio se reintenta y avisa en vez de ir a eventos fallidos, la huella con sal por evento, borrar del monolito los eventos ya entregados y aclarar en RQ-6 qué datos se conservan.
  - De Fernando, después de integrarlo: separar el plazo de los textos (Q-2) del del registro (Q-4), y que la prueba de RQ-6 compruebe que la transición y los resúmenes siguen consultándose al borrar el texto.
  - Cómo se llena la base de la auditoría para medir RQ-5: con el traspaso sobre la carga por SQL, para que la prueba sea reproducible y con datos representativos.
  - Lo que la auditoría necesita de los eventos de unir y separar del DD-004 revisado (los dos UUID, el actor y el motivo, que va como texto libre) y cómo afectan al registro y a las tablas resumen.
  - Revisión final antes de la entrega (José): los índices y la ventaja de las tablas resumen frente a calcular al consultar quedan como hipótesis que se comprueban al medir el RQ-5, y los umbrales del RQ-5 y el RQ-7 son ya los SLO del DD-007.
  - De Javi: qué enseña cada panel, las decisiones sobre duplicados, la mediana y el p90 en lugar de la media, los rechazos por duplicado aparte, los días en hora de Madrid y las gráficas sin librería.
- **Resolución:** Revisión del equipo terminada (Nacho y Javi en las PR #218 y #222, Fernando en la #250). Validado por el profesor en la sesión del 1 de diciembre: le vale HTTP con outbox, pide un contenedor para cada base de datos (7.6) y la entrega final es a principios de enero.
- **Temario nuevo y ADR (5 de diciembre):** con los nombres del temario que ya usa el DD-001, el glosario y las secciones 6.1, 6.3 y 7.4 nombran el *Transactional Outbox* con *Polling Publisher* (y las escrituras duales que resuelve), el *Idempotent Consumer*, el *Event-Carried State Transfer* y la consistencia eventual; la 6.2 aclara que las tablas resumen son el modelo de lectura de CQRS, no una caché, y que el registro no es *Event Sourcing*. Se incorpora lo que entró en el DD-001 y el DD-007 (#278): el *Circuit Breaker* del monolito hacia la auditoría (RC-1, 7.4) y su alerta (7.6), que el servicio no lleva Resilience4j porque solo recibe (RC-2) y el `postgres_exporter` sobre `audit-db` para medir el RQ-5 (sección 5 y sección 10). Se escriben los ADR de la sección 8. No cambia ninguna decisión.
- **Decisiones registradas:** [ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md) (servicio de auditoría con su propia base de datos) y [ADR-0021](../architecture/adrs/0021-rol-auditor-de-solo-lectura.md) (rol `AUDITOR`), en `proposed` hasta que los aprueben dos personas.
- **Diferencias observadas tras implementar:** no aplica todavía.

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica realizada; ADR enlazados cuando corresponde ([ADR-0020](../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md) y [ADR-0021](../architecture/adrs/0021-rol-auditor-de-solo-lectura.md), en propuesta).
