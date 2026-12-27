# Plan · 020 · Servicio de auditoría mínimo

Spec: [spec.md](spec.md) · Issue: [#244](https://github.com/josejavigb/urbanpulse-/issues/244) · PR: [#376](https://github.com/josejavigb/urbanpulse-/pull/376)

## Contexto

Este plan crea el servicio de auditoría desde cero, en `services/audit/`: recibe acciones por una ruta interna y las guarda en su propia base de datos (**base de datos por servicio**). Es el paso 2 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md). La aplicación no cambia: ya sabe entregar eventos a otros servicios, pero todavía no le envía ninguno a este.

**Cómo funciona:**

1. Llega una acción con la clave que comparten los dos servicios. Sin ella, se rechaza.
2. Se comprueba que trae todos sus datos.
3. Se guarda, si no estaba ya: responde 201 si es nueva y 200 si se repite (**Idempotent Consumer**).
4. El texto que escribió una persona se guarda aparte, para poder borrarlo sin tocar el registro.

**Qué había antes de empezar:**

- **La aplicación ya tiene un canal para entregar eventos** a otros servicios, con sus reintentos ([ADR-0023](../../../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md)).
- **El registro de auditoría está hoy en la base de datos de la aplicación**, y sigue ahí.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| Guarda con SQL directo, sin JPA | Solo se añaden filas, y evitar el repetido es una sola instrucción |
| Un solo módulo, sin Spring Modulith | Es muy pequeño (**mantenibilidad**) |
| La misma versión de Spring que la aplicación | Se copió la que había en el `pom.xml` de la aplicación |
| Sin la clave configurada, no arranca | Es obligatoria: protege la ruta interna (**seguridad**) |

## Pasos

```mermaid
flowchart LR
    A("Fase 1<br/><b>Base</b><br/>proyecto y tablas") --> B("Fase 2<br/><b>Recibir</b><br/>errores, clave y guardado") --> C("Fase 3<br/><b>Entregar</b><br/>Docker y CI")
    classDef paso fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef fin fill:#dcfce7,stroke:#16a34a,color:#14532d
    class A,B paso
    class C fin
```

De abajo arriba: proyecto, tablas, seguridad, ruta y guardado. Al final, Docker y el CI. Los tests de un paso se lanzan así:

```bash
cd services/audit && ./mvnw -q -Dtest=OpenApiContractTest test
```

### Fase 1 · Base

#### Paso 1 · El proyecto

Se crea un proyecto aparte, con su propia base de datos.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>pom.xml</code>, <code>AuditApplication</code> y <code>application.yml</code>, en <code>services/audit/</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Arranca con una base de datos real</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditApplicationTests</code></td></tr>
</table>

#### Paso 2 · Las tablas

Una para el registro y otra para los textos.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680">La migración de <code>audit_events</code> y <code>audit_event_texts</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">El registro no se puede cambiar ni borrar, y los textos sí</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditSchemaIntegrationTest</code></td></tr>
</table>

### Fase 2 · Recibir

#### Paso 3 · Errores

Responden igual que en la aplicación, con **ProblemDetail**.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>ProblemDetailHandler</code> y <code>RequestIdFilter</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Un cuerpo que no se entiende da 400, y cada respuesta lleva su identificador</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>ProblemDetailWebTest</code></td></tr>
</table>

#### Paso 4 · Clave entre servicios

Sin la clave correcta no se llega a la ruta (**seguridad**).

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>ServiceKeyFilter</code> y <code>ServiceKeyProperties</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Sin la clave buena, 401 y no se llega a la ruta</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>ServiceKeyFilterWebTest</code></td></tr>
</table>

#### Paso 5 · Ruta

Recibe la acción y comprueba sus datos.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>AuditEventEnvelope</code>, <code>AuditEventController</code> y <code>AuditEventIngestion</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">201 si es nueva, 200 si ya estaba, y cada caso de 422</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditEventControllerWebTest</code></td></tr>
</table>

#### Paso 6 · Guardar sin duplicar

La base de datos rechaza una acción que ya tiene.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>JdbcAuditEventIngestion</code>, que la spec 022 junta con <code>AuditEventIngestion</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Nueva, repetida, dos a la vez, y el texto aparte</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditEventIngestionIntegrationTest</code></td></tr>
</table>

