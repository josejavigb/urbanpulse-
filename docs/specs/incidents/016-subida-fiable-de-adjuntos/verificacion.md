# Verificación de las pruebas de fallo del proveedor (#200)

Spec [016](spec.md), paso 9 del [plan](plan.md). Evidencia de que la subida con `Idempotency-Key` se recupera de los fallos del almacén, y de qué residuos quedan.

## Cómo se provocan los fallos

Todos los escenarios usan PostgreSQL real (Testcontainers), HTTP con MockMvc y el doble `InMemoryObjectAttachmentStorage` como almacén `OBJECT` activo, sin claves ni red reales. El doble se recupera (`recover()`) antes de cada test.

| Situación | Cómo se provoca en el doble | Qué simula |
|---|---|---|
| Fallo de conexión | `failOn(Operation.STORE)`: `store` lanza `AttachmentStorageUnavailableException` sin guardar nada | El proveedor rechaza la conexión antes de escribir |
| Tiempo agotado después de guardar | `timeOutOnStore(StoreTimeout.AFTER_WRITING)`: guarda el objeto (creación condicional) y lanza `AttachmentStorageOutcomeUnknownException` | La escritura llega, pero el backend no recibe la respuesta |
| Tiempo agotado antes de guardar | `timeOutOnStore(StoreTimeout.BEFORE_WRITING)`: lanza la misma excepción sin guardar | La petición se pierde por el camino |
| Recuperación | `recover()`: quita fallos y tiempos agotados | El proveedor vuelve a responder |

El paso del tiempo se simula sin reloj simulado: los tests retrasan `attempted_at` de la fila (3 minutos para vencer el plazo del intento de 2 minutos; 20 minutos para superar `reconcile-after` de 15) y llaman directamente a `AttachmentReconciliationTask.reconcile()`. Las dos clases comparten contexto de Spring (misma base de datos y mismo doble), así que las aserciones miran las filas y los objetos de cada test, no totales.

## Matriz por escenario

Test: `AttachmentUploadIntegrationTest`, sección "Pruebas de fallo del proveedor". Los recuentos de objetos y de llamadas a `store` (`STORE`) son relativos al inicio del test.

| Escenario (criterio) | Test | Respuesta HTTP | Fila tras el fallo | Objetos y `STORE` tras el fallo | Después de reintentar o conciliar | Residuos finales |
|---|---|---|---|---|---|---|
| Fallo de conexión antes de escribir (4) | `failure_connectionRefusedBeforeWriting_returns503FailedAndRetryStoresOnceUnderReservedKey` | 503 `ATTACHMENT_STORAGE_UNAVAILABLE` | `FAILED` (1 fila, con clave física reservada) | 0 objetos; `STORE` +1 (un solo intento) | Con el proveedor recuperado, el reintento con la misma clave da 201; la fila pasa a `AVAILABLE` con la misma clave física; 1 objeto, `STORE` +2 en total. La conciliación posterior no cambia nada | 1 fila `AVAILABLE`, 1 objeto, ninguno huérfano |
| Tiempo agotado después de guardar (1 y 2) | `failure_timeoutAfterWriting_returns202AndReconciliationPublishes` | 202 `PENDING` (con `Location`). La incidencia y la primera foto no cambian; el listado solo muestra la primera | `PENDING` (1 `AVAILABLE` + 1 `PENDING`) | +1 objeto (ya guardado); `STORE` +1. `GET attachment-uploads/{clave}` da `PENDING` | Tras vencer el intento y conciliar: la fila pasa a `AVAILABLE`, el `GET` da 200 `AVAILABLE` con el adjunto sin reenviar el fichero, el listado muestra las dos fotos. Sin objetos nuevos ni `STORE` adicionales; el objeto coincide con la huella reservada | 2 filas `AVAILABLE`, 1 objeto nuevo referenciado, ningún huérfano |
| Tiempo agotado antes de guardar (4) | `failure_timeoutBeforeWriting_returns202AndRetryAfterLeaseStoresOnce` | 202 `PENDING` | `PENDING` (1 fila) | 0 objetos; `STORE` +1; `inspect` de la clave física, vacío | Con el plazo del intento vencido (no el de la conciliación), `reconcile()` no toca la fila (sigue `PENDING`). El reintento con la misma clave da 201 y escribe una vez bajo la misma clave física: 1 objeto, `STORE` +2 en total. La conciliación posterior no cambia nada | 1 fila `AVAILABLE`, 1 objeto, ningún huérfano |
| Reintento tras recuperar (3) | `failure_afterRecover_retrySameKeyReturnsSameAttachment` | Primero 202 (tiempo agotado tras guardar); tras recuperar, 201 con el mismo adjunto. Repetirlo da el mismo cuerpo | `PENDING` y después `AVAILABLE` | El objeto ya existía (+1); el reintento no escribe: `STORE` sin cambios y objetos sin cambios | El reintento comprueba el objeto, coincide y publica. Una segunda repetición y la consulta de la operación devuelven lo mismo (`AVAILABLE`, mismo id) | 1 fila `AVAILABLE`, 1 objeto, sin escrituras repetidas |

