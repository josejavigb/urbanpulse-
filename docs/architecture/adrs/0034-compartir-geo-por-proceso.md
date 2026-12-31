---
status: accepted
date: 2026-12-30
---

# Compartir la implementación geográfica por proceso

Amplía [ADR-0006](0006-calculo-geoespacial-en-la-aplicacion.md), sin reescribirlo.

## Contexto y opciones

ADR-0022 separa datos externos del monolito. Ambos necesitan las funciones puras
geo y el parser municipal, sin dependencia de entidades ni acceso a otra BD.
Una biblioteca publicada obligaría a coordinar un artefacto adicional. Mantener
copias divergentes impediría reproducir las mismas decisiones territoriales.

## Decisión

Una implementación por proceso: shared.geo en el monolito y copia pura equivalente
en datos externos. Mismos fixtures, casos y valores de prueba; sin librería compartida,
install previo, PostGIS ni variantes por módulo. P5 mantiene ambos lados.
El ADR-0006 aceptado conserva exactamente su texto integrado.

## Consecuencias y verificación

- (+) Los procesos compilan/despliegan independientemente.
- (−) Una corrección geográfica requiere trasladarse y verificarse en ambos.
- GeoDistanceTest, GeoTerritoryTest y los fixtures del parser comprueban equivalencia.
  Revisar si esos tests divergen; no autoriza algoritmos distintos por servicio.

## Aceptación

Acuerdo de Fernando y Nacho en #402, confirmado el 30/12/2026:
[Fernando](https://github.com/josejavigb/urbanpulse-/pull/402#issuecomment-8224365485),
[Nacho](https://github.com/josejavigb/urbanpulse-/pull/402#pullrequestreview-6562389116).
0032 y 0033 están reservados en #413 y #420.
