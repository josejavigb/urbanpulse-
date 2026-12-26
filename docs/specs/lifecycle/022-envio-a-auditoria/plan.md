# Plan · 022 · Envío de la auditoría al servicio

Spec: [spec.md](spec.md) · Issue: [#244](https://github.com/josejavigb/urbanpulse-/issues/244) · PR: [#387](https://github.com/josejavigb/urbanpulse-/pull/387)

## Contexto

Este plan conecta la aplicación con el servicio de auditoría de la [spec 020](../020-servicio-auditoria-minimo/spec.md): cada acción que se audita se le envía también a él. Es el paso 3 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md).

Usa el canal de envío que ya existe en `shared`. Las clases nuevas van en `identity`, que revisa @IgnacioUMA. La aplicación no lleva migración; el servicio, una pequeña en el paso 6.

**Cómo funciona:**

1. Alguien valida una incidencia, y recibe su respuesta sin esperar a la auditoría.
2. Aparte, la acción se guarda en el registro de siempre y se envía al servicio (**procesamiento asíncrono**).
3. Si el servicio no responde, se intenta hasta 3 veces (**Retry**); si sigue sin responder, no se pierde: el envío estaba guardado desde el principio (**Transactional Outbox**) y se reenvía más tarde (**Polling Publisher**).
4. Un script compara los dos registros y dice si falta algo.

**Qué había antes de empezar:**

- **El servicio ya existe pero nadie le envía nada** (spec 020).
- **El canal de envío ya reintenta** y deja de insistir un rato si falla muchas veces (**Circuit Breaker**).
- **El registro antiguo se mantiene** hasta comprobar que los dos dicen lo mismo.

**Cómo se activa y cómo se vuelve atrás:** con `URBANPULSE_AUDIT_MODE`. En Docker Compose vale `remote` y envía; fuera, `local` y no envía nada. Para volver atrás basta con `local`: el registro antiguo no ha dejado de escribirse (**configuración externa**).

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| El consumidor usa `@Async` sin transacción, como el del correo, y no `@ApplicationModuleListener`, que es la norma | La norma abriría una transacción y retendría una conexión hasta 15 s por envío |
| Con el envío apagado, el consumidor no existe | No se crean envíos pendientes que nadie va a recoger |
| El script aprovecha el de la carga de datos (`scripts/volume-data`) | Ya sabe leer las bases en sus contenedores |

## Pasos

```mermaid
flowchart LR
    A("Fase 1<br/><b>Enviar</b><br/>datos y envío") --> B("Fase 2<br/><b>Configurar</b><br/>Docker Compose") --> C("Fase 3<br/><b>Comparar</b><br/>los dos registros") --> D("Fase 4<br/><b>Repasar</b><br/>el servicio")
    classDef paso fill:#dbeafe,stroke:#2563eb,color:#1e3a8a
    classDef fin fill:#dcfce7,stroke:#16a34a,color:#14532d
    class A,B,C paso
    class D fin
```

Primero qué se envía, después el envío, luego el script que comprueba que no se pierde nada, y al final un repaso del servicio. Los tests de un paso se lanzan así:

```bash
./mvnw -q -Dtest=AuditEnvelopeFactoryTest test
```

### Fase 1 · Enviar

#### Paso 1 · Qué se envía

Se preparan los datos de la acción: del ciudadano va su id, nunca su nombre (**seguridad**).

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>AuditEnvelopeFactory</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Los datos con cada tipo de usuario, y con incidencia o sin ella</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditEnvelopeFactoryTest</code></td></tr>
</table>

#### Paso 2 · Enviarlo

Se envía en segundo plano, sin transacción abierta.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>AuditDeliveryListener</code> y <code>application.yml</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Con un servicio falso que falla o se corta, no se pierde nada, y el reenvío lleva el mismo id</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>AuditDelivery*Test</code>, <code>AuditLogListenerIntegrationTest</code>, <code>ModularityTests</code></td></tr>
</table>

### Fase 2 · Configurar

#### Paso 3 · Docker Compose

Se le dan a la aplicación las tres variables que necesita.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>docker-compose.yml</code>, <code>docs/deployment.md</code> y <code>scripts/performance/README.md</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Las recibe, y arranca aunque el servicio no esté</td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680"><code>docker compose --profile app config --no-interpolate</code></td></tr>
</table>

### Fase 3 · Comparar

#### Paso 4 · Comparar los dos registros

Un script que solo lee.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>scripts/audit-compare/</code> y <code>.github/workflows/ci.yml</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Los seis casos: igual, falta, sobra, distinto, en camino y rechazado</td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680"><code>node --test 'scripts/audit-compare/**/*.test.mjs'</code></td></tr>
</table>

#### Paso 5 · Probarlo entero y documentarlo