#### Paso 7 · Contrato

El servicio tiene su propio contrato de la API.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>services/audit/docs/openapi.json</code> y su test</td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Falla si la API cambia y el contrato no</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>OpenApiContractTest</code></td></tr>
</table>

### Fase 3 · Entregar

#### Paso 8 · Docker

Se añade a Docker Compose, con su base de datos y su **Health Check API**. Se comprueba a mano; el resultado está en la verificación final.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>Dockerfile</code>, <code>docker-compose.yml</code>, <code>.env.example</code> y <code>README.md</code></td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680"><code>docker compose --profile app up -d --build audit-service && docker compose ps audit-db audit-service</code></td></tr>
</table>

#### Paso 9 · CI

Se añade su comprobación automática.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>.github/workflows/ci.yml</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Corre en esta PR, y se salta en las que no tocan ni el servicio ni el propio fichero del CI</td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680">El run del CI de la PR</td></tr>
</table>

- [x] Los 9 pasos, hechos.

## Verificación final

- [x] `./mvnw -B verify` en verde en `services/audit/`, y la suite de la aplicación, [en el CI](https://github.com/josejavigb/urbanpulse-/actions/runs/50507911154).
- [x] `services/audit/docs/openapi.json` al día: lo comprueba un test.
- [x] `workspace.dsl`: el servicio sigue marcado como `Futuro` hasta que la aplicación le envíe eventos ([spec 022](../022-envio-a-auditoria/spec.md)).
- [x] Prueba a mano: el resultado está al final de este apartado.
- [x] Cada criterio de aceptación tiene su test:

| Criterio | Test |
|---|---|
| 1 a 5. Recepción | [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| 6. Clave | [`ServiceKeyFilterWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/ServiceKeyFilterWebTest.java) |
| 7 y 9. No se entiende, e identificador | [`ProblemDetailWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/ProblemDetailWebTest.java) |
| 8. No cumple las reglas | [`AuditEventControllerWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/AuditEventControllerWebTest.java) |
| 10 y 12. No se modifica, y borrar un texto | [`AuditSchemaIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditSchemaIntegrationTest.java) |
| 11 y 13. Texto y huella | [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| 14. Arranque | A mano, en el paso 8 |
| 15. Contrato | [`OpenApiContractTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/OpenApiContractTest.java) |
| 16. CI | La propia PR, en el paso 9 |

**Prueba a mano.** Con el servicio y su base de datos arrancados en Docker:

| Qué se hizo | Qué respondió el servicio |
|---|---|
| Se arranca | El contenedor queda sano (`healthy`) |
| Se envía una acción con `curl` | 201 |
| Se envía la misma otra vez | 200, y no se guarda dos veces |

**Qué responde el servicio.** Lo comprueban los tests en cada PR:

| Qué se hace | Qué responde | Test |
|---|---|---|
| Llega una acción nueva | 201 | [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| Llega repetida | 200 | [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| Llega sin la clave, o con otra | 401 `INVALID_SERVICE_KEY` | [`ServiceKeyFilterWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/ServiceKeyFilterWebTest.java) |
| Le falta un dato obligatorio | 422 `VALIDATION_ERROR` | [`AuditEventControllerWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/AuditEventControllerWebTest.java) |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| Dos envíos a la vez guardan dos filas (**fiabilidad**) | El id del evento es único | El test del criterio 3 |
| Alguien cambia o borra una fila del registro con `UPDATE` o `DELETE` | La propia base de datos lo rechaza | `AuditSchemaIntegrationTest` |
| El texto libre se queda en el registro y no se puede borrar | Se separa al guardar | El test del criterio 11 |
| La clave no es la misma en los dos lados | Los dos leen la misma variable | El evento queda pendiente y salta una alerta |
| Un código 4xx inesperado hace que la aplicación lo dé por fallido | Cada código está probado | Los tests de la ruta |

## Riesgos y notas

- **Las comprobaciones de la aplicación no cambian:** el servicio es un proyecto aparte, y su CI va en un trabajo propio.
