---
status: superseded by 0031
date: 2026-10-03
---

# Guardar los adjuntos en el sistema de ficheros detrás de un puerto de almacenamiento

## Contexto

- RF05: las incidencias llevan evidencias (fotos y vídeos), y el enunciado exige guardarlas fuera de la base de datos relacional.
- Más adelante desplegaremos en AWS, donde lo natural es S3 y donde varias instancias de la API no comparten disco.
- La entidad `Attachment` es de P2 (`incidents`).

## Opciones consideradas

1. Guardar el binario en PostgreSQL (`bytea`).
2. Sistema de ficheros local (volumen Docker) detrás de una interfaz propia.
3. S3 desde ya (o MinIO en local).

## Decisión

Opción 2.

- En `incidents` se define la interfaz `AttachmentStorage` (`store`, `load`, `delete`). La v1 la implementa `LocalFileSystemAttachmentStorage`, con la ruta configurable en `urbanpulse.storage.path`, montada como volumen en docker-compose.
- En la base de datos solo se guardan metadatos: `id`, `incidentId`, `storageKey`, `contentType`, `sizeBytes`, `sha256`, `createdAt`.
- Validación al subir:
  - Tipos permitidos (`image/jpeg`, `image/png`, `video/mp4`).
  - Tamaño máximo configurable (`spring.servlet.multipart.max-file-size`).
  - El nombre en disco se genera (UUID). **Nunca se usa el nombre que envía el usuario**, para evitar path traversal.
- La descarga pasa por un endpoint que comprueba los permisos. No se exponen URLs directas al disco.

## Consecuencias

- (+) Pasar a S3 es escribir otra implementación de la interfaz y cambiar la configuración, sin tocar el dominio.
- (+) La base de datos se mantiene ligera.
- (−) El volumen de ficheros se respalda aparte de la base de datos.
- (−) Con varias instancias, el disco local no sirve. Por eso existe el puerto.

## Verificación

Tests de `incidents`:

- Subida válida.
- Tipo no permitido (422).
- Tamaño excedido.
- Un nombre de fichero malicioso (`../../etc/passwd`) no sale del directorio de almacenamiento.

## Aceptación

Aceptado el 2026-10-30 (issue #12): está implantado en `incidents` con el puerto `AttachmentStorage` y su implementación `LocalFileSystemAttachmentStorage` (PR #53).