Se comprueba a mano parando el servicio; el resultado está en la verificación final. El modelo de arquitectura (**C4**) ya incluye el servicio como real.

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680"><code>workspace.dsl</code>, <code>AGENTS.md</code>, <code>README.md</code>, <code>docs/architecture.md</code>, el README del módulo y <code>CHANGELOG.md</code></td></tr>
<tr><th align="left" width="200">Cómo se comprueba</th><td width="680"><code>node scripts/audit-compare/compare.mjs --since &lt;instante&gt;</code></td></tr>
</table>

### Fase 4 · Repasar el servicio

#### Paso 6 · Cerrar la clave y simplificar

Añadido el 26 de diciembre, al revisar el servicio entero antes de fusionar. La clave se podía saltar escribiendo la ruta de otra forma, y sin la variable el servicio arrancaba con una clave que se podía adivinar (**seguridad**). Además se simplifica el código (**mantenibilidad**) y cada evento queda en el log (**observabilidad**).

<table>
<tr><th align="left" width="200">Ficheros</th><td width="680">En <code>services/audit/</code>: <code>ServiceKeyFilter</code>, <code>AuditEventEnvelope</code>, <code>AuditEventIngestion</code>, <code>AuditEventController</code>, <code>application.yml</code>, una migración y <code>openapi.json</code>. Además, <code>docker-compose.yml</code> y <code>compare.mjs</code></td></tr>
<tr><th align="left" width="200">Qué se comprueba</th><td width="680">Los criterios 15 a 21. Los tests de los fallos se escriben antes que el arreglo</td></tr>
<tr><th align="left" width="200">Tests</th><td width="680"><code>./mvnw -B verify</code> en <code>services/audit/</code></td></tr>
</table>

- [x] Los 6 pasos, hechos.

## Verificación final

- [x] Suite completa en verde [en el CI de la PR](https://github.com/josejavigb/urbanpulse-/pull/387/checks).
- [x] `docs/api/openapi.json` no cambia, y el contrato del servicio está al día: lo comprueba un test.
- [x] `workspace.dsl`: el servicio, su base y el envío dejan de ser `Futuro`. La consulta y el panel lo siguen siendo.
- [x] Prueba a mano: el resultado está al final de este apartado.
- [x] Cada criterio de aceptación tiene su test:

| Criterio | Test |
|---|---|
| 1 a 5. Envío | [`AuditDeliveryIntegrationTest`](../../../../src/test/java/com/urbanpulse/backend/identity/audit/AuditDeliveryIntegrationTest.java) |
| 6. Apagado | [`AuditDeliveryLocalModeTest`](../../../../src/test/java/com/urbanpulse/backend/identity/audit/AuditDeliveryLocalModeTest.java) |
| 7 a 10. Qué se envía | [`AuditEnvelopeFactoryTest`](../../../../src/test/java/com/urbanpulse/backend/identity/audit/AuditEnvelopeFactoryTest.java) |
| 11 a 15. Comparación | [`diff.test.mjs`](../../../../scripts/audit-compare/lib/diff.test.mjs), `queries.test.mjs` y `compare.test.mjs` |
| 16 y 17. Clave | [`ServiceKeyFilterWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/ServiceKeyFilterWebTest.java) y [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| 18. `TRUNCATE` | [`AuditSchemaIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditSchemaIntegrationTest.java) |
| 19. Datos no válidos | [`AuditEventControllerWebTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/web/AuditEventControllerWebTest.java) |
| 20. Todo o nada | [`AuditEventIngestionIntegrationTest`](../../../../services/audit/src/test/java/com/urbanpulse/audit/AuditEventIngestionIntegrationTest.java) |
| 21. Los mismos ejemplos | `AuditEnvelopeFactoryTest` en la aplicación y `AuditEventIngestionIntegrationTest` en el servicio |

**Prueba a mano.** Con la aplicación y el servicio arrancados en Docker:

| Qué se hizo | Qué respondió la aplicación |
|---|---|
| Se valida una incidencia | Queda en las dos bases de datos. En la del servicio, con el id, el rol y el nombre del operador |
| Se para el servicio y se hacen cinco altas | Las cinco terminan bien. El script las da "en camino" y sale con código 2 |
| Se arranca el servicio y se espera | Llegan solas. El script compara 7 eventos sin diferencias ni repetidos, y sale con código 0 |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| El servicio rechaza lo que se le envía (**interoperabilidad**) | Los dos lados se prueban con los mismos ejemplos | El test del criterio 21 |
| La clave no es la misma en los dos lados | Los dos leen la misma variable | Los envíos esperan y salta una alerta |
| Cada reenvío lleva un id nuevo | El id viene de la acción | El test del criterio 4 |

## Riesgos y notas

- **Los envíos comparten hilos con los avisos y el correo.** Con el servicio lento, un aviso podría tardar unos segundos más. A los 5 fallos el canal deja de insistir un rato (**Circuit Breaker**). Se medirá en el paso 7 del DD-003 (**rendimiento**) antes de darles hilos propios (**Bulkhead**).
- **Los datos cargados por SQL no se envían**, porque no pasan por la aplicación. Si son posteriores a la fecha elegida, saldrán como falta.
