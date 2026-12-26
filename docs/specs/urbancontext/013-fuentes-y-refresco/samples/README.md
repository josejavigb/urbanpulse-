# Muestras oficiales AEMET · 26/12/2026

Autoría de los datos: **AEMET**. Los metadatos autorizan su uso y reproducción
citando a AEMET; [nota legal](https://www.aemet.es/es/nota_legal). Juanjo confirma
descarga el **26/12/2026 a las 18:08 CET (UTC+1), equivalente a 17:08 UTC**,
con precisión de minutos. Operación pública utilizada, sin clave ni query:

`https://opendata.aemet.es/opendata/api/observacion/convencional/datos/estacion/6175X`

Esta es la operación autenticada que devuelve el sobre, no la URL temporal del
archivo. La confirmación del responsable completa la procedencia; no es una
nueva consulta ejecutada por CI. No se conserva la respuesta de autorización
ni las URLs temporales. Los bytes adjuntos se conservan intactos.

| Archivo | Bytes | SHA-256 |
|---|---:|---|
| aemet-datos.json | 2502 | 6c63ac6a415b0921811a9e5a285527c4fb37dae4421a7f17e885f4e2c28edd24 |
| aemet-metadatos.json | 9592 | 52680e8cd3b076119e08c9d76bf294934bbf450d825422096d625518f6805874 |

Validación local: JSON válido, 10 filas, estación 6175X, instantes únicos
05:00–14:00 UTC, campos numéricos presentes y sin patrones de credenciales/URLs
privadas. Se conserva la atribución oficial. No es una prueba de descarga en CI.

Según Juanjo: consulta autenticada a Málaga 6172X con estado 404 y sin datos;
a Rincón de la Victoria 6175X con estado 200. No se han adjuntado cabeceras ni
sobres de esas respuestas: no afirmar que `estado=404` sea necesariamente el
estado HTTP, ni fabricar una fixture de error supuestamente recibida.

## Contrato verificado del contenido

| Campo | Semántica/unidad oficial | Regla de normalización propuesta |
|---|---|---|
| idema, ubi | Identificador y nombre de estación | Conservar 6175X y su nombre; no renombrarla Málaga |
| lat, lon, alt | Grados; altitud en metros | Punto de la estación, no el de la incidencia |
| fint | Fin del periodo, UTC; muestra con offset +0000 | Parsear offset; si falta/no es válido, no hay observación temporal elegible |
| ta | Temperatura instantánea en fint, °C | Opcional, numérica finita; no confundir con mínima/máxima |
| hr | Humedad relativa instantánea en fint, % | Opcional, numérica 0–100 |
| prec | Acumulación de pluviómetro de los 60 min anteriores a fint, mm = l/m² | Opcional, no negativa; guardar intervalo, no lluvia instantánea |
| tamin, tamax | Mínima/máxima de la hora anterior, °C | Presentes en muestra; conservar semántica distinta de ta si se usan |

Los metadatos marcan como opcionales fint y las variables meteorológicas.
Un campo ausente/null no se convierte en cero, ni en una variable de otro
sensor como pacutp. Viento/presión figuran en metadatos pero no en estas diez
filas: no afirmar que se hayan validado valores reales de esas variables.
No rechazar un lote entero por una variable opcional ausente; contabilizar
registros inválidos y no usarlos para resolver contexto.

## Tiempo, calidad y elegibilidad

La observación más reciente termina a las **14:00 UTC**. A la descarga confirmada
de las **17:08 UTC** tenía **3 h 08 min de antigüedad**, con precisión de minutos.
La muestra no prueba frescura en tiempo real ni un retraso fijo del proveedor. Para lluvia,
la fila de las 14:00 describe la hora 13:00–14:00 UTC; ta/hr son de las 14:00.

Conservar por separado observedAt/intervalo, ingestedAt y última comprobación.
El contexto de un reporte nunca usa una observación cuyo instante/fin sea
posterior a reportedAt. Elegir estación elegible por distancia y edad configuradas,
no rellenar Málaga con Rincón sin medir distancia y declarar estación/procedencia.
Los límites concretos de edad/distancia y retención siguen sujetos a revisión:
no se eligen para hacer que esta muestra pase un umbral de frescura.

## Contrato de descarga y errores por aprobar en 013

- Dos pasos: petición autenticada a operación oficial y descarga inmediata de
  datos/metadatos devueltos. Comprobar tanto estado HTTP como estado del sobre.
- Las URLs devueltas son temporales; no son identidad de fuente ni endpoint
  permanente y no se versionan/loguean con tokens. Una URL caducada obliga a
  obtener otra desde la operación oficial dentro del presupuesto de reintentos.
- Clave solo en entorno/cabecera autorizada del proveedor; no reenviarla a la
  segunda URL. TLS válido, destinos permitidos explícitos y límites de cuerpo,
  tiempo y redirección; nunca seguir un destino arbitrario del sobre.
- 404/sin datos de una estación no significa estación inexistente ni caída
  global; ausencia registrada sin borrar la última observación todavía elegible.
- 401/403 de autenticación son error de configuración; 429 respeta Retry-After
  y presupuesto; timeout/5xx son transitorios. Un 403/404 de URL temporal debe
  distinguirse del de la operación autenticada. No provocar 429 para probarlo.
- No se ha recibido evidencia de cuota, cadencia garantizada, histórico completo
  o plazo de validez de las URLs. Quedan pendientes; CI usará errores sintéticos
  claramente identificados como tales, junto a estas muestras reales saneadas.
