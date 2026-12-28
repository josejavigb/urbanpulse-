---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-18
---

# 020 · Servicio de auditoría mínimo

> **Nota (2026-12-27):** la spec [`lifecycle/027`](../027-rechazar-devolver-y-cerrar/spec.md) quita los dos estados del texto. Llegan solo en `fromStatus` y `toStatus`.

## Objetivo

Crear el servicio de auditoría: una aplicación aparte, con su propia base de datos, que recibe cada acción y la guarda **una sola vez**.

La auditoría pasa a un servicio con su propia base de datos (requisito F5, [DD-003](../../../design-docs/DD-003-servicio-auditoria.md)). Antes de enviarle nada, el servicio tiene que existir. Se comprueba así: un evento enviado dos veces queda guardado una.

## Requisitos funcionales

| Requisito | Qué pide | Cómo se cumple aquí |
|---|---|---|
| RF18 | Registrar acciones administrativas, decisiones asistidas y cambios relevantes | Es el nuevo sitio donde se guardará el registro. Con esta spec todavía no recibe nada: la aplicación sigue usando `audit_logs` |

## Alcance

- Incluye:
  - Un proyecto independiente en `services/audit/`, con su base de datos.
  - Una ruta interna que guarda cada evento sin duplicarlo.
  - El servicio y su base en Docker Compose.
  - Un trabajo de CI que solo corre si cambia el servicio.
- Fuera de alcance:
  - Enviar los eventos desde la aplicación y comparar los dos registros (paso 3 del DD-003).
  - Consultas, tablas resumen y el panel (pasos 4 y 5).
  - Comprobar el token de usuario: solo hará falta para las consultas.
  - Retirar `audit_logs` y probar con el servicio caído (pasos 6 y 7).
  - AWS.

## Decisiones de diseño

1. **Un proyecto aparte, sin librería compartida** ([ADR-0022](../../../architecture/adrs/0022-separar-auditoria-y-datos-externos-en-servicios.md)). El manejo de errores se copia de la aplicación: cambiar una no obliga a cambiar la otra (**bajo acoplamiento**).
2. **El id del evento evita los duplicados.** Si llega repetido, responde bien (200) y se queda el primero. Un error haría que la aplicación lo diera por fallido.
3. **El registro no se puede cambiar ni borrar.** Lo impide la propia base de datos.
    > **Añadido en diciembre de 2026:** evita que un error del propio servicio, o un `UPDATE` o un `DELETE` escrito a mano, cambie o borre una fila. No protege de quien administra la base de datos, que podría quitar la protección. Desde la [spec 022](../022-envio-a-auditoria/spec.md) tampoco se puede vaciar con `TRUNCATE`.
