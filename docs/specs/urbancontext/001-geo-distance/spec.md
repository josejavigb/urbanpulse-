---
estado: implementada
modulo: urbancontext
rf: [RF22]
autor: juanjosolerg
fecha: 2026-10-27
---

# 001 · Distancias geográficas para activos próximos

Issue: [#69](https://github.com/josejavigb/urbanpulse-/issues/69).

## Objetivo

Proporcionar la implementación única de Haversine que mantiene P5 en
`shared.geo`, según ADR-0006. Será la base del cálculo de proximidad de activos
urbanos (RF22); esta entrega no asocia activos todavía.

## Alcance

- Incluye: coordenadas WGS84 en grados, validación de entradas y distancia en
  metros mediante Haversine, sin librerías nuevas.
- Fuera de alcance: caja de prefiltro, punto-en-polígono, importación de capas,
  persistencia, asociación de activos, consumidores de eventos, endpoints y UI.
  Estas funcionalidades tendrán sus propias entregas.
- No modifica archivos de otros bloques. RF08 pertenece a P4. Las futuras
  visualizaciones de P5 usarán Leaflet conforme a ADR-0012; esta entrega es Java.

## Criterios de aceptación

1. Dadas coordenadas finitas con latitud entre −90 y 90 y longitud entre −180 y
   180, incluidos los extremos, cuando se construye un punto, entonces conserva
   sus valores en grados, sin intercambiar ni normalizar los ejes.
2. Dada una coordenada fuera de rango, NaN o infinita en cualquiera de los ejes,
   cuando se construye un punto, entonces se rechaza con `IllegalArgumentException`.
3. Dado un punto válido, cuando se calcula su distancia a sí mismo, entonces
   devuelve cero metros.
4. Dados dos puntos válidos, cuando se calcula la distancia en ambos sentidos,
   entonces es simétrica (tolerancia absoluta de 0,000001 m) y no negativa.
5. Dados (0°, 0°) y (1°, 0°), cuando se calcula la distancia, entonces devuelve
   aproximadamente 111 195 m, con tolerancia de 1 m, como establece ADR-0006.
6. Dados (0°, 179,9°) y (0°, −179,9°), cuando se calcula su distancia, entonces
   toma el arco menor y devuelve aproximadamente 22 239 m (tolerancia de 1 m).
7. Dados puntos antípodas, cuando se calcula la distancia, entonces devuelve
   un valor finito próximo a π × 6 371 008,8 m (tolerancia de 1 m). Para cualquier
   par válido el resultado queda entre cero y π × 6 371 008,8 m.
8. Dadas coordenadas con la misma latitud polar y distintas longitudes, cuando
   se calcula su distancia, entonces es cero con tolerancia de 0,000001 m.
9. Dado un punto nulo en cualquiera de los argumentos, cuando se calcula una
   distancia, entonces se rechaza con `IllegalArgumentException`.
10. Dada la nueva utilidad, cuando se ejecuta `ModularityTests`, entonces se
    mantienen las fronteras de módulos. No se cambian sus consumidores.

## Contrato (ADR-0008)

No añade ni modifica endpoints REST, DTO HTTP ni el contrato OpenAPI.
API Java propuesta, en `com.urbanpulse.backend.shared.geo`:

```java
public record GeoPoint(double latitude, double longitude) {}

public final class GeoDistance {
    public static double distanceMeters(GeoPoint a, GeoPoint b);
}
```

El constructor del record valida las coordenadas. La utilidad no tiene estado
ni requiere un bean Spring. Usa el radio medio terrestre de ADR-0006:
6 371 008,8 m. Convierte los ángulos a radianes antes del cálculo y protege el
valor intermedio de Haversine frente al redondeo fuera del intervalo [0, 1].

## Eventos (ADR-0004)

No publica ni consume eventos; no activa asincronía ni registro JDBC.

## Datos (ADR-0005)

Sin tablas, columnas, migraciones ni llamadas externas.

## Impacto en otros módulos

Ningún cambio en `identity`, `incidents`, `lifecycle`, `search` ni en el resto de
`shared`. P4 podrá reutilizar la API posteriormente, sin implementar aquí sus
funcionalidades. No se modifica ninguna entidad o repositorio ajeno.

## Validación prevista

Tests unitarios en `src/test/java/com/urbanpulse/backend/shared/geo/` para los
criterios 1–9. Test de fronteras existente para el criterio 10. Al finalizar la
implementación se ejecutará `./mvnw -B verify` y se revisará el diff.

## Supuestos

- `[CONFIRMADO]` P5 mantiene `shared.geo` (AGENTS.md, ADR-0003 y ADR-0006).
- `[CONFIRMADO]` ADR-0006 está en propuesta, pero AGENTS.md exige seguirlo como
  convención. No se cambia su estado ni se introduce una decisión arquitectónica.
- `[CONFIRMADO]` Las distancias se expresan en metros y las coordenadas en WGS84.
- `[CONFIRMADO]` Un record y una utilidad estática son suficientes para esta entrega;
  sus nombres y la política de rechazo fueron aprobados con esta spec en el chat
  el 2026-10-27.
- `[CONFIRMADO]` No se implementan geocodificación externa, meteorología ni RF25.

## Preguntas abiertas

Ninguna sobre los requisitos de esta entrega. Spec aprobada en el chat el
2026-10-27. El plan requiere aprobación antes de implementar, conforme a AGENTS.md.

## Resultado de la implementación

Plan aprobado e implementado el 2026-10-27. `GeoPoint` y `GeoDistance` y sus
pruebas están exclusivamente en `shared.geo`. Sin cambios en otros bloques.
Verificación completa desde cero con Java 17 y PostgreSQL real en Testcontainers:
`Tests run: 439, Failures: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.
La trazabilidad de los criterios está en [plan.md](plan.md).
