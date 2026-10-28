---
estado: implementada
modulo: urbancontext
rf: [RF21, RF22, RF23]
autor: juanjosolerg
fecha: 2026-10-27
---

# 003 · Catálogos municipales trazables

Issue #72; depende de #71. Revisión final delegada por el usuario, con PR
encadenadas sin merges. Verificación real de datos municipales pendiente por
instrucción expresa del usuario; las fixtures son sintéticas.

## Alcance y contrato

Solo módulo `urbancontext`: áreas territoriales, activos, estado de fuentes e
importadores. `shared.geo` se expone como interfaz nombrada de Modulith (propiedad
P5); no se toca otro bloque. Sin endpoints ni contrato HTTP nuevo.

## Criterios de aceptación

1. Dado un GeoJSON WGS84 con propiedades configuradas, al importar se conservan
   identificador externo, nombre, geometría y fuente; Point para activos y
   Polygon/MultiPolygon para límites; orden de ejes GeoJSON longitud/latitud.
2. Al repetir una importación de la misma fuente, no se duplican registros.
   Duplicados EMT idénticos por línea se colapsan; conflictos se rechazan.
3. Fichero vacío, propiedades ausentes, coordenadas fuera de rango o CRS
   proyectado se rechazan; nunca se inventan nombres ni límites.
4. Una descarga fallida o inválida conserva el último catálogo válido y marca
   la fuente degradada. La sustitución de una fuente es transaccional.
5. Cada fuente tiene importedAt, expiresAt (48 h), lastAttemptAt y errorCode.
   La caducidad es una política local de calidad, no la fecha de observación
   municipal, que esta versión no conoce.
6. Descargas fijas municipales HTTPS: sin URLs provenientes de peticiones,
   sin redirecciones, timeout de conexión 3 s, inactividad de lectura 5 s y
   tamaño máximo 16 MiB. Importación programada optativa, diaria.
7. Tests PostgreSQL real y fronteras Modulith en verde.

## Datos

Migración nueva `V202610271600__urbancontext_create_catalogs.sql`: `urban_areas`,
`urban_assets` y `urban_source_states`. Índice de posición de activos y unicidad
por fuente e identificador externo. Sin FK o entidades de otro módulo.

## Supuestos y límites

- [CONFIRMADO] Fuentes de Málaga y geometría en aplicación (ADR-0003/0005/0006).
- [CONFIRMADO] No se integra meteorología ni geocodificador.
- [CONFIRMADO] El usuario deja pendiente la prueba real de las descargas.
- [INFERIDO] Caducidad 48 h y actualización diaria para esta práctica; se explican
  en la documentación para que la calidad nunca se presente como tiempo real.
- [PENDIENTE EXTERNO] Confirmar los nombres de propiedades de los ficheros
  territoriales antes de activar importación real. Son configurables y el
  importador falla de forma controlada si no coinciden.

Las pruebas locales no certifican que el esquema municipal actual coincida.
