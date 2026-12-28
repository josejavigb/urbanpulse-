---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF18]
autor: Jose Javier
fecha: 2026-12-21
---

# 022 · Envío de la auditoría al servicio

## Objetivo

Que la aplicación envíe cada acción auditada al servicio de auditoría, sin dejar de guardarla en `audit_logs`.

El servicio ya sabe recibir ([spec 020](../020-servicio-auditoria-minimo/spec.md)), pero nadie le envía nada. Además, un script compara los dos registros, para poder retirar `audit_logs` más adelante sin perder nada. Se comprueba así: se valida una incidencia y aparece en las dos bases de datos.

## Requisitos funcionales

| Requisito | Qué pide | Cómo se cumple aquí |
|---|---|---|
| RF18 | Registrar acciones administrativas, decisiones asistidas y cambios relevantes | Cada acción queda en los dos registros mientras dura el cambio, y se comprueba que son iguales |

## Alcance

- Incluye:
  - Enviar cada acción auditada, y poder activarlo o no.
  - La configuración en Docker Compose.
  - Un script que compara los dos registros.
  - Un repaso del servicio antes de darlo por bueno (añadido el 26 de diciembre): se cierra un fallo de su clave y se protege mejor el registro.
- Fuera de alcance:
  - Copiar lo que ya había en `audit_logs`, leer del servicio o retirar la tabla (paso 6 del [DD-003](../../../design-docs/DD-003-servicio-auditoria.md)).
  - Tablas resumen y panel (pasos 4 y 5).
  - Las pruebas de carga con el servicio caído (paso 7).
  - Cambiar el canal de envío, o añadir rutas al servicio.

## Decisiones de diseño

1. **Un segundo consumidor envía, y el primero sigue guardando** (**Publish/Subscribe**). Quien publica la acción no cambia.
   - El envío pendiente se guarda en la misma transacción que la acción (**Transactional Outbox**), y así se evita el problema de las **escrituras duales**.
   - Si el servicio está caído, cada envío se intenta hasta 3 veces, con **timeouts** y una espera cada vez mayor (**Retry** con **backoff** y **jitter**). Lo que sigue pendiente se reenvía cada cierto tiempo hasta que llega (**Polling Publisher**).
   - Si falla la mitad de las últimas llamadas, se deja de llamar un rato (**Circuit Breaker**).
   - Lo que el servicio rechaza por no ser válido (400 o 422) no se reenvía solo: se aparta como fallido, y el administrador puede reenviarlo.
   - Puede llegar dos veces (**entrega al menos una vez**), pero con el mismo id, y el servicio descarta el repetido (**Idempotent Consumer**).
   - Con el **teorema CAP**, es AP con **consistencia eventual**: ante un corte, la aplicación sigue y los dos registros se igualan después.
