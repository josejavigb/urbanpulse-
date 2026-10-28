---
estado: implementada
modulo: urbancontext
rf: [RF21, RF22]
autor: juanjosolerg
fecha: 2026-10-27
---

# 002 · Proximidad y geometría territorial

Issue: #71. Depende de #69 / PR #70.

## Objetivo y alcance

Completar las utilidades de P5 de ADR-0006 sin tocar módulos ajenos ni añadir
librerías. `GeoBoundingBox.around` calcula el prefiltro inclusivo de proximidad;
`GeoPolygon.contains` aplica ray casting a polígonos locales con huecos.

## Criterios de aceptación

1. Dado un radio cero, al calcular la caja, los límites coinciden con el centro.
2. Dado un radio válido, la caja incluye los candidatos del círculo; para no
   perder extremos usa Δλ = asin(sin(d/R)/cos(φ)), límite esférico conservador
   que concreta la aproximación local de ADR-0006. Los extremos se redondean hacia fuera.
3. Si toca polos o cruza antimeridiano, el rango de longitud se amplía a todo
   WGS84, preservando un solo BETWEEN. El filtro final siempre es Haversine.
4. Radios inválidos, centro nulo y cajas desordenadas se rechazan.
5. Un punto interior o sobre el borde está incluido; exterior o interior de un
   hueco está excluido. Se incluye el borde del hueco, siguiendo pertenencia a
   la superficie cerrada. Los anillos pueden venir abiertos o cerrados.
6. Polígonos cóncavos y listas mutables de entrada mantienen el comportamiento;
   las listas se copian. Anillos degenerados o que cruzan antimeridiano se rechazan.
7. Las pruebas de fronteras de módulo siguen pasando.

## Contrato, eventos y datos

Solo API Java en `shared.geo`: `GeoBoundingBox` y `GeoPolygon`. Sin endpoints,
eventos, tablas o migraciones. Un único radio terrestre, con visibilidad de
paquete. Fuera: validación topológica completa de polígonos, PostGIS, geocoding,
consumidores P4 y mapa RF08. Las capas se validan al importarlas en la siguiente entrega.

## Supuestos

- [CONFIRMADO] P5 mantiene geometría; ADR-0006 prevé ray casting y prefiltro.
- [CONFIRMADO] El usuario delegó decisiones rutinarias y revisión final y autorizó
  PR encadenadas sin merges. No se marca una aprobación humana específica inexistente.
- [INFERIDO] Ampliar la caja fuera del dominio local reduce rendimiento, preserva
  corrección y evita introducir consultas SQL especiales.

## Verificación

`GeoTerritoryTest`: radio cero, destinos sobre círculos en 360 orientaciones con
varios radios y centros, polos, antimeridiano, radio global, entradas inválidas,
concavidad, huecos, bordes y copias defensivas. `ModularityTests` existente.
