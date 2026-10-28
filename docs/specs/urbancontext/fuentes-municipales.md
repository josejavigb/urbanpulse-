# Fuentes municipales de P5

Ayuntamiento de Málaga. Catálogos consultados el 2026-10-27:

- [Barrios](https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-barrio),
  GeoJSON EPSG:4326 `da_cartografiaBarrio-4326.geojson`.
- [Distritos municipales](https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-distrito-municipal),
  GeoJSON EPSG:4326 `da_cartografiaDistritoMunicipal-4326.geojson`.
- [Paradas EMT](https://datosabiertos.malaga.eu/dataset/lineas-y-paradas-autobuses-emt),
  GeoJSON `lineasyparadas.geojson`, propiedades publicadas `codParada` y `nombreParada`.

Los recursos están fijados en `UrbanSource`. Las fichas actuales del portal
indican CC BY 4.0; conservar atribución al Ayuntamiento. Antes de redistribuir
una copia de un fichero hay que comprobar también su licencia concreta.

## Activación

La descarga programada está desactivada por defecto y no se ejecuta desde una
petición de alta. Activar `urbanpulse.context.import-enabled=true` únicamente
cuando se haya comprobado acceso y mapeo de los recursos.

Parámetros territoriales:

- `urbanpulse.context.sources.neighborhoods.id-property` (predeterminado `FID`).
- `urbanpulse.context.sources.neighborhoods.name-property` (predeterminado `NOMBRE`).
- `urbanpulse.context.sources.districts.id-property` (predeterminado `FID`).
- `urbanpulse.context.sources.districts.name-property` (predeterminado `NOMBRE`).

Los valores territoriales son propuestas configurables, **no campos verificados
sobre un fichero descargado**. El catálogo web identifica FID como clave; el
campo de nombre debe confirmarse antes de activarlo. Si no coincide, falla sin
borrar el catálogo anterior. EMT permite configurar los mismos sufijos bajo
`urbanpulse.context.sources.bus_stops`.

Las URLs territoriales usan `recursos/urbanismoEInfraestructura/planimetria/callejero/`;
la de EMT usa `recursos/transporte/EMT/EMTLineasYParadas/`.

## Estado de verificación

El entorno devuelve HTTP 403 al dominio municipal. El usuario autorizó dejar la
verificación real pendiente y avanzar con pruebas locales. No se han incluido
polígonos o activos sintéticos como datos de producción; solo existen en tests.
Sin primera importación válida, las fuentes se muestran como no disponibles.

`importedAt` es la fecha local de ingesta; no representa cuándo midió o modificó
el Ayuntamiento el dato. La vigencia local es 48 h. Tras un fallo se conserva la
última copia como degradada; no se presenta como actual. No hay borrado parcial
si el fichero es inválido.