2. **El envío va en `identity`**, como dicen el [ADR-0023](../../../architecture/adrs/0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md) y el modelo de arquitectura. En `shared` no puede ir: necesita el rol y el nombre, que son de `identity`, y como `identity` ya usa `shared`, se crearía un ciclo (**mantenibilidad**).
3. **Se envía fuera de cualquier transacción.** Un servicio lento no retiene conexiones de la base de datos (**rendimiento**).
4. **Del ciudadano solo se envía su id y su rol, nunca su nombre.** Ni se consulta: así el servicio guarda los mínimos datos personales (**minimización de datos**). Del personal va también el nombre, para que el servicio no tenga que pedirlo (**Event-Carried State Transfer**).
5. **El número interno de una incidencia no sale de la aplicación:** fuera solo se conoce por su UUID (**identificador público**). Si la incidencia no tiene UUID, se envía que era una incidencia, sin número.
6. **Apagado por defecto y encendido en Docker Compose**, con una variable de entorno (**configuración externa**). En las pruebas de carga se mide con el envío encendido; apagado, solo como comparación, para ver cuánto cuesta enviar.
7. **La comparación se da por buena con tres ejecuciones que terminen en 0, en días distintos**, y una de ellas tras parar y arrancar el servicio. Es la condición para empezar a retirar `audit_logs` (paso 6 del DD-003). *(28 de diciembre)* La de parar y arrancar es la prueba de la [spec 028](../028-auditoria-parada/spec.md). Faltan las otras dos.
8. **No se espera a la PR [#371](https://github.com/josejavigb/urbanpulse-/pull/371).** Hasta que entre, el evento de elegir un activo urbano llega sin el UUID de la incidencia. Se acepta así: es mejor tener el registro incompleto que perderlo. Ese UUID falta en los dos registros, así que la comparación no cambia. *(26 de diciembre)* La #371 ya está en `develop`: el evento lleva el UUID, y solo falta en las incidencias que guardaron su contexto antes de ese cambio.
9. **El servicio se protege antes de empezar a recibir** (añadido el 26 de diciembre):
   - La clave se comprueba sobre la misma ruta que resuelve Spring, y no sobre el texto de la URL. Sin clave configurada, no arranca (**autenticación** y **gestión segura de secretos**).
   - Cada campo tiene su límite, igual que su columna. Lo que no cabe da 422 y no 500, que la aplicación reintentaría sin fin (**validación de entradas**).
   - La base de datos tampoco deja vaciar el registro con `TRUNCATE` (**seguridad**).
   - Cada evento deja una línea en el log, con el id de su petición y sin datos personales (**logs estructurados** e **identificador de correlación**).

## Justificación del diseño

<table>
<tr><th rowspan="2">Decisión</th><th colspan="2">Trade-offs</th></tr>
<tr><th>Mejora</th><th>Coste</th></tr>
<tr>
<td>Se guarda en los dos sitios durante el cambio</td>
<td>Se puede volver atrás, y se demuestra que no se pierde nada<br>(<b>fiabilidad</b>)</td>
<td>Cada acción se guarda dos veces<br>(<b>coste</b>)</td>
</tr>
<tr>
<td>Se envía aparte, y se reintenta<br>(<b>Transactional Outbox y Polling Publisher</b>)</td>
<td>Con el servicio caído, la aplicación sigue igual<br>(<b>disponibilidad y resiliencia</b>)</td>
<td>El registro nuevo va un poco por detrás. El objetivo del <a href="../../../design-docs/DD-007-observabilidad-sli-slo.md">DD-007</a> es que ningún envío siga pendiente más de 60 s con el servicio en pie<br>(<b>consistencia eventual</b>)</td>
</tr>
<tr>
<td>Un script compara, en vez de fiarse</td>
<td>Encuentra lo que falta, sobra o cambia<br>(<b>fiabilidad</b>)</td>
<td>Hay que ejecutarlo a mano, y repetirlo si algo está en camino<br>(<b>coste</b>)</td>
</tr>
<tr>
<td>La clave, los límites y el registro se protegen en el propio servicio</td>
<td>Nadie escribe sin la clave, y un dato no válido no se reintenta sin fin<br>(<b>seguridad y fiabilidad</b>)</td>
<td>Los límites están en dos sitios, el código y la base de datos<br>(<b>mantenibilidad</b>)</td>
</tr>
</table>

## Criterios de aceptación

**Envío**

1. Dada una acción confirmada con el envío activo, entonces llega al servicio con el mismo id, y también queda en `audit_logs`.
2. Dada una acción que se deshace, entonces no se envía.
3. Dado el servicio caído, entonces todas las acciones terminan bien y, cuando vuelve, le llegan todas solas.
4. Dado un servicio que guarda y se corta antes de responder, entonces se reenvía con el mismo id.
5. Dado un envío en marcha, entonces no hay ninguna transacción abierta.
6. Dado el envío apagado, entonces no se envía nada ni queda nada pendiente.

**Qué se envía**

7. Dada una acción de un ciudadano, entonces van su id y su rol, sin nombre.
8. Dada una del personal, entonces van id, rol y nombre. Si es del sistema, no va nadie.
9. Dada una sobre una incidencia, entonces va su UUID y nunca su número interno. Si no, sobre qué fue.
10. Dada una con cambio de estado o con texto, entonces van. Lo que no existe no se envía.

**Comparación**

11. Dados dos registros iguales, entonces el script lo dice y termina con 0.
12. Dado un evento que falta, sobra o es distinto, entonces dice cuál y en qué, sin enseñar textos ni nombres, y termina con 1.
13. Dado un evento pendiente de enviar, entonces sale como "en camino" y termina con 2.
14. Dado un evento que el servicio rechazó, entonces cuenta como diferencia.
15. Dada una fecha de inicio posterior al momento hasta el que se compara, entonces el script avisa y no dice que los registros son iguales.

**Repaso del servicio**

16. Dada una petición sin la clave que escribe la ruta de otra forma (`/%69nternal/…` o `/internal;x/…`), entonces da 401 y no guarda nada.
17. Dado el servicio sin la variable `AUDIT_SERVICE_KEY`, entonces no arranca.
18. Dado un `TRUNCATE` del registro, entonces la base de datos lo rechaza.
19. Dado un evento sin versión, o con un rol o un nombre más largo de lo que cabe, entonces da 422.
20. Dado un evento cuyo texto no se puede guardar, entonces tampoco se guarda el evento.
21. Dado lo que envía la aplicación, entonces el servicio lo acepta y lo guarda: los dos lados se prueban con los mismos ejemplos.

## Contrato (ADR-0008)

La API de la aplicación no cambia. En la del servicio, la versión del evento pasa a ser obligatoria, y el rol y el nombre tienen un máximo de 32 y 200 caracteres: la aplicación ya lo cumplía. La fecha se envía recortada a microsegundos, como en `audit_logs`, para poder compararlas.

**Configuración:**

| Variable | Por defecto | En Docker Compose |
|---|---|---|
| `URBANPULSE_AUDIT_MODE` | `local`: solo `audit_logs` | `remote`: además se envía |
| `URBANPULSE_DELIVERY_AUDIT_URL` | Vacía | La dirección del servicio |
| `AUDIT_SERVICE_KEY` | Vacía | La misma clave que usa el servicio |

Si falta la dirección o la clave, la aplicación arranca igual, los envíos esperan y el error dice qué variable falta. Para arrancar, la aplicación tampoco espera a que el servicio esté listo.

**El script** se ejecuta con `node scripts/audit-compare/compare.mjs --since <instante>`:

| Termina con | Qué significa |
|---|---|
| 0 | Los dos registros son iguales |
| 1 | Falta, sobra o cambia algo, o el servicio lo rechazó |
| 2 | Todo bien, pero queda algo en camino: se repite más tarde |
| 64 | La fecha no es válida, o es posterior al momento hasta el que se compara |
| 70 | No se ha podido comparar |

- **Solo lee**, y nunca enseña textos ni nombres.
- **Desde cuándo compara:** desde el instante que se le dice, que debe ser posterior a activar el envío, hasta un minuto antes de ejecutarlo.
- **En qué orden:** el script lee primero el registro de la aplicación y después el del servicio, para que un evento que llega entre medias no salga como falta.
- **Qué compara:** el tipo, la fecha, la persona, la incidencia, los estados y el recurso. De los textos, un resumen calculado en cada base (MD5), si no se han borrado.
- **Qué no compara:** el rol ni el nombre, porque `audit_logs` no los guarda.

## Eventos (ADR-0004)

Consume `AuditableAction`, con un segundo consumidor. No publica ninguno.

## Datos (ADR-0005)

No cambia ninguna tabla. Una migración del servicio añade un trigger que impide vaciar el registro con `TRUNCATE`. Al validar una incidencia, la acción queda en los dos sitios con el mismo id, y el servicio guarda además el rol y el nombre:

| Dónde | Id del evento | Acción | Quién |
|---|---|---|---|
| `audit_logs`, en la aplicación | `3f1a…` | `INCIDENT_VALIDATED` | El id del operador |
| `audit_events`, en el servicio | `3f1a…` | `INCIDENT_VALIDATED` | El id, el rol y el nombre |

## Impacto en otros módulos

| Módulo | Qué cambia o qué hace |
|---|---|
| `identity` | Gana dos clases nuevas y no cambia ninguna de las que hay. La PR la revisa @IgnacioUMA |
| `shared` | Se usa su canal de envío (spec [`shared/004`](../../shared/004-canal-de-entrega-entre-servicios/spec.md)) sin cambiarlo. Una propiedad más |
| `urbancontext` | No cambia. El evento de elegir un activo lleva el UUID desde la PR [#371](https://github.com/josejavigb/urbanpulse-/pull/371) |
| `incidents` y `search` | No cambian |

**Fuera de los módulos:** el servicio de auditoría guarda igual que antes, con el código más simple. Además deja en el log una línea por evento, con su id y su tipo, y escribe los logs en JSON en Docker ([ADR-0027](../../../architecture/adrs/0027-observabilidad-y-pruebas-de-carga.md)).

## Supuestos

- `[CONFIRMADO]` Se sigue guardando en `audit_logs` durante el cambio.
- `[CONFIRMADO]` El rol del ciudadano va porque el servicio lo exige. No identifica a nadie.
- `[CONFIRMADO]` El texto puede ser de un ciudadano: se envía, y el servicio lo guarda aparte para poder borrarlo. En `audit_logs` no se puede borrar mientras exista la tabla.
- `[CONFIRMADO]` El número interno de una incidencia no sale de la aplicación.
- `[INFERIDO]` El rol y el nombre son los del momento del envío. Solo se notaría si cambian con el servicio caído.
- `[INFERIDO]` Si la persona ya no existe, se envía su id con el rol `UNKNOWN`: perder el registro sería peor.
- `[INFERIDO]` Al apagar el envío, lo pendiente se queda guardado hasta que se vuelva a encender. Puede saltar la alerta de eventos antiguos (DD-007).

## Preguntas abiertas

Ninguna.
