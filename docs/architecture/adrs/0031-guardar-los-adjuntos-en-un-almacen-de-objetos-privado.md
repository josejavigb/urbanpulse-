---
status: accepted
date: 2026-12-28
---

# Guardar los adjuntos en un almacén de objetos privado compatible con S3

Derivado del [DD-005](../../design-docs/DD-005-imagenes-en-servicio-externo.md). Issue #198, spec [incidents/019](../../specs/incidents/019-almacen-externo-de-adjuntos/spec.md). Sustituye al [0010](0010-almacenamiento-de-adjuntos-tras-un-puerto.md).

## Contexto

- RF05 y F2: la entrega final pide las imágenes de las incidencias en un servicio externo.
- Hoy las fotos y los vídeos están en el disco del backend (0010). Con dos instancias, o en AWS, una no puede leer lo que guardó la otra (deuda D-12).
- El código ya está preparado: el puerto `AttachmentStorage`, la columna `storage_location` por adjunto (`LOCAL` u `OBJECT`, spec `incidents/013`) y la subida con reserva, creación condicional y conciliación ([0028](0028-subir-adjuntos-con-reserva-idempotencia-y-conciliacion.md)). Falta el adaptador real (deuda D-24).
- Atributos de calidad medibles:
  - **Acceso (RF02):** un ciudadano ajeno recibe 404, y el almacén rechaza cualquier petición sin credenciales.
  - **Resiliencia (Q7):** con el almacén caído o sin responder, el alta de incidencias sigue dando 201, y repetir el adjunto con su clave deja una sola fila y un solo objeto.
  - **Varias instancias (DD-005, O1):** lo que sube una lo descarga otra, con el mismo SHA-256.

## Opciones consideradas

| | 1. Objetos compatibles con S3 | 2. Cloudinary | 3. Disco (hoy) |
|---|---|---|---|
| Varias instancias | Sí | Sí | No, salvo con un disco en red |
| Privacidad | Depósito privado: sin credenciales no se lee nada | Hay que elegir bien el tipo de entrega: con `private`, los derivados pueden quedar públicos; `authenticated` protege los dos | La del servidor |
| Encaje con el 0028 | Creación condicional (`If-None-Match: *`), lectura de los bytes para comprobar la huella y listado por fecha | API propia: habría que traducir y volver a probar cada garantía | Ya lo cumple |
| Pruebas en local y en el CI | Un contenedor, sin cuenta ni red | Es un servicio alojado: cada prueba necesita cuenta, claves y conexión | Directas |
| Coste del ejemplo del DD-005 (1.000 fotos al mes) | Unos 0,05 USD en S3; nada en local | Dentro del plan gratuito (unos 10 de 25 créditos) | El del disco |
| Lo que aporta de más | Es lo natural en AWS | Miniaturas y transformaciones, que hoy no pide nadie | Nada que operar |

Para la subida se comparan dos caminos:

- **Por el backend.** Autoriza, valida el tipo y quita el EXIF antes de guardar, a cambio de que los bytes pasen por él.
- **Directa con URL prefirmada.** Ahorra ese tráfico, pero el servidor no puede quitar el GPS de una foto que no recibe, y la URL vale para quien la tenga hasta que caduca. Ya se descartó en el 0028.

## Decisión

**Opción 1, con subida y descarga por el backend.**