4. **Los textos libres van aparte y sí se pueden borrar**, porque pueden llevar datos personales. En el registro queda solo su huella: un SHA-256 del texto con una sal aleatoria, que se guarda junto al texto. La sal impide adivinar un texto corto a partir de su huella (**seguridad**).
5. **El nombre de un ciudadano no se guarda**, para tener los mínimos datos personales en un registro que no se puede borrar: basta con su id (**minimización de datos**).
6. **Se protege con una clave entre servicios**, no con el token de un usuario: solo la llama la aplicación (**autenticación** entre servicios).
    > **Actualizado por la [spec 022](../022-envio-a-auditoria/spec.md) ([#387](https://github.com/josejavigb/urbanpulse-/pull/387)):** la clave se podía saltar escribiendo la ruta de otra forma, y sin la variable el servicio arrancaba igual. Las dos cosas están arregladas.
7. **Se guarda cualquier tipo de acción con formato válido**, aunque no se conozca. Es una excepción al [ADR-0023](../../../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md), que dice que el receptor ignora los tipos que no conoce: la auditoría debe registrarlo todo, y una lista de tipos habría que mantenerla en dos sitios.
8. **Lo que no se puede leer da 400, y lo que no cumple las reglas, 422**, como en la aplicación (**validación de entradas**).

> **Actualizado por la [spec 022](../022-envio-a-auditoria/spec.md) ([#387](https://github.com/josejavigb/urbanpulse-/pull/387)):** la aplicación envía aquí cada acción, si el envío está activado. Si el servicio no responde, ella sigue trabajando y el registro se pone al día después: con el **teorema CAP**, es AP con **consistencia eventual**.

**Lo que se descartó:**

| Alternativa | Por qué no |
|---|---|
| Que el servicio lea la base de datos de la aplicación | Dejaría de ser independiente: un cambio en esas tablas lo rompería ([ADR-0020](../../../architecture/adrs/0020-servicio-de-auditoria-con-base-de-datos-propia.md)) |
| Que pregunte cada poco qué ha cambiado | Más retraso, más carga y una API nueva solo para eso (ADR-0020) |
| Una cola de mensajes entre los dos | Es una pieza más que desplegar y vigilar, y nadie del equipo la ha usado en el proyecto (ADR-0023) |

## Justificación del diseño

<table>
<tr><th rowspan="2">Decisión</th><th colspan="2">Trade-offs</th></tr>
<tr><th>Mejora</th><th>Coste</th></tr>
<tr>
<td>La auditoría, en su propio servicio y con su propia base de datos<br>(<b>microservicio, base de datos por servicio</b>)</td>
<td>La auditoría es independiente, y ninguna acción del usuario la espera<br>(<b>disponibilidad</b>)</td>
<td>Otra aplicación y otra base de datos que mantener, y un registro que va un poco por detrás<br>(<b>coste y consistencia eventual</b>)</td>
</tr>
<tr>
<td>El id del evento evita repetidos<br>(<b>Idempotent Consumer</b>)</td>
<td>Se puede reenviar sin miedo<br>(<b>fiabilidad</b>)</td>
<td>No avisa si el repetido trae otros datos</td>
</tr>
<tr>
<td>El registro no se modifica, y los textos van aparte</td>
<td>Un error del servicio, o un <code>UPDATE</code> o <code>DELETE</code> a mano, no altera lo que pasó, y aun así se puede borrar un dato personal<br>(<b>seguridad</b>)</td>
<td>Dos tablas en vez de una<br>(<b>mantenibilidad</b>)</td>
</tr>
</table>

## Criterios de aceptación

**Recepción sin duplicados**

1. Dado un evento válido, entonces responde 201 y lo guarda.
2. Dado el mismo evento otra vez, entonces responde 200 y sigue habiendo uno, con los datos del primero.
3. Dado el mismo evento dos veces a la vez, entonces uno responde 201, el otro 200, y queda uno.
4. Dada una acción del sistema, sin persona, entonces la guarda sin ella.
5. Dada una acción que no es de una incidencia, entonces guarda sobre qué fue.

**Errores**

6. Dada una petición sin la clave o con otra, entonces da 401 y no guarda nada.
7. Dado un cuerpo que no se entiende, entonces da 400 y no guarda nada.
8. Dado un evento incompleto o con datos no válidos, entonces da 422, dice qué falla y no guarda nada.
9. Cada respuesta lleva el identificador de su petición.

**Registro que no se modifica**

10. Dado un evento guardado, cuando alguien intenta cambiarlo o borrarlo en la base de datos, entonces lo rechaza.

**Textos libres**

11. Dado un evento con texto, entonces el texto va a su tabla y en el registro queda solo su huella.
12. Dado un texto guardado, cuando se borra, entonces se puede, y el evento no cambia.
13. Dado un evento sin texto, entonces no guarda ni texto ni huella.

**Arranque y CI**

14. Dado Docker Compose, entonces arranca la base, después el servicio, y responde que está bien.
15. Dado un cambio en su API sin actualizar el contrato, entonces falla un test.
16. Dada una PR que toca el servicio, entonces se ejecutan sus tests. Si no lo toca, se saltan.

## Contrato (ADR-0008)

| Ruta | Quién | Para qué |
|---|---|---|
| `POST /internal/v1/audit-events` | La aplicación, con su clave en `X-Service-Key` | Guardar un evento |

**Qué se envía:** el id del evento, el tipo de acción, su versión, cuándo pasó, la incidencia si la hay, quién lo hizo si fue una persona, y los datos propios de la acción. El detalle está en `services/audit/docs/openapi.json`.

**Lo que va en los datos propios de la acción** (`data`), todo opcional:

| Clave | Qué es |
|---|---|
| `fromStatus` y `toStatus` | El cambio de estado. Van los dos o ninguno |
| `detail` | El texto libre, de 2000 caracteres como mucho |
| `resourceType` y `resourceId` | Sobre qué fue, si no es de una incidencia |

**Qué responde:**

| Respuesta | Cuándo | Qué hace ya el canal de la aplicación |
|---|---|---|
| 201 | Es nuevo y se ha guardado | Lo da por entregado |
| 200 | Ya estaba | Lo da por entregado |
| 400 `MALFORMED_REQUEST` | No se entiende | Lo aparta como fallido |
| 401 `INVALID_SERVICE_KEY` | Falta la clave o no es la buena | Lo deja pendiente y avisa |
| 422 `VALIDATION_ERROR` | No cumple las reglas | Lo aparta como fallido |
| 408, 429, 5xx o ninguna | Está saturado o caído | Lo reintenta |

**Configuración:** la conexión a su base (`AUDIT_DB_URL`, `AUDIT_DB_USER` y `AUDIT_DB_PASSWORD`) y la clave (`AUDIT_SERVICE_KEY`), en variables de entorno (**configuración externa** y **gestión segura de secretos**). En local responde en el puerto 8082, y su estado de salud, en el de gestión (8081, sin publicar).

## Eventos (ADR-0004)

Ninguno dentro de la aplicación. Recibe por HTTP lo que la aplicación enviará en el paso 3 del DD-003.

## Datos (ADR-0005)

Una base de datos propia, `audit`, con dos tablas. `audit_events` es el registro y no se modifica:

| Evento | Quién | Rol | Cambio | Huella del texto |
|---|---|---|---|---|
| `INCIDENT_VALIDATED` | Lucía Pérez | Operador | `REPORTED` → `VALIDATED` | `4b7a…` |
| `INCIDENT_REOPENED` | (sin nombre) | Ciudadano | `RESOLVED` → `REOPENED` | `9f2c…` |

`audit_event_texts` guarda los textos libres, y esta sí se puede borrar:

| Evento | Texto |
|---|---|
| `INCIDENT_VALIDATED` | REPORTED → VALIDATED. Motivo: Hay foto y la dirección es correcta |
| `INCIDENT_REOPENED` | RESOLVED → REOPENED. Motivo: Sigue sin funcionar |

El evento y su texto se guardan en la misma transacción. La huella demuestra que el texto no se ha cambiado. Si se borra, el evento sigue en el registro, pero la huella ya no se puede comprobar.

## Impacto en otros módulos

Ninguno: no cambia nada en `src/`.

**Fuera de los módulos:**

- **Docker Compose:** se añaden dos servicios, el de auditoría y su base.
- **CI:** se añade un trabajo.

## Supuestos

- `[CONFIRMADO]` Lo que no se entiende da 400, y lo que no cumple las reglas, 422.
- `[CONFIRMADO]` Si no es de una incidencia, se envía sobre qué recurso fue.
- `[CONFIRMADO]` Se guarda cualquier tipo de acción con formato válido.
- `[CONFIRMADO]` La cabecera y la clave son las que la aplicación ya usa para enviar.
- `[CONFIRMADO]` No se envían ni el token de usuario ni la cabecera `Idempotency-Key` ([ADR-0026](../../../architecture/adrs/0026-repetir-operaciones-con-idempotency-key.md)): para evitar repetidos basta con el id del evento.
- `[CONFIRMADO]` No necesita protegerse de otros servicios caídos, porque solo recibe (ADR-0020).
- `[INFERIDO]` Un repetido responde 200 sin comparar los datos.
- `[INFERIDO]` Los puertos (8082 en local y 8081 para el estado de salud): ni el diseño ni los ADR los fijan.
- `[INFERIDO]` El manejo de errores se copia, sin librería compartida.

## Preguntas abiertas

Ninguna queda abierta. Las que hubo:

| Pregunta | Qué se decidió | Por qué |
|---|---|---|
| ¿400 o 422 para un evento no válido? | 400 si no se puede leer y 422 si no cumple las reglas | Es lo que hace la aplicación. El canal de envío trata igual los dos |
| Si la acción no es de una incidencia, ¿qué se guarda? | Sobre qué recurso fue: su tipo y su id | El DD-003 lo pide, y el evento no tenía dónde llevarlo |
| ¿Qué pasa con un tipo de acción desconocido? | Se guarda, si su formato es válido | Si no, habría que mantener la lista de tipos en dos sitios |
