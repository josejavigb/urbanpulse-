# DD-005 — Imágenes en un servicio externo

| Metadato | Valor |
|---|---|
| Estado | Borrador |
| Autoría | Fernando Pinilla Molina |
| Fecha / última revisión | 2026-11-20 |
| Iteración | Segunda iteración: F2 y resiliencia Q7 |
| Revisores | Nacho y Juanjo; revisión pendiente |
| Enlaces | [Issue #191](https://github.com/josejavigb/urbanpulse-/issues/191) · [Plantilla y reparto, PR #187](https://github.com/josejavigb/urbanpulse-/pull/187) · [DD-001, PR #189](https://github.com/josejavigb/urbanpulse-/pull/189) · [C4](../architecture/workspace.dsl) · [OpenAPI](../api/openapi.json) |

## 1. Resumen ejecutivo

Ana registra una avería con dos fotos. La incidencia y la primera foto se guardan, pero falla la segunda. Se propone un almacén privado compatible con S3 y subida mediada por el backend, con resultado independiente por fichero y reintentos seguros. Se mantienen permisos por reporte y lectura de adjuntos históricos. La principal dificultad es conciliar proveedor y PostgreSQL cuando una operación falla a mitad.

## 2. Contexto y problema

- **Situación actual verificable:** [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) acepta disco detrás de [AttachmentStorage](../../src/main/java/com/urbanpulse/backend/incidents/storage/AttachmentStorage.java). [AttachmentService](../../src/main/java/com/urbanpulse/backend/incidents/AttachmentService.java) autoriza, comprueba los primeros bytes y su coincidencia con el MIME declarado, escribe el archivo y después sus metadatos. No hace análisis antivirus ni valida íntegramente el contenido. La huella SHA-256 identifica bytes, no prueba que sean inocuos ni deduplica.
- **Problema:** el disco local no es compartido entre instancias y pueden quedar huérfanos. Siguen abiertas D-12, D-14, D-15, D-16 y D-17 en la [deuda P2](../specs/incidents/deuda-tecnica.md): despliegue, huérfanos, cuotas, formatos y EXIF/antivirus. La spec [incidents/005](../specs/incidents/005-adjuntos/spec.md) y la [PR #53](https://github.com/josejavigb/urbanpulse-/pull/53) documentan el punto de partida histórico; los permisos posteriores están en incidents/008.
- **Motivación:** F2 propone un servicio externo. Hoy el [formulario](../../frontend/src/features/incidents/new/NewIncidentPage.tsx) crea la incidencia antes de subir cada fichero y muestra los nombres fallidos y enlace al detalle. No ofrece un reintento directo en esa pantalla. Cinco archivos es límite del cliente, no cuota del servidor.

## 3. Objetivos, no objetivos y alcance

**Objetivos**
- O1. Almacenar fotos y vídeos fuera de PostgreSQL con acceso privado y lectura de evidencias previas.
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
| RC-01 | Restricción | Secretos y permisos restringidos | Configuración por entorno y revisión de acceso | Alta |

[RF oficiales](../rf.md); F2, R3 y Q7 proceden del [reparto propuesto](https://github.com/josejavigb/urbanpulse-/blob/docs/iteration-2-planning/docs/reparto.md). No hay SLO o tarifas acordados.

## 5. Arquitectura actual y dependencias

- **C4 Contexto/Contenedores:** [modelo vigente](../architecture/workspace.dsl); el almacén es disco local.
- **Flujo actual:** selección → `POST` del incidente → subida individual → cabecera y MIME → disco y SHA-256 → metadatos → descarga autenticada. El rollback intenta borrar, pero no cubre caída de proceso ni fallo de limpieza. El puerto actual declara `store`, `load`, `delete`, sin garantizar atomicidad ni idempotencia.
- **Dependencias y restricciones:** el [controlador](../../src/main/java/com/urbanpulse/backend/incidents/web/AttachmentController.java) comprueba acceso mediante P2. Hoy el dueño y el personal autorizado leen; #192 propone acotar acceso del personal. [DD-001](https://github.com/josejavigb/urbanpulse-/pull/189) está en borrador; correlación y resiliencia común dependen de su revisión. Coordinar propiedad con [DD-004 #190](https://github.com/josejavigb/urbanpulse-/issues/190). [#20](https://github.com/josejavigb/urbanpulse-/issues/20) y PR #53 son antecedentes, no especificación actual completa de roles.

## 6. Alternativas consideradas

| Alternativa | Descripción | Ventajas | Inconvenientes / riesgos | Evidencia disponible |
|---|---|---|---|---|
| A | Objetos privados compatibles con S3 | Comparte objetos entre instancias; encaja con AWS | Coste por almacenamiento, solicitudes y transferencia; operación y dependencia externa | [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) |
| B | Cloudinary | Servicio especializado para fotos y vídeos | Configuración de acceso y transformaciones; dependencia del proveedor | [Acceso a medios](https://cloudinary.com/documentation/control_access_to_media): `private` puede dejar derivados públicos, `authenticated` protege ambos |
| C | Disco con volumen | Referencia local sencilla | Copias y disponibilidad compartida a cargo del equipo | D-12 y D-13 |
| D | Subida mediada por backend | Autorización y validación antes de enviar | La API consume ancho de banda y recursos | Flujo actual |
| E | Subida directa firmada | Menos transferencia por la API | Confirmación y validación posteriores, tratamiento de objetos no validados | [URL prefirmadas S3](https://docs.aws.amazon.com/AmazonS3/latest/userguide/using-presigned-url.html) pueden reutilizarse hasta caducar |

**Criterios de comparación:** coste, complejidad, disponibilidad, privacidad y operación local. **Elección propuesta y justificación:** A para despliegue futuro y D para la subida; C para desarrollo. Las fuentes oficiales se consultaron el 19/11/2026. No se han comprobado tarifas, región ni cuota gratuita: deben evaluarse con volúmenes reales antes de contratar. Reconsiderar la vía directa si las mediciones de transferencia justifican su complejidad.

## 7. Diseño propuesto

### 7.1. Visión y diagramas C4

- **Contexto (L1):** se incorpora un proveedor privado como sistema externo propuesto.
- **Contenedores (L2):** backend → puerto de almacenamiento → proveedor; PostgreSQL conserva metadatos. Disco local sigue disponible en desarrollo y transición.
- **Componentes (L3):** P2 conserva la autorización; ningún cliente recibe credenciales del proveedor.
- **Secuencia:** alta confirmada → foto 1 guardada → foto 2 falla o queda pendiente → ciudadano ve el resultado de cada archivo y puede reintentar solo la segunda.

### 7.2. Interfaces y contratos

Mantener alta y subida como operaciones separadas. En una evolución de la API cada subida lógica usa una clave de idempotencia estable ligada a usuario, reporte y contenido; devolver estado de operación y error estructurado. La misma clave con contenido distinto genera conflicto. La descarga pasa por backend, que comprueba acceso en cada petición. Acordar DTO, códigos, tiempo de retención de claves y actualización de [OpenAPI](../api/openapi.json) en la spec posterior.

### 7.3. Modelo y gestión de datos

La evidencia conserva su reporte de origen y autor. Como propone DD-004, unir problemas no permite que Ana vea la foto de Luis. Mantener referencia explícita a disco o proveedor por objeto. La huella y tamaño persistidos corresponden a los bytes finalmente almacenados. Antes de enviar imágenes externas se propone retirar EXIF/GPS; definir transformación reproducible o conservar temporalmente los bytes transformados de forma protegida. La huella del original y la del transformado no son intercambiables.

### 7.4. Fallos, concurrencia y resiliencia

El alta confirma su transacción antes de subir fotos: el fallo del proveedor no deshace una incidencia creada. Cada subida lógica reserva una operación persistente. Cada generación de envío recibe una clave física distinta e inmutable, registrada antes de enviar; al consultar o reintentar una generación incierta se conserva su clave. Solo se anuncia disponible al confirmar metadatos y objeto mediante una actualización condicional que comprueba que la generación sigue vigente.

| Situación | Resultado y recuperación propuestos |
|---|---|
| Objeto guardado, falla PostgreSQL | No anunciar éxito; conciliar la clave y huella o borrar después de un plazo de gracia y comprobar referencias. |
| Metadatos sin objeto | Descarga con error recuperable; registrar y alertar, restaurar copia o solicitar nueva subida. |
| Timeout tras recibir bytes | Estado desconocido: consultar la clave de esa generación y verificar huella antes de confirmar o reintentar. |
| Caída antes de enviar bytes | El archivo no se puede reconstruir; caducar la reserva y pedir reenvío del mismo fichero sin recrear incidencia. |
| Reintento | Misma clave lógica y contenido recuperan el estado anterior; si se inicia otra generación, usa otra clave física. Una escritura tardía no sobrescribe la nueva ni puede publicarse si ya no es vigente; su objeto se concilia como huérfano. |

La conciliación excluye cargas activas, objetos referenciados y copias protegidas para reversión. Define un plazo de actividad y vuelve a comprobar la generación bajo control transaccional antes de actuar. El proveedor no ofrece por sí solo bloqueo de escritores: las claves separadas y la publicación condicional impiden que una generación anterior sustituya a la actual. Las operaciones inciertas no se borran hasta verificar su estado. El puerto vigente no ofrece estas garantías: deberán definirse y probarse en el futuro contrato de adaptador.

### 7.5. Seguridad

Validar tamaño y cabecera real en servidor, además del MIME declarado. El backend limita hoy cada archivo a 20 MiB y la petición a 21 MiB ([configuración](../../src/main/resources/application.yml)); la validación por cabecera no analiza malware ni distingue todos los MP4 solo audio. Decidir cuotas por usuario y reporte, MOV y análisis o cuarentena antes de abrir el servicio. Secretos por entorno y privilegio mínimo. Cifrado en tránsito y depósito privado. La descarga mediada aplica permisos por reporte, incluidos alias y separaciones. No se emiten URL firmadas en esta propuesta; si se adoptaran, podrían reutilizarse hasta su vencimiento y una descarga ya iniciada puede continuar.

### 7.6. Operación y despliegue

Registrar fallos, operaciones pendientes antiguas y resultados de conciliación sin contenido, EXIF ni secretos. Definir alertas, retención y coste tras establecer línea base con DD-007; no hay umbrales aprobados. Proteger copias y fuentes de migración hasta verificar retorno. Se propone que el CI use disco y un proveedor simulado; una prueba en cloud real será necesaria para permisos, cuotas y comportamiento operativo del proveedor elegido.

## 8. Decisiones y trade-offs

| Decisión propuesta | Beneficio | Coste / consecuencia | ¿Requiere ADR? |
|---|---|---|---|
| Objetos privados compatibles con S3 | Acceso compartido y adaptación a AWS | Coste y operación externos | Sí, nuevo ADR que sustituya ADR-0010 |
| Subida y descarga por backend | Control uniforme de acceso y validación | Transferencia adicional en API | Evaluar en el mismo ADR |
| Conciliación y reintento por archivo | Recuperación de resultados inciertos | Estado persistente y limpieza | Sí, si cambia garantías y operación |

El [ADR-0010](../architecture/adrs/0010-almacenamiento-de-adjuntos-tras-un-puerto.md) sigue aceptado; su sustitución no está aprobada.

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
| F2, Q7 | Alta y dos fotos; segunda agota tiempo y una generación antigua termina tras el reintento | PostgreSQL Testcontainers y proveedor controlable, sin credenciales reales | Incidencia y primera visibles; solo la generación vigente se publica, sin sobrescritura; objeto antiguo conciliado | Test de fallo, concurrencia y reintento |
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
| Q-4 | Pregunta | ¿Plazos, claves de idempotencia y autorización del personal? | Recuperación y acceso | Nacho y Fernando coordinan DD-001 y #192 |

## 12. Revisión y resultado

- **Comentarios de revisión:** pendientes de Nacho y Juanjo.
- **Resolución:** pendiente; estado Borrador.
- **Decisiones registradas:** ninguna nueva; se propondrá ADR que sustituya ADR-0010 tras revisión.
- **Diferencias observadas tras implementar:** no aplica; implementación pendiente.

## Checklist de aprobación

- [ ] Problema y alcance delimitados.
- [ ] Drivers y restricciones documentados, sin atribuir al enunciado requisitos inexistentes.
- [ ] Al menos dos alternativas comparadas o justificación de por qué no hay alternativas viables.
- [ ] Diagramas, datos y contratos coherentes.
- [ ] Fallos, seguridad, operación y costes considerados en proporción al cambio.
- [ ] Criterios de aceptación verificables y plan de pruebas reproducible.
- [ ] Riesgos y cuestiones abiertas explícitos.
- [ ] Revisión técnica realizada; ADR enlazados cuando corresponde.
