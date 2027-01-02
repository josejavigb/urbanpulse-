# DD-005 — Imágenes en un servicio externo

| Metadato | Valor |
|---|---|
| Estado | Aceptado (validado por el profesor el 1 de diciembre; ADR derivados: [ADR-0028](../architecture/adrs/0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md), aceptado el 2026-12-08, y [ADR-0031](../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md), aceptado el 2026-12-28) |
| Autoría | Fernando Pinilla Molina |
| Fecha / última revisión | 2026-11-29 / 2027-01-01 |
| Iteración | Segunda iteración: F2 y resiliencia Q7 |
| Revisores | Nacho, José y Juanjo |
| Enlaces | [Issue #191](https://github.com/josejavigb/urbanpulse-/issues/191) · [Plantilla](plantilla.md) · [Reparto](../reparto.md) · [DD-001](DD-001-arquitectura-segunda-iteracion.md) · [C4](../architecture/workspace.dsl) · [OpenAPI](../api/openapi.json) · [ADR-0028](../architecture/adrs/0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md) · [ADR-0031](../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md) · Specs [`incidents/016`](../specs/incidents/016-subida-fiable-de-adjuntos/spec.md) y [`incidents/019`](../specs/incidents/019-almacen-externo-de-adjuntos/spec.md) · [Actualización #233](https://github.com/josejavigb/urbanpulse-/issues/233) |

## 1. Resumen ejecutivo

Ana registra una avería con dos fotos. La incidencia y la primera foto se guardan, pero falla la segunda. Se propone un almacén privado compatible con S3 y subida mediada por el backend, con resultado independiente por fichero y reintentos seguros. Se mantienen permisos por reporte y lectura de adjuntos históricos. La principal dificultad es conciliar proveedor y PostgreSQL cuando una operación falla a mitad.

## 2. Contexto y problema

- **Situación actual verificable:** [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) acepta disco detrás de [AttachmentStorage](../../src/main/java/com/urbanpulse/backend/incidents/storage/AttachmentStorage.java). [AttachmentService](../../src/main/java/com/urbanpulse/backend/incidents/AttachmentService.java) autoriza, comprueba los primeros bytes y su coincidencia con el MIME declarado, escribe el archivo y después sus metadatos. No hace análisis antivirus ni valida íntegramente el contenido. La huella SHA-256 identifica bytes, no prueba que sean inocuos ni deduplica.
- **Problema:** el disco local no es compartido entre instancias y pueden quedar huérfanos. Siguen abiertas D-12, D-14, D-15, D-16 y D-17 en la [deuda P2](../specs/incidents/deuda-tecnica.md): despliegue, huérfanos, cuotas, formatos y EXIF/antivirus. La spec [incidents/005](../specs/incidents/005-adjuntos/spec.md) y la [PR #53](https://github.com/josejavigb/urbanpulse-/pull/53) documentan el punto de partida histórico; los permisos posteriores están en incidents/008.
- **Motivación:** F2 propone un servicio externo. Hoy el [formulario](../../frontend/src/features/incidents/new/NewIncidentPage.tsx) crea la incidencia antes de subir cada fichero y muestra los nombres fallidos y enlace al detalle. No ofrece un reintento directo en esa pantalla. Cinco archivos es límite del cliente, no cuota del servidor.

## 3. Objetivos, no objetivos y alcance

**Objetivos**
- O1. Sacar fotos y vídeos del disco local del servidor. Una segunda instancia debe poder descargar en privado un fichero subido por la primera. Mantener la lectura de evidencias previas.
- O2. Conservar el alta y la primera foto si falla la segunda, permitiendo reintento seguro.

**No objetivos**
- N1. Contratar proveedor, implementar adaptador, ejecutar migración o aprobar ADR en esta entrega.
- N2. Prometer disponibilidad, cuotas o precios no medidos.

**Dentro del alcance:** selección de almacenamiento, subida, descarga, consistencia, transición y verificación. **Fuera del alcance:** cambios de producto y puesta en producción.

## 4. Requisitos y drivers arquitectónicos

| ID | Tipo | Necesidad / escenario | Criterio de aceptación y evidencia | Prioridad |
|---|---|---|---|---|
| RF05, F2 | Funcional | Adjuntar fotos o vídeos válidos a un reporte | Tipo y tamaño verificados en servidor; contrato del adaptador | Alta |
| RF02 | Seguridad | Cada reportante accede solo a su evidencia | 404 para ciudadano ajeno incluso tras unir reportes | Alta |
| R3, Q7 | Calidad: resiliencia | Proveedor cae después del alta | Incidencia y primera foto conservadas; reintento sin duplicados en CI | Alta |
| RC-DD005-01 | Restricción local del DD-005 | Secretos y permisos restringidos | Configuración por entorno y revisión de acceso | Alta |

F2, R3 y Q7 proceden del [reparto](../reparto.md). Véanse los [RF oficiales](../rf.md). Los costes son estimaciones y los objetivos de rendimiento están pendientes de medición.

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [modelo vigente](../architecture/workspace.dsl); el almacén es disco local.
- **Flujo actual:** selección → `POST` del incidente → subida individual → cabecera y MIME → disco y SHA-256 → metadatos → descarga autenticada. El rollback intenta borrar, pero no cubre caída de proceso ni fallo de limpieza. El puerto actual declara `store`, `load`, `delete`, sin garantizar atomicidad ni idempotencia.
- **Dependencias y restricciones.** El [controlador](../../src/main/java/com/urbanpulse/backend/incidents/web/AttachmentController.java) comprueba acceso mediante P2. Hoy el dueño y el personal autorizado leen. #192 propone acotar el acceso del personal. El [DD-001](DD-001-arquitectura-segunda-iteracion.md) define la correlación y la cabecera común `Idempotency-Key`. El presupuesto de la transferencia de medios se especifica en §7.4. Coordinar propiedad con [DD-004 #190](https://github.com/josejavigb/urbanpulse-/issues/190). [#20](https://github.com/josejavigb/urbanpulse-/issues/20) y PR #53 son antecedentes.

## 6. Alternativas consideradas

**Dónde guardar los archivos**

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | Objetos privados compatibles con S3 | Comparte objetos entre instancias; encaja con AWS | Coste por almacenamiento, solicitudes y transferencia; operación y dependencia externa | [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) |
| B | Cloudinary | Servicio especializado para fotos y vídeos | Configuración de acceso y transformaciones; dependencia del proveedor | [Acceso a medios](https://cloudinary.com/documentation/control_access_to_media): `private` puede dejar derivados públicos, `authenticated` protege ambos |
| C | Disco con volumen | Referencia local sencilla | Copias y disponibilidad compartida a cargo del equipo | D-12 y D-13 |

**Cómo subir los archivos**

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| D | Subida mediada por backend | Autorización y validación antes de enviar | La API consume ancho de banda y recursos | Flujo actual |
| E | Subida directa firmada | Menos transferencia por la API | Confirmación y validación posteriores, tratamiento de objetos no validados | [URL prefirmadas S3](https://docs.aws.amazon.com/AmazonS3/latest/userguide/using-presigned-url.html) pueden reutilizarse hasta caducar |

**Elección propuesta.** Adoptar A y D. Permiten autorizar antes de enviar y compartir evidencias entre instancias. En clase se propone [SeaweedFS en Docker Compose](https://github.com/seaweedfs/seaweedfs) como almacén privado independiente con API S3. El mismo adaptador recibe por configuración el endpoint, el depósito y las credenciales. C sirve para leer adjuntos anteriores durante la migración. Reconsiderar E si las medidas de tráfico o latencia lo justifican.

**Coste y cuota para decidir.** Supuesto ilustrativo de un mes completo con 1.000 fotos de 2 MiB retenidas, una escritura y cuatro descargas por foto. Equivale a 1,95 GiB almacenados y 7,81 GiB leídos. No incluye vídeos, copias ni tráfico del backend.

| Opción | Aplicación al supuesto |
|---|---|
| S3 Standard | En Virginia del Norte (`us-east-1`), el primer tramo de almacenamiento cuesta 0,023 USD por GiB-mes, con 0,005 USD por 1.000 PUT y 0,0004 USD por 1.000 GET. Para un mes, (2.000 ÷ 1.024) × 0,023 + 1 × 0,005 + 4 × 0,0004 ≈ **0,052 USD**. El ejemplo excluye solicitudes de conciliación y reenvío, transferencia, copias, impuestos y créditos. Para desplegar, recalcular con la región y cuenta de clase. AWS anuncia hasta 200 USD en créditos para nuevas cuentas elegibles. El plan gratuito dura como máximo seis meses. [Unidades de facturación](https://aws.amazon.com/s3/pricing/#S3_Pricing_Details) · [Catálogo regional de AWS](https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AmazonS3/20261127223327/us-east-1/index.json) · [Condiciones del plan gratuito](https://aws.amazon.com/free/) |
| Cloudinary | El plan gratuito anuncia **25 créditos mensuales** compartidos entre almacenamiento, entrega y transformaciones. Para el ejemplo de fotos sin derivados, el orden de magnitud es 10 créditos. Antes de elegirlo, probar la descarga privada y el límite por archivo con una imagen y un vídeo de 20 MiB. [Plan y cuotas](https://cloudinary.com/pricing) |
| SeaweedFS en clase | Se utiliza el equipo del laboratorio, con un volumen persistente propio y sin factura de nube. Medir espacio del volumen y recuperación tras reiniciar el almacén. La demo comprueba la integración local. |

Las tarifas de S3 se comprobaron el 29/11/2026 y las demás referencias de coste el 27/11/2026. Los importes son estimaciones de diseño.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** se incorpora un proveedor privado como sistema externo propuesto.
- **Contenedores (L2):** backend → puerto de almacenamiento → proveedor; PostgreSQL conserva metadatos. En la demo dos instancias del backend usan el mismo depósito de Compose y la misma base de datos. Se conserva el lector de disco para evidencias previas.
- **Componentes (L3):** P2 conserva la autorización; ningún cliente recibe credenciales del proveedor.
- **Secuencia:** alta confirmada → foto 1 guardada → foto 2 falla o queda pendiente → ciudadano ve el resultado de cada archivo y puede reintentar solo la segunda.

### 7.2. Interfaces y contratos

El alta de la incidencia y la subida de cada fichero son peticiones independientes. En la subida el cliente envía `Idempotency-Key` con un UUID por fichero. Conserva esa clave al repetir la segunda foto aunque la primera ya esté disponible. P2 verifica acceso al reporte y limita el tamaño antes de contactar con el almacén. Un éxito confirmado devuelve el adjunto (201). Una escritura de resultado incierto devuelve 202, un identificador de operación y una referencia de consulta autenticada. Si la respuesta se pierde, el cliente puede consultar el estado con el identificador del reporte y la misma `Idempotency-Key`, sin reenviar el fichero. P2 autentica al solicitante, verifica el acceso al reporte y busca la reserva por actor, reporte y clave. Repetir la clave devuelve el adjunto existente o el estado pendiente. Cambiar el contenido con la misma clave da 409. La descarga autorizada solo sirve objetos disponibles. Concretar el DTO, la consulta de operación y el periodo de retención en [OpenAPI](../api/openapi.json) y #199.

### 7.3. Modelo y gestión de datos

El adjunto conserva reporte de origen, autor y ubicación (disco histórico o proveedor). Unir incidencias conserva los mismos permisos por reporte. P2 reserva una fila `PENDING` **antes** de enviar el objeto. Una restricción única por actor, reporte y clave de idempotencia identifica la subida lógica. La fila contiene una clave física aleatoria, privada y estable, tamaño, huella del contenido recibido y huella de los bytes que se enviarán. El reintento debe reproducir la misma transformación. La descarga resuelve el identificador de adjunto y comprueba el permiso en cada petición.

En fotos se retira EXIF antes de transmitirlas y de calcular la huella del objeto. Las coordenadas incrustadas pueden identificar a una persona, aunque no sean necesarias para gestionar la incidencia. Se aplica minimización en origen conforme a los arts. 4.1 y 5.1.c del [Reglamento (UE) 2016/679](https://eur-lex.europa.eu/legal-content/ES/TXT/?uri=CELEX:32016R0679). La ubicación declarada en el reporte se gestiona por separado. La spec definirá el tratamiento de metadatos de vídeo y de formatos que el servidor no pueda sanear.

### 7.4. Fallos, concurrencia y resiliencia

Cada fichero tiene una sola reserva y una sola clave de objeto. El adaptador crea el objeto con condición de ausencia. Si ya existe, comprueba longitud y suma de comprobación de los bytes antes de marcar la fila `AVAILABLE`. Un ETag por sí solo no acredita SHA-256. La transición solo procede desde una reserva vigente. #199 debe probar escritura condicional y verificación con la versión concreta del almacén.

| Situación | Qué hace P2 y qué ve el ciudadano |
|---|---|
| Falla la segunda foto | El alta y la primera foto siguen disponibles. La interfaz conserva el nombre y estado de la segunda y permite reintentar solo ese fichero. |
| Timeout o caída después de guardar los bytes | La reserva sigue pendiente. La conciliación consulta la misma clave y verifica el contenido. Si coincide, marca disponible. Si la comprobación detecta otros bytes, bloquea la publicación y registra el fallo. |
| Se interrumpe el envío antes de guardar el objeto | Tras comprobar la ausencia, el cliente puede reenviar una vez el mismo fichero con la misma clave. Una escritura tardía compite mediante creación condicional y nunca reemplaza un objeto publicado. |
| Falta un objeto que figuraba disponible | Se informa de fallo recuperable y se investiga o restaura desde copia. Se conserva la referencia para reparar el adjunto. |
| Limpieza D-14 | Una tarea periódica revisa pendientes antiguos y objetos sin referencia. Comprueba huella y estado, excluye cargas activas y copias de migración, y vuelve a comprobar la reserva bajo bloqueo. Primero caduca la reserva y después elimina el objeto tras el plazo de gracia. La clave nunca se reasigna. Una escritura que llegue tras caducar queda para la siguiente pasada y no se puede publicar. |

**Excepción a RQ-04 para la escritura de ficheros de hasta 20 MiB.** El [DD-001](DD-001-arquitectura-segunda-iteracion.md) propone 2 s de conexión, 5 s de lectura por intento, hasta 3 intentos y 15 s en total. En la subida, la transferencia de los bytes puede necesitar más tiempo y un timeout puede llegar después de que el proveedor haya guardado el objeto. El presupuesto inicial, pendiente de medir, mantiene 2 s para conectar y da hasta 60 s al único intento de escritura del SDK, incluidos conexión y envío. La petición completa dispone de hasta 120 s para recepción desde el móvil, validación y respuesta. El backend usa el menor de 60 s y el tiempo restante. El cliente y el proxy deben cubrir ese plazo.

Ante un timeout, un 429 o un 5xx, el cliente consulta el estado de la operación y respeta `Retry-After` si se recibe. P2 concilia el resultado incierto comprobando la misma clave de objeto, la longitud y la huella. Si confirma que el objeto está ausente, el cliente puede reenviar una vez el mismo fichero con la misma `Idempotency-Key`. Ese reenvío es una petición nueva con un único intento del SDK. Si el resultado sigue incierto, la operación queda pendiente de conciliación. Ante errores de formato, permisos o contenido distinto, se muestra el error directamente.

Se propone empezar sin *circuit breaker*. La subida es independiente del alta y los intentos tienen límite. Medir latencia, concurrencia y saturación en la demo. Si una caída sostenida agota el pool o perjudica al alta, revisar la decisión con el *Circuit Breaker* de Resilience4j, la librería común que adopta el DD-001 (7.4). Con la misma medición se decide si hace falta un *Bulkhead* para las subidas, como contempla el DD-001.

### 7.5. Seguridad

Validar tamaño y cabecera real en servidor, además del MIME declarado. El backend limita hoy cada archivo a 20 MiB y la petición a 21 MiB ([configuración](../../src/main/resources/application.yml)); la validación por cabecera no analiza malware ni distingue todos los MP4 solo audio. Decidir cuotas por usuario y reporte, MOV y análisis o cuarentena antes de abrir el servicio. Secretos por entorno y privilegio mínimo. Cifrado en tránsito y depósito privado. La descarga mediada aplica permisos por reporte, incluidos alias y separaciones. No se emiten URL firmadas en esta propuesta; si se adoptaran, podrían reutilizarse hasta su vencimiento y una descarga ya iniciada puede continuar.

### 7.6. Operación y despliegue

Registrar fallos, operaciones pendientes antiguas y resultados de conciliación sin contenido, EXIF ni secretos. Definir alertas, retención y coste tras establecer línea base con DD-007; no hay umbrales aprobados. Proteger copias y fuentes de migración hasta verificar retorno. Se propone que el CI use disco y un proveedor simulado; la demo de Compose verificará el adaptador S3 con un almacén real y aislado. Una prueba en el despliegue final será necesaria para permisos, cuotas y comportamiento operativo del proveedor elegido.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Objetos privados compatibles con S3 | Acceso compartido y adaptación a AWS | Coste y operación externos | Sí, nuevo ADR que sustituya ADR-0010 |
| Subida y descarga por backend | Control uniforme de acceso y validación | Transferencia adicional en API | Evaluar en el mismo ADR |
| Conciliación y reintento por archivo | Recuperación de resultados inciertos | Estado persistente y limpieza | Sí, si cambia garantías y operación |

El [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) queda sustituido por el [ADR-0031](../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md), aceptado el 2026-12-28.

## 9. Plan de implementación y migración

1. Aprobar diseño, ADR y specs de [#198](https://github.com/josejavigb/urbanpulse-/issues/198), [#199](https://github.com/josejavigb/urbanpulse-/issues/199) y [#200](https://github.com/josejavigb/urbanpulse-/issues/200).
2. Mantener lector de disco. Inventariar metadatos y ficheros; transformar EXIF según política aprobada y copiar con clave estable. Comprobar huellas del original y del resultado por separado antes de conmutar la referencia.
3. Conservar originales y copias protegidas durante el periodo de retorno; verificar descargas de objetos viejos y nuevos. No borrar cargas activas ni fuentes necesarias para recuperación.
4. Para volver atrás, mantener accesible el proveedor de las fotos creadas tras el corte o copiarlas de vuelta y verificar antes de desactivarlo. Acordar si la copia local conserva el original o la versión sin EXIF.

**Dependencias:** DD-001, permisos de #192 y modelo de DD-004. **Impacto en versiones anteriores:** descargas existentes siguen resolviendo su ubicación y autorización durante la transición.

## 10. Estrategia de verificación y evaluación

| Requisito | Prueba/experimento | Entorno y datos | Métrica / umbral | Evidencia esperada |
|---|---|---|---|---|
| RF05 | Contrato guardar, leer y borrar; tipo falso y límite | Disco y proveedor simulado en CI | Bytes y huella coherentes | Tests de adaptador e integración |
| F2, Q7 | Alta y dos fotos. Inyectar timeout en la segunda y hacer que el primer envío termine tarde | Testcontainers y adaptador controlable | Una incidencia, un adjunto visible por fichero verificado y una sola clave física para el reintento | Test de concurrencia y fallo parcial |
| RF02, Q7 | Perder la respuesta 202 de la segunda foto y consultar con el reporte y la clave original | Dos cuentas y una reserva pendiente en el adaptador simulado | El autor recupera la misma operación sin reenviar los bytes. Otro ciudadano recibe 404. El alta y la primera foto se conservan | Prueba de integración en #199 |
| F2, O1 | Subir por instancia A, descargar por B. Interrumpir el almacén en la segunda foto, restaurarlo y reintentarla desde B. Intentar descargar como otro ciudadano | Compose con dos instancias, una BD, SeaweedFS privado y dos cuentas | Primera foto íntegra, segunda recuperada una vez, SHA-256 esperado y 404 para el ciudadano ajeno | Demostración reproducible antes de AWS |
| Q7 | Enviar 20 MiB bajo latencia y con proveedor caído | Compose con fallos controlados | Registrar duración, intentos, concurrencia y efecto en altas. Contrastar con los presupuestos de §7.4 | Trazas sin contenido privado y ajuste de la spec |
| RF02 | Ana intenta descargar foto de Luis tras unión | Dos ciudadanos y personal autorizado | Ciudadano ajeno recibe 404 | Tests web y de integración |
| D-14, D-15, D-16, D-17 | Cuota, huérfano, carga activa, MOV y EXIF GPS | Simulador y ficheros de prueba | Conserva referencias y respeta política aprobada | Tests de regresión |
| Migración | Leer anteriores y nuevos y ensayar reversión | Copia de BD y almacenes simulados | Sin pérdida ni exposición accidental | Informe de integridad |

Son pruebas propuestas, no ejecutadas. La simulación de CI no demuestra disponibilidad, precios o permisos efectivos del proveedor real.

## 11. Riesgos, hipótesis y cuestiones abiertas

| ID | Tipo | Descripción | Impacto | Acción y responsable |
|---|---|---|---|---|
| H-1 | Hipótesis | Proveedor de objetos cubre coste y disponibilidad | Operación y presupuesto | Nacho y Fernando contrastan región, cuenta y tarifas |
| R-1 | Riesgo | Fallo entre BD y objeto o escritura tardía | Huérfano o duplicado | Fernando define garantías del adaptador y ensayo Q7 |
| Q-1 | Pregunta | ¿Cuotas, MOV, retención y periodo de reconciliación? | Privacidad y costes | Fernando y Juanjo deciden en #199 |
| Q-2 | Pregunta | ¿Tratamiento de vídeo, EXIF y análisis malicioso? | Privacidad y seguridad | Equipo acuerda política y alcance |
| Q-3 | Pregunta | ¿Cómo se muestra y reintenta cada fallo en móvil? | Experiencia ciudadana | Juanjo y Fernando acuerdan contrato |
| Q-4 | Pregunta | ¿Qué plazos confirma la demo, cuánto se retienen las claves y qué personal autoriza #192? | Recuperación y acceso | Nacho y Fernando coordinan DD-001 y #192 |

## 12. Revisión y resultado

- **Comentarios de revisión:** Nacho pidió corregir O1, comparar costes y acotar los reintentos. José propuso el almacén local en Compose, la reserva previa y la referencia de privacidad. [Discusión de la PR #213](https://github.com/josejavigb/urbanpulse-/pull/213).
- **Resolución.** Aceptado: validado por el profesor el 1 de diciembre y con sus dos ADR derivados aceptados. El 29/11 se corrigieron los enlaces y el cálculo de costes de S3 y se justificó la excepción a RQ-04. [Nacho](https://github.com/josejavigb/urbanpulse-/pull/213#pullrequestreview-6104611239), [José](https://github.com/josejavigb/urbanpulse-/pull/213#pullrequestreview-6104716611) y [Juanjo](https://github.com/josejavigb/urbanpulse-/pull/213#pullrequestreview-6104797034) aprobaron la revisión técnica de `3db2277`. Juanjo revisó el contrato de reintento y el acceso desde el detalle. La revisión posterior precisa cómo recuperar el estado si se pierde la respuesta 202. El ensayo con dos instancias en Compose queda pendiente.
- **Validación del profesor (1 de diciembre):** le vale HTTP con *outbox*, pide un contenedor para cada base de datos (DD-001) y la entrega final es a principios de enero. No revisa el detalle de cada DD; las demás preguntas las decide el equipo.
- **Decisiones registradas:** [ADR-0028](../architecture/adrs/0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md) (subida con reserva, 2026-12-08) y [ADR-0031](../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md) (almacén de objetos, 2026-12-28), que sustituye al ADR-0010.
- **Diferencias observadas tras implementar (revisado el 2027-01-01 contra develop):** la subida con reserva está implementada en la spec [`incidents/016`](../specs/incidents/016-subida-fiable-de-adjuntos/spec.md) y el almacén de objetos en la [`incidents/019`](../specs/incidents/019-almacen-externo-de-adjuntos/spec.md). Lo que cambió respecto al diseño:
  - **`Idempotency-Key` opcional.** §7.2 la pide en cada subida, pero el servidor la acepta sin ella y el frontend todavía no la envía (deuda D-31 de [`incidents`](../specs/incidents/deuda-tecnica.md)). Sin la clave no hay reserva: un resultado incierto da 503 en lugar de 202, y reintentar es volver a subir el fichero desde el detalle. La reserva, el 202 con `Location` y la consulta `GET /api/v1/incidents/{id}/attachment-uploads/{idempotencyKey}` solo se usan con clave.
  - **Reserva por incidencia, no por reporte.** La restricción única es `(uploader_id, incident_id, idempotency_key)`. Después de unir, dos subidas del mismo autor con la misma clave chocan, y la de la absorbida pierde la suya (deuda D-38).
  - **Un 429 del almacén es un fallo definitivo** (503), no un resultado incierto como decía §7.4; lo incierto es el 409, un 5xx, el tiempo agotado o la conexión cortada (spec `incidents/019`, "Diseño").
  - **Cuotas.** 10 adjuntos por incidencia y 200 MiB por usuario en 24 h, configurables (spec `incidents/016`). Con subidas simultáneas se pueden superar en una petición por subida (deuda D-15), y tras unir la cuota cuenta todos los reportes de la incidencia operativa (deuda D-40).
  - **Saneado.** Solo se quitan los metadatos de las fotos JPEG y PNG (deuda D-17). Los vídeos conservan los suyos (deuda D-28), una foto cuya cabecera no se puede analizar se guarda tal cual (deuda D-30) y no hay antivirus (deuda D-29). El MP4 o MOV solo de audio sigue pasando (deuda D-16).
  - **Sin migración de los adjuntos anteriores.** §9 proponía copiarlos al almacén. Se quedan en disco y se leen por su `storage_location`; volver a `LOCAL` es cambiar una variable ([ADR-0031](../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md), deuda D-41).
  - **Conexiones de la base de datos.** No estaba en el diseño: la subida y la descarga hablan con el almacén fuera de la transacción, para que un almacén colgado no agote el pool (spec `incidents/019`). Quedan dos caminos que sí esperan con la conexión: la conciliación y el borrado tras deshacer una subida sin clave (deuda D-43).
  - **Descarga en memoria.** Cada descarga lee el objeto entero, hasta 20 MiB, antes de responder, para que un fallo del almacén sea un 503 y no una respuesta cortada (deuda D-42).
  - **Pruebas.** §7.6 proponía disco y un proveedor simulado en el CI. El contrato del puerto se ejecuta además contra SeaweedFS con Testcontainers, y la caída del almacén se prueba parándolo, colgándolo y cortando su respuesta (deuda D-24).
  - **Pendiente de comprobar:** el ensayo con dos instancias en Compose de §10 no está registrado, y los permisos y cuotas de Amazon S3 solo se comprueban en el despliegue (#247).

## Checklist de aprobación

- [x] Problema y alcance delimitados.
- [x] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [x] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [x] Diagramas, datos y contratos coherentes.
- [x] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [x] Criterios de aceptación verificables y plan de pruebas reproducible.
- [x] Riesgos y cuestiones abiertas explícitos.
- [x] Revisión técnica de `3db2277` realizada. ADR-0010 enlazado en §2; ADR-0031 en §8, y ADR-0028 y ADR-0031 en §12.