## Salida de Surefire

Comando, en PowerShell, sobre la rama `feature/incident-attachment-uploads`:

```
.\mvnw.cmd -B '-Dtest=AttachmentUploadIntegrationTest,AttachmentReconciliationIntegrationTest' test
```

Resultado de esta ejecución (2026-12-06):

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 40.84 s -- in com.urbanpulse.backend.incidents.AttachmentReconciliationIntegrationTest
[INFO] Tests run: 25, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 4.629 s -- in com.urbanpulse.backend.incidents.AttachmentUploadIntegrationTest
[INFO] Tests run: 37, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

Los 4 tests de #200 forman parte de los 25 de `AttachmentUploadIntegrationTest`. Los 4,6 s de esta clase frente a los 40,8 s de la otra muestran que comparten el contexto de Spring: solo se arranca una vez.

## Ejemplo de log de la conciliación

Línea real de esta ejecución, la de `failure_timeoutAfterWriting_returns202AndReconciliationPublishes` (publica una reserva `PENDING` cuyo objeto estaba guardado). Solo lleva recuentos: ni claves físicas, ni contenido, ni metadatos.

```
2026-12-06T22:35:55.645+01:00  INFO [] 37808 --- [urbanpulse-backend] [           main] c.u.b.i.AttachmentReconciliationTask     : Conciliacion de adjuntos: ReconciliationResult[expired=0, published=1, failed=0, blocked=0, orphansDeleted=0]
```

Otras líneas de la misma ejecución, de los tests de conciliación, que identifican el adjunto y la incidencia sin dato sensible:

```
c.u.b.i.AttachmentReconciliationTask     : El objeto del adjunto 5 de la incidencia 4 no existe: la subida pasa a FAILED
c.u.b.i.AttachmentReconciliationTask     : El objeto del adjunto 3 de la incidencia 2 no coincide con lo reservado: la subida pasa a FAILED y no se publica
```

## Lo que queda fuera

- **Adaptador real (D-24).** El almacén externo sigue simulado: los fallos reales de un S3 (cabeceras, reintentos del SDK, consistencia) no se prueban. Se resuelve con el adaptador de #198.
- **Corte a mitad de la descarga.** Solo se prueban los fallos al escribir. Si el almacén se corta mientras se sirve un objeto, la descarga falla sin reintento ni reconciliación.
- **Ficheros `.part` residuales tras una caída.** Si el proceso cae durante una escritura en disco, puede quedar un `.part`. El barrido no los lista, así que queda como residuo menor.
- **Cuota no estricta con subidas simultáneas.** La cuota se comprueba antes de reservar: dos subidas simultáneas pueden superarla (D-15).
- **Ficheros corruptos sin cabecera analizable.** Si la cabecera de una foto no se puede analizar, se guarda tal cual, sin quitar metadatos. Los ficheros con cabecera reconocida pero cortados sí pierden los metadatos.
- **Comprobación del objeto con la fila bloqueada.** La conciliación comprueba cada objeto (`inspect`) dentro de la transacción que bloquea su fila. Con un almacén lento, esa conexión y ese bloqueo duran lo que tarde la comprobación. Lo acotan que la fila se toma con `SKIP LOCKED` (nadie espera por ella) y que la pasada es cada 10 minutos. Se revisará con el adaptador real (D-24): si hace falta, se marcará la fila, se comprobará fuera de la transacción y se volverá a bloquear para publicar.
