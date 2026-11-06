# Fuentes municipales de P5

Ayuntamiento de Málaga. Catálogos consultados el 2026-10-27:

- [Barrios](https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-barrio),
  GeoJSON EPSG:4326 `da_cartografiaBarrio-4326.geojson`.
- [Distritos municipales](https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-distrito-municipal),
  GeoJSON EPSG:4326 `da_cartografiaDistritoMunicipal-4326.geojson`.
- [Paradas EMT](https://datosabiertos.malaga.eu/dataset/lineas-y-paradas-autobuses-emt),
  recurso `lineasyparadas.geojson`: pese a la extensión y Content-Type, su cuerpo es JSON de líneas con paradas anidadas.

Los recursos están fijados en `UrbanSource`. Las fichas actuales del portal
indican CC BY 4.0; conservar atribución al Ayuntamiento. Antes de redistribuir
una copia de un fichero hay que comprobar también su licencia concreta.

## Activación

La descarga programada está desactivada por defecto y no se ejecuta desde una
petición de alta. Activar `urbanpulse.context.import-enabled=true` únicamente
cuando se haya comprobado acceso y mapeo de los recursos.

Parámetros territoriales:

- `urbanpulse.context.sources.neighborhoods.id-property` (predeterminado `ID_BARRIO`).
- `urbanpulse.context.sources.neighborhoods.name-property` (predeterminado `NOMBARRIO`).
- `urbanpulse.context.sources.districts.id-property` (predeterminado `ID_DISMUNI`).
- `urbanpulse.context.sources.districts.name-property` (predeterminado `NOMBRE`).

Estos valores sustituyen las suposiciones FID/NOMBRE: el equipo los ha confirmado descargando los recursos y lo comunica el usuario el 2026-11-06 (#169). El equipo informa 419 barrios (Polygon y un MultiPolygon), 11 distritos y CRS `urn:ogc:def:crs:EPSG::4326`. Esos recuentos describen la descarga revisada, no se codifican como constantes ni se usan para inventar registros. Se mantienen los overrides de propiedades si cambia la fuente.

EMT permite configurar los mismos sufijos bajo `urbanpulse.context.sources.bus_stops`, con `codParada` y `nombreParada` por defecto. La lista contiene líneas (48 en la revisión del equipo), cada una con `paradas: [{ parada: { codParada, nombreParada, latitud, longitud } }]`. Se recorren todas las líneas y se conserva la primera aparición de cada código, normalizado a texto. Las coordenadas admiten números o texto decimal y se validan como WGS84. Se genera Point con orden longitud/latitud para la persistencia propia; no se trata el JSON de líneas como GeoJSON ni se afirma que hay 48 paradas. Un registro inválido rechaza la actualización completa y conserva la copia anterior.

También se conserva la entrada GeoJSON Point para fixtures y formatos compatibles: en ese formato, un identificador repetido con datos diferentes se rechaza, como en la spec 007.

## Confianza TLS del importador

`spring.ssl.bundle.pem.municipal` carga `classpath:certificates/municipal-fnmt.pem`, con las raíces públicas FNMT-RCM. MunicipalSourceClient aplica su SSLSocketFactory únicamente a cada conexión HTTPS del importador. Se conservan la verificación de nombre de servidor, fechas y cadena, los tiempos de espera, el límite de 16 MiB y la prohibición de redirecciones. No se cambia el truststore global de la JVM ni se acepta cualquier certificado.

Los certificados viajan en el JAR; el Dockerfile y .dockerignore de #155 permiten empaquetarlos sin importar manualmente certificados en el JDK ni modificar esa rama. Se ha verificado su presencia en el JAR, no una descarga municipal real desde Docker. Las raíces, procedencia y huellas se documentan en `src/main/resources/certificates/README.md`; deben revisarse al rotarlas. No son certificados de servidor ni contienen claves privadas.

Las URLs territoriales usan `recursos/urbanismoEInfraestructura/planimetria/callejero/`;
la de EMT usa `recursos/transporte/EMT/EMTLineasYParadas/`.

## Estado de verificación

**Importación real verificada por el equipo el 2026-11-06.** IgnacioUMA confirma en la [revisión aprobatoria de #170](https://github.com/josejavigb/urbanpulse-/pull/170#pullrequestreview-5794345702) que ha probado los ficheros reales del Ayuntamiento sin el ajuste manual del certificado ni overrides de campos: se importan las tres fuentes, con **430 áreas (419 barrios y 11 distritos)** y las paradas de la EMT. La revisión no publica un recuento de paradas; no se deduce de las 48 líneas. #170 está integrada y su CI general está en verde ([ejecución 42138395234](https://github.com/josejavigb/urbanpulse-/actions/runs/42138395234)). Esta evidencia permite cerrar D-UC3.

La prueba real corresponde a IgnacioUMA. Las pruebas del asistente son las regresiones locales documentadas en #170; su entorno continúa restringido para el dominio municipal. No se atribuye al asistente una descarga no realizada, ni se incorporan fixtures sintéticas como datos de producción. En una instalación sin primera importación válida, las fuentes siguen mostrándose como no disponibles.

Esta confirmación acredita la importación real; no equivale a certificar cada límite cartográfico, una ejecución de Docker ni las teselas OpenStreetMap. La verificación de teselas continúa separada.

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
comportamiento local. Las regresiones de #169 usan los campos y formato comunicados por el equipo; sus datos siguen siendo sintéticos y no certifican los recuentos ni la exactitud cartográfica de una descarga nueva.

## Repetir la comprobación real en otro entorno

La importación ya está confirmada por el equipo. Estos pasos permiten repetirla y ampliar el contraste; no son una deuda de importación pendiente.

1. Descargar los recursos fijados en UrbanSource desde el dominio municipal,
   conservando URL y fecha local. Comprobar respuesta 200 y formato real, no una
   página HTML de error. No usar una copia de terceros como si fuera el original.
2. Contrastar de nuevo CRS WGS84, orden longitud/latitud y propiedades con los valores por defecto confirmados. Para EMT, comprobar el cuerpo JSON de líneas/paradas, no solo extensión o cabecera HTTP.
3. Usar una base de desarrollo desechable, activar la importación programada y
   comprobar urban_source_states: imported_at y expires_at informadas, error_code
   vacío. Verificar que hay áreas y activos y que una segunda importación no duplica.
   Después crear una incidencia nueva para comprobar su distrito/barrio y paradas próximas. Los contextos anteriores conservan su snapshot; no hay backfill automático (D-UC5).
4. Comparar algunos puntos y límites contra el catálogo/visor oficial. Comprobar
   al menos un MultiPolygon y un hueco si el recurso los contiene; no afirmar su
   existencia en el fichero real basándose en fixtures sintéticas.
5. Registrar fecha, versión, resultados y cualquier variación observada. D-UC3 está cerrada por la evidencia anterior; la importación automática sigue desactivada por defecto y debe activarse expresamente en cada instalación.

En un entorno con proxy gestionado, Java no toma necesariamente HTTP_PROXY como
lo hace curl: configurar el proxy y el almacén de CA mediante las opciones de la
JVM siguiendo la guía del entorno. Conservar TLS y no intentar eludir su política.
Esta comprobación no requiere modificar módulos de otros integrantes.