- **Almacén.** Un depósito privado con API S3: SeaweedFS en Docker Compose y en los tests, y Amazon S3 en el despliegue. El mismo adaptador sirve para los dos; solo cambia la configuración.
- **Por qué SeaweedFS.** Es el que propone el DD-005, tiene licencia Apache 2.0 y sigue publicando versiones. MinIO se descarta: su edición comunitaria ya no se mantiene ni publica imágenes. La versión va fijada, nunca `latest`. En la 4.59 se ha comprobado lo que exige el 0028 (ver Verificación).
- **Cliente.** El SDK de AWS para Java v2, solo el módulo `s3`. Es la única dependencia nueva. Firmar las peticiones a mano ahorraría la dependencia, pero sería código de seguridad propio.
- **Dónde vive.** El adaptador es interno de `incidents.storage` y sirve la ubicación `OBJECT`. Ningún otro módulo ni el frontend conocen el almacén, y nadie recibe credenciales ni URL del proveedor.
- **Escritura.** Crea el objeto solo si no existe y con un único intento, de 2 s para conectar y 60 s en total (0028 y excepción del [0025](0025-resiliencia-comun-con-resilience4j.md)). Los reintentos automáticos del SDK quedan desactivados.
- **Lecturas, comprobaciones y borrados.** Siguen la política común del 0025: 2 s para conectar, 5 s para leer, 3 intentos y 15 s en total.
- **Sin *Circuit Breaker* ni *Bulkhead* por ahora,** como propone el DD-005 (7.4). A cambio, ninguna petición retiene una conexión de la base de datos mientras habla con el almacén. Hoy sí la retienen, y la spec 019 lo corrige.
- **Configuración.** Dirección, región, depósito y credenciales van en variables de entorno. En AWS las credenciales pueden venir del rol de la instancia.
- **Un depósito por base de datos.** La conciliación borra los objetos sin fila en su base de datos: dos entornos con el mismo depósito se borrarían las fotos. Por eso las mediciones usan un volumen y un depósito propios, con la conciliación activa.
- **Adjuntos anteriores.** Se quedan en disco y se siguen leyendo de ahí por su `storage_location`. Los nuevos van al almacén activo. Volver a `LOCAL` es cambiar una variable, sin perder la lectura de los que ya están en `OBJECT`.

Del 0010 se mantienen, y pasan a esta decisión:

- el binario fuera de PostgreSQL, que solo guarda metadatos;
- el puerto `AttachmentStorage`;
- la clave generada con un UUID, nunca el nombre que envía el usuario;
- la descarga por un endpoint que comprueba los permisos;
- el límite de tamaño configurable y los tipos JPEG, PNG y MP4, más el MOV que añadió el 0028.

## Consecuencias

- (+) Varias instancias comparten los adjuntos, y el despliegue en AWS solo cambia la configuración.
- (+) El contrato del puerto se prueba contra un almacén de verdad, no solo contra un doble.
- (+) Sin cambios en el modelo de datos, en el contrato de la API ni en el frontend.
- (−) Otro contenedor en el perfil `app` (unos 80 MiB de memoria en reposo) y en los tests.
- (−) Los bytes pasan por el backend en los dos sentidos. Cada descarga de hasta 20 MiB se lee entera en memoria antes de responder, para que un fallo del almacén sea un 503 y no una respuesta cortada.
- (−) Mientras queden adjuntos `LOCAL`, el volumen del disco se conserva, y esos adjuntos no se comparten entre instancias.
- (−) SeaweedFS no es Amazon S3: los permisos y las cuotas de AWS solo se comprueban en el despliegue (#247).
- Criterio para revisar la decisión:
  - si las subidas o descargas simultáneas agotan la memoria o los hilos del backend en la medición, se añade un *Bulkhead* o se pasa a URL prefirmadas de descarga;
  - si se piden miniaturas o transformaciones, se vuelve a comparar con Cloudinary.

## Verificación

- `AttachmentStorageContractTest` contra SeaweedFS en Testcontainers, con los mismos casos que el disco y el doble.
- Prueba con el almacén parado y con el almacén que acepta la conexión y no responde: el alta da 201 y el adjunto se recupera sin duplicarse (spec `incidents/019`).
- Prueba previa a la decisión, el 2026-12-26, con `chrislusf/seaweedfs:4.59` y peticiones firmadas: la segunda escritura de una clave da 412 y no cambia el objeto; de 20 escrituras simultáneas de la misma clave, una da 200 y 19 dan 412; borrar dos veces da 204; y sin credenciales, o con una clave incorrecta, 403.
- En el C4, el contenedor "Almacén de objetos", con el tag `Futuro` hasta que exista.
