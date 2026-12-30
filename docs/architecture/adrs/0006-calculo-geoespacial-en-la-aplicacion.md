---
status: accepted
date: 2026-10-03
---

# Hacer el cálculo geoespacial en la aplicación (sin PostGIS en la v1)

## Contexto

Varios requisitos necesitan cálculo geográfico:

- RF04: localización.
- RF16: duplicados por proximidad y tiempo.
- RF17: análisis zonal.
- RF21: barrio y distrito a partir de coordenadas.
- RF22: activo urbano más probable por distancia, con un nivel de confianza.

La propuesta v12 indica "distancia real (Haversine)". RF16 (P4) y RF22 (P5) necesitan la misma función de distancia; si cada bloque la implementa por su cuenta, quedan duplicadas y pueden divergir.

## Opciones consideradas

1. PostGIS: `ST_DWithin`, `ST_Contains`, índices GiST.
2. Cálculo en Java sobre `latitude`/`longitude` (`double`, WGS84 en grados): Haversine para distancias y punto-en-polígono para barrios.
3. Un servicio externo de geocodificación o geometría.

## Decisión

Opción 2: una implementación por proceso, mantenida por P5. En el monolito,
todos los módulos usan `shared.geo`; el servicio de datos externos conserva
una copia de las clases puras y del parser, con los mismos fixtures, casos y
valores de prueba. No se crea una biblioteca ni un install compartido. El acuerdo
de Nacho y Fernando en #402 adapta esta regla a los procesos de ADR-0022,
igual que la copia de verificación RS256 de ADR-0024. No permite variantes
por módulo ni algoritmos divergentes. Contrato común:

- `distanceMeters(a, b)`: Haversine.
- `boundingBox(center, radiusMeters)`: prefiltro barato en SQL (`latitude BETWEEN … AND longitude BETWEEN …`) antes de aplicar Haversine en memoria.
- `contains(polygon, point)`: ray casting, o JTS si los polígonos lo complican. Lo decide P5 en su spec.

Las distancias van **siempre en metros** y llevan la unidad en el nombre (`distanceMeters`, `radiusMeters`).

> **Cálculos para revisar a mano** (φ = latitud, λ = longitud, en **radianes**):
>
> - Haversine: `a = sin²(Δφ/2) + cos φ₁ · cos φ₂ · sin²(Δλ/2)` y `d = 2R · atan2(√a, √(1−a))`, con `R = 6 371 008,8 m` (radio medio terrestre).
> - Caja de prefiltro para un radio `d` alrededor de `(φ₀, λ₀)`: `Δφ = d / R` y `Δλ = d / (R · cos φ₀)`. Para pasar a grados se multiplica por `180/π`. Vale para radios pequeños y lejos de los polos; Málaga, a unos 36,7° N, cumple.
> - Comprobación rápida: 1° de latitud equivale a `R · π/180 ≈ 111 195 m`.
> - Error de la esfera frente al elipsoide: ≤ 0,5 %. A 50 m son menos de 25 cm, irrelevante para asociar activos.
> - Error típico: olvidar convertir grados a radianes antes de `sin`/`cos`.

## Consecuencias

- (+) No hace falta extensión ni imagen especial de PostgreSQL.
- (+) Es fácil de probar unitariamente con propiedades conocidas.
- (−) Las consultas espaciales no tienen índice espacial. Con muchos datos, duplicados y análisis zonal serán lentos.
- **Criterio de revisión medible:** si el p95 de la búsqueda de duplicados supera **500 ms** con un volumen realista (por ejemplo, 50 000 incidencias), se abre un ADR nuevo para migrar a PostGIS (`postgis/postgis:16-3.x`).

## Verificación

Tests unitarios de `shared.geo`:

- `d(a, a) = 0`.
- Simetría: `d(a, b) = d(b, a)`.
- 1° de latitud ≈ 111 195 m (tolerancia de 1 m).
- Un punto dentro, uno fuera y uno en el borde de un polígono sencillo.

## Aceptación

Aceptado el 2026-10-30 (issue #12): está implantado en `shared.geo` (`GeoPoint`, `GeoDistance` con Haversine, `GeoPolygon` y `GeoBoundingBox`), que mantiene P5 (PR #70 y #73). Ningún módulo calcula distancias por su cuenta.
