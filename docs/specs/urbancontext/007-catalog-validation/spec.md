---
estado: implementada
modulo: urbancontext
rf: [RF21, RF22, RF23, RF26]
autor: juanjosolerg
fecha: 2026-10-27
---

# 007 · Validación de variantes municipales GeoJSON

Issue #81. Rama `fix/municipal-catalog-validation`, encadenada sobre #82.
Corrección propia P5 con revisión final delegada; no toca otros módulos.

## Problema

El parser aceptaba elementos sin type=Feature y convertía propiedades booleanas
u otros escalares en identificadores/nombres. Esto podía importar etiquetas
inventadas a partir de datos mal formados. Las regresiones se comprueban antes
del arreglo, marcadas con @Tag("regression").

## Criterios de aceptación

1. Una FeatureCollection solo admite elementos de tipo Feature.
2. Identificadores configurados: texto no vacío o entero; no booleano, decimal,
   null, objeto o lista. El nombre debe ser texto, sin coerción de otros tipos.
3. MultiPolygon conserva partes desconectadas y huecos. La detección excluye
   interior de huecos y espacio entre polígonos.
4. En GeoJSON, duplicados idénticos de una parada se colapsan;
   el mismo identificador con coordenadas distintas se rechaza.
   El JSON de líneas EMT comunicado por el equipo se procesa aparte desde #169: primera aparición por codParada, validando todos los registros y manteniendo atomicidad.
5. Si falla guardar después de borrar/flush del catálogo anterior, la transacción
   revierte y conserva filas originales (incluidos sus ids) e importedAt;
   el intento se marca fallido de forma separada.
6. Pruebas focalizadas, suite completa y fronteras en verde.

## Alcance y contrato

Cambio mínimo en `GeoJsonCatalogParser` y tests propios. Sin nuevas bibliotecas,
API HTTP, cambios de esquema, fuentes nuevas, estado arquitectónico ni C4.
Se mantienen las propiedades configurables y el orden GeoJSON longitud/latitud.
Las fixtures representan casos sintéticos de contrato, no territorios reales.

## Pendientes externos

No certifica el esquema de los ficheros actuales del Ayuntamiento: la descarga
sigue bloqueada por el entorno y el usuario autorizó dejarla pendiente.
Los campos territoriales y su correspondencia real requieren acceso oficial,
según `../fuentes-municipales.md`. No se actúa sobre autenticación o endpoints.

## Evidencia

Antes del arreglo: 11 pruebas, 6 fallos que reproducen las coerciones y Feature
inválida. Después: 21 pruebas focalizadas sin fallos; suite completa con 483
pruebas, 0 fallos, 0 errores y BUILD SUCCESS. PostgreSQL 16 real y Java 17.
