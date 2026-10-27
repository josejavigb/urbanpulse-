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

## Validación local del contrato (spec 007)

El parser comprueba FeatureCollection/Feature, coordenadas WGS84, Polygon y
MultiPolygon con huecos, y tipos de propiedades. Un identificador es texto o
entero; un nombre es texto. No convierte booleanos en etiquetas municipales.

Pruebas cubren paradas repetidas idénticas, conflictos de identificador y rollback
real de la transacción de sustitución ante error de persistencia. Esto verifica
comportamiento local, no los nombres de campos del recurso municipal actual.

## Comprobación real pendiente, cuando haya acceso autorizado

1. Descargar los recursos fijados en UrbanSource desde el dominio municipal,
   conservando URL y fecha local. Comprobar respuesta 200 y formato real, no una
   página HTML de error. No usar una copia de terceros como si fuera el original.
2. Confirmar CRS WGS84 y orden longitud/latitud; inspeccionar las propiedades
   reales de barrios/distritos y configurar id-property/name-property. Los valores
   FID/NOMBRE siguen siendo propuestas hasta efectuar esta comprobación.
3. Usar una base de desarrollo desechable, activar la importación programada y
   comprobar urban_source_states: imported_at y expires_at informadas, error_code
   vacío. Verificar que hay áreas y activos y que una segunda importación no duplica.
4. Comparar algunos puntos y límites contra el catálogo/visor oficial. Comprobar
   al menos un MultiPolygon y un hueco si el recurso los contiene; no afirmar su
   existencia en el fichero real basándose en fixtures sintéticas.
5. Registrar resultado y campos confirmados en esta documentación. Hasta entonces
   D-UC3 permanece abierta y la importación automática sigue desactivada por defecto.

En un entorno con proxy gestionado, Java no toma necesariamente HTTP_PROXY como
lo hace curl: configurar el proxy y el almacén de CA mediante las opciones de la
JVM siguiendo la guía del entorno. Conservar TLS y no intentar eludir su política.
Esta comprobación no requiere modificar módulos de otros integrantes.
