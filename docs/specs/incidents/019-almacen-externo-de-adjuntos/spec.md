---
estado: implementada        # borrador | aprobada | implementada
modulo: incidents
rf: [RF05, RF02]
autor: Fernando Pinilla Molina
fecha: 2026-12-26
---

# 019 · Adjuntos en un almacén externo

[Issue #198](https://github.com/josejavigb/urbanpulse-/issues/198) · F2 · R3 · Q7. Decisión en el [ADR-0031](../../../architecture/adrs/0031-guardar-los-adjuntos-en-un-almacen-de-objetos-privado.md), que deriva del [DD-005](../../../design-docs/DD-005-imagenes-en-servicio-externo.md). Se apoya en [incidents/013](../013-almacenamiento-de-adjuntos/spec.md) e [incidents/016](../016-subida-fiable-de-adjuntos/spec.md).

## Objetivo

Que las fotos y los vídeos nuevos se guarden en un almacén privado compatible con S3, sin perder los que ya están en disco ni cambiar quién puede verlos. Si el almacén falla, el ciudadano da de alta su incidencia igualmente y recupera el adjunto después, sin duplicarlo.

## Alcance

- **Incluye:**
  - el adaptador real de `AttachmentStorage` para la ubicación `OBJECT`;
  - su configuración por variables de entorno;
  - un almacén S3 local en Docker Compose;
  - la lectura de los adjuntos anteriores, que siguen en disco;
  - `AttachmentStorageContractTest` contra un almacén real con Testcontainers;
  - las pruebas con el almacén caído y con el almacén que no responde;
  - soltar la conexión de la base de datos mientras se habla con el almacén (criterio 9);
  - el cierre de las deudas D-12 y D-24.
- **Fuera de alcance:**
  - copiar al almacén los ficheros que ya están en disco (deuda D-41);
  - que el frontend envíe `Idempotency-Key` y hacerla obligatoria (deuda D-31, sigue abierta);
  - crear el depósito y los permisos en AWS (#247);
  - *Circuit Breaker* y *Bulkhead* (ADR-0031), antivirus (D-29) y metadatos de los vídeos (D-28).

## Criterios de aceptación

**Adaptador**

1. Dado un SeaweedFS levantado con Testcontainers, cuando se ejecuta `AttachmentStorageContractTest`, entonces el adaptador real pasa los mismos casos que el disco y el doble, sin cambiar ni relajar ninguno. El fallo al borrar, que no está en la batería común, lo prueba su subclase.
2. Dadas varias escrituras simultáneas de la misma clave en el almacén real, entonces solo una crea el objeto, las demás reciben `AttachmentObjectAlreadyExistsException` y el contenido es el de la primera.
3. Dado un fallo del almacén al escribir, entonces el adaptador distingue si es definitivo o incierto, como pide el contrato del puerto (tabla de "Diseño"), y hace un único intento.
4. Dados más de 1.000 objetos, el máximo por página de la API S3, cuando se piden las claves anteriores a un instante, entonces `keysOlderThan` las devuelve todas.

**Adjuntos anteriores y nuevos**

5. Dado un adjunto `LOCAL` y el almacén activo `OBJECT`, cuando se sube otro a la misma incidencia, entonces el nuevo queda en el almacén externo, el listado devuelve los dos y cada descarga trae sus bytes y su SHA-256.
6. Dado un adjunto `OBJECT`, cuando se vuelve a `LOCAL` como almacén activo y se conserva la configuración del externo, entonces los nuevos van a disco y el anterior se sigue descargando.
7. Dado un adjunto en cada almacén, cuando los pide otro ciudadano, entonces recibe 404 `ATTACHMENT_NOT_FOUND` en los dos. Y si alguien pide el objeto directamente al almacén, sin credenciales, recibe 403.

**Almacén caído (Q7)**

8. Dado el almacén parado, entonces:
   - el backend arranca y el alta de una incidencia responde 201;
   - subir un adjunto responde 503 `ATTACHMENT_STORAGE_UNAVAILABLE`, y la incidencia y los adjuntos anteriores no cambian;
   - la pantalla de alta dice qué fichero ha fallado, como ya hace, y el ciudadano puede volver a subirlo desde el detalle;
   - cuando el almacén vuelve y se repite la subida con la misma `Idempotency-Key`, responde 201 y queda una sola fila y un solo objeto;
   - sin la cabecera, la repetición deja también un solo adjunto en la incidencia.
9. Dado un almacén que acepta la conexión y no responde, cuando hay en curso más subidas y descargas que conexiones tiene el pool de la base de datos (con y sin `Idempotency-Key`), entonces el alta de otra incidencia responde 201 sin esperar al almacén.
10. Dado un corte después de que el almacén guarde el objeto, entonces:
    - con `Idempotency-Key`, la respuesta es 202 y la conciliación publica el adjunto sin volver a escribirlo;
    - sin ella, la respuesta es 503, la repetición crea un único adjunto y la conciliación borra el objeto sobrante cuando pasa el plazo de gracia.

**Configuración y Compose**

11. Dado el almacén activo `OBJECT` sin depósito configurado, cuando arranca el backend, entonces falla con un mensaje que nombra la variable que falta. Con `LOCAL` y sin configurar el externo, arranca y se comporta como hoy.
12. Dado `docker compose --profile app up -d` sin más configuración, cuando un ciudadano sube una foto, entonces queda en el almacén de Compose y se conserva al recrear los contenedores. `docker compose up -d` sigue levantando solo PostgreSQL y Mailpit.
13. Dado el backend de las mediciones, que apunta a otra base de datos (`BACKEND_DB_NAME`), entonces usa un volumen y un depósito de adjuntos propios. Con la conciliación activa, como en la línea base, no borra los adjuntos de la base de datos de siempre, ni del disco ni del almacén.
14. Ni la clave secreta ni la clave física de un objeto aparecen en los logs, en las respuestas ni en las métricas.
15. Siguen en verde, sin relajar ninguna aserción, los tests de las specs 005, 008, 011, 013 y 016, `ModularityTests` y `OpenApiContractTest` sin cambios en `docs/api/openapi.json`.

## Contrato (ADR-0008)

No cambia ninguna ruta, parámetro, respuesta ni código de error. El 503 `ATTACHMENT_STORAGE_UNAVAILABLE` y el 202 ya están en el contrato (specs 013 y 016).

## Configuración

| Variable | Por defecto | Uso |
|---|---|---|
| `URBANPULSE_STORAGE_ACTIVE_LOCATION` | `LOCAL` (en el Compose del perfil `app`, `OBJECT`) | Dónde se escriben los adjuntos nuevos |
| `URBANPULSE_STORAGE_S3_BUCKET` | vacía | Depósito privado, uno por base de datos. Si está vacía, no hay almacén externo |
| `URBANPULSE_STORAGE_S3_ENDPOINT` | vacía | Dirección del almacén. Vacía en AWS: la da la región |
| `URBANPULSE_STORAGE_S3_REGION` | `us-east-1` | Región con la que se firman las peticiones |
| `URBANPULSE_STORAGE_S3_ACCESS_KEY` y `URBANPULSE_STORAGE_S3_SECRET_KEY` | vacías | Credenciales. **La segunda es un secreto.** Vacías en AWS: se usan las del rol de la instancia. Con solo una de las dos, el backend no arranca |

Se documentan en `.env.example` y en `docs/deployment.md`, con los permisos mínimos en AWS: crear, leer y borrar objetos del depósito, y listarlo. `URBANPULSE_STORAGE_PATH` se mantiene para los adjuntos en disco.

## Diseño (pautas; el detalle lo fija el plan)

- **Adaptador.** Una clase interna de `incidents.storage`, con el SDK de AWS para Java v2. Solo se registra si hay depósito configurado. `AttachmentStorageSelector`, `AttachmentStorage` y la tabla `attachments` no cambian.
- **Arranque.** El adaptador no llama al almacén al arrancar, así que el backend arranca aunque esté caído.
- **Escritura.** Un `PUT` con `If-None-Match: *`, de un solo intento. Cada resultado se traduce así:

  | Qué pasa | Excepción del puerto | Resultado |
  |---|---|---|
  | No se puede conectar (rechazo, DNS o 2 s sin conexión) | `AttachmentStorageUnavailableException` | Definitivo: no hay nada guardado |
  | 412: la clave ya existe | `AttachmentObjectAlreadyExistsException` | Definitivo: no se ha tocado el objeto |
  | Cualquier otro 4xx salvo el 409 (credenciales, depósito inexistente, 429) | `AttachmentStorageUnavailableException`, con un error en el log | Definitivo |
  | 409 (otra operación simultánea sobre la clave), 5xx, tiempo agotado o conexión cortada tras empezar a enviar | `AttachmentStorageOutcomeUnknownException` | Incierto: lo resuelven el reintento o la conciliación |

- **Comprobación.** `inspect` lee el objeto y calcula el tamaño y el SHA-256 sobre lo leído, como el disco. No usa el ETag ni las sumas de comprobación del proveedor.
- **Descarga.** `load` lee el objeto entero en memoria, como mucho 20 MiB, y devuelve un `Resource` que se puede releer. Así un fallo da 503 antes de enviar la cabecera, y `Range` sigue funcionando (deuda D-42).
- **Conexiones de la base de datos.** Hoy las tres operaciones retienen una conexión mientras hablan con el almacén (medido el 2026-12-26). Con el disco no se notaba; con un almacén que no responde, unas pocas peticiones dejarían sin conexiones al resto de la aplicación. Hay dos causas:
  - la subida sin clave y la descarga hablan con el almacén dentro de su transacción. Pasan a hacerlo fuera, con el mismo resultado visible: si la fila no se guarda, el objeto se borra;
  - `spring.jpa.open-in-view` está activo por defecto y guarda la conexión hasta el final de la petición. Por eso la retiene también la subida con clave, aunque el ADR-0028 y su Javadoc digan lo contrario. Al desactivarlo, deja de retenerla. Es un ajuste de toda la aplicación, así que lo revisa el equipo y lo cubre la suite completa.
- **Compose.** Un servicio con `chrislusf/seaweedfs` a versión fija, solo en el perfil `app`, con su volumen y sin puertos abiertos fuera de la máquina. El backend no espera a que esté sano para arrancar. Crea los depósitos al arrancar: hasta que existe el depósito, SeaweedFS responde `NoSuchBucket` a las lecturas y a los listados, y fallarían la conciliación y los reintentos.
- **Mediciones.** Hoy `scripts/performance/run.sh` arranca el backend contra `urbanpulse_bench` con el mismo volumen de adjuntos, y la conciliación borra los ficheros de más de 24 h sin fila en esa base de datos. El riesgo ya existe con el disco. La conciliación **no se desactiva**: la línea base de la `v0.2.0` se mide con ella activa, cada 10 minutos, y la versión final tiene que medirse igual (#389). En su lugar, `run.sh` pasa a arrancar el backend con un volumen y un depósito propios de las mediciones, así que solo puede borrar lo suyo.
- **Tests.** El almacén real se levanta con el `GenericContainer` de Testcontainers, sin módulo nuevo. Los casos con el almacén caído usan fallos de red de verdad (contenedor parado o un puerto que acepta y no responde), no el doble.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Ninguna migración: `storage_location` ya admite `OBJECT` (spec 013).

## Impacto en otros módulos

- **P1 (Nacho):** servicio, volumen y variables nuevas en `docker-compose.yml`, y el volumen y el depósito propios de las mediciones en `scripts/performance/run.sh`, sin cambiar la conciliación. La `v0.2.0` y la `v0.2.1`, que son las que se miden, no cambian.
- **Todos los módulos:** `spring.jpa.open-in-view: false`. Si algún módulo lee datos diferidos fuera de su transacción, fallará en la suite y se corrige con su dueño.
- **P5 (Juanjo):** la ficha técnica sube y descarga por las mismas rutas, sin cambios.
- **Despliegue (#247):** crea el depósito privado y los permisos, y pone las variables.
- **Arquitectura:** al implementarla, el "Almacén de objetos" pierde el tag `Futuro` en `workspace.dsl`.

## Deuda técnica

La tabla de [deuda](../deuda-tecnica.md) se actualiza en la PR de la implementación:

| ID | Cambio |
|---|---|
| D-12 y D-24 | Se cierran con el adaptador y su contrato contra SeaweedFS |
| D-31 | Sigue abierta. Sin la cabecera, perder la respuesta de una subida que sí terminó todavía puede duplicar el adjunto si el ciudadano la repite |
| D-41 (nueva) | Los adjuntos anteriores siguen en disco y no se copian. Hay que conservar el volumen, y dos instancias no los comparten. Se revisa si hay que desplegar con datos anteriores |
| D-42 (nueva) | La descarga lee el fichero entero en memoria. Se revisa si la medición muestra problemas de memoria o un vídeo se descarga muchas veces por partes |
| D-43 (nueva) | La conciliación y el borrado tras deshacer una subida sin clave todavía esperan al almacén con una conexión. Se revisa al cerrar D-31 |

## Supuestos

- `[CONFIRMADO]` El almacén compatible con S3 y la subida por el backend: DD-005, validado el 2026-12-01. José está de acuerdo con el adaptador (#198, 2026-12-26).
- `[CONFIRMADO]` SeaweedFS 4.59 admite la creación condicional, también con 20 escrituras simultáneas; acepta las credenciales por variables de entorno, rechaza las peticiones sin firmar y crea el depósito en la primera escritura (probado el 2026-12-26, ADR-0031).
- `[CONFIRMADO]` La pantalla de alta muestra qué ficheros han fallado y enlaza al detalle, desde donde se pueden volver a subir (`NewIncidentPage.tsx`).
- `[CONFIRMADO]` Con `open-in-view` desactivado, la subida con clave no retiene ninguna conexión durante la escritura; la subida sin clave y la descarga la siguen reteniendo por su transacción (medido el 2026-12-26).
- `[CONFIRMADO]` `OBJECT` es el almacén por defecto en el perfil `app` de Compose: es la arquitectura final, y las operaciones del experimento 1 no suben adjuntos (Nacho, #393, 2026-12-27).
- `[CONFIRMADO]` La conciliación sigue activa en las mediciones (Nacho, #393, 2026-12-27).
- `[CONFIRMADO]` La descarga lee el fichero entero en memoria: son 20 MiB como máximo, y un 503 es mejor que una descarga cortada (José, #393, 2026-12-26).
- `[CONFIRMADO]` `open-in-view: false` en toda la aplicación, de acuerdo José (2026-12-26), Nacho (2026-12-27) y Juanjo (2026-12-26) en #393. Nacho y Juanjo piden pasar la suite completa, y Juanjo, comprobar además `Range`, los permisos y la descarga de los adjuntos anteriores (criterios 5 y 7).
- `[INFERIDO]` Amazon S3 responde igual que SeaweedFS en los casos de la tabla. Su documentación describe el 412 y el 409; se comprueba en el despliegue (#247).
- `[INFERIDO]` La entrega final se despliega con datos nuevos, así que no hace falta copiar los adjuntos del disco.

## Preguntas abiertas

Ninguna. Las tres que había se cerraron en #393 (ver Supuestos).
