# Verificación de integración · capacidad · 2026-12-11

## Continuación 2026-12-12

### Orquestación completa verificada

- `clean verify` sobre el Java de develop 03f02b3a: **2417 tests, 0 fallos/errores/omitidos; BUILD SUCCESS**. Posteriormente se integra 713a2422 (#343), que solo cambia el picker frontend y su regresión; no cambia ese backend ni la API. CI comprueba también la rama final.
- Plantilla de 10.000 regenerada con scriptVersion=2 y Flyway 202612111200. Siete reglas aprobadas. Huella `ac9e9a623d216d0ffaaf026949c857303d52b1cfb3beb0518cc43874c904dcf4`. Restaurada por el runner antes de cada ensayo; restaurada/verificada otra vez al terminar para retirar las escrituras técnicas.
- **run.sh común, sin modificarlo**, una repetición por operación, condición explícita `engineering-check`, propósito `engineering-not-official`. Confirmados histogramas y reposo con Prometheus, autenticación volume, ejecución, summary/muestras y meta con endedAt y dirty=false.
- Mapa: 25 peticiones de medida, 0 errores HTTP, 0 fallos funcionales, 0 descartes. Altas: 4 peticiones de medida, 4 respuestas esperadas de creación, 0 errores/fallos/descartes. Los cuatro POST son el número observado por k6 (no se presupone que tasa×duración sea un entero exacto de peticiones).
- **Métrica #333 real:** Actuator y Prometheus devuelven incidents_creation_total{location_source="MAP"}=4; GPS/MANUAL=0 en ese proceso. La carga SQL no se contó como altas de API. No se interpreta ese incremento como throughput/latencia oficial.
- La CLI por nivel y las ventanas oficiales enlazadas al manifiesto consumen ambos artefactos reales. Ambos salen **notVerifiable**, sin ventanas con 100 muestras ni tres repeticiones, y officialMeasurement=false. Un primer intento abortado en setup conserva endedAt nulo y se excluye; no se convierte en error cero ni en medición válida.
- privacy del kit: seis ficheros de muestras/resumen revisados, sin url, ids ni tokens. La muestra de escritura procede del dataset precargado y **solo sirve para humo**, no acredita representatividad ni ausencia de duplicados artificiales.

#### Ajustes locales, sin cambios de infraestructura en el repositorio

El build Docker habitual no pudo descargar Maven por restricciones de red. Para este ensayo se copió el JAR que acababa de pasar verify a una imagen temporal con la **misma etapa runtime eclipse-temurin:17-jre**; no se cambió Dockerfile. Los permisos locales 0700/0600 del checkout impedían a Prometheus leer su configuración: se habilitó lectura temporal y se restaura al parar. k6 intentó alcanzar backend a través del proxy del entorno (403 en setup): un override Compose fuera del repo excluyó **solo nombres internos** de Docker de ese proxy, sin eludir restricciones de fuentes externas ni cambiar auth/kit. El runner rechazó las ejecuciones sin Prometheus listo o con setup inválido.

Estos ajustes no certifican el build Docker habitual en este entorno ni el despliegue congelado. La campaña oficial necesita #234, versión/configuración final y pool representativo aprobado con José. No se ejecutó esa campaña, no se cambió ningún SLO y no se atribuye cuello de botella.

Actualización de #340 con develop 03f02b3a, que ya incluye el kit #338 y #317/#331/#332/#333. Conflicto solo en CHANGELOG resuelto preservando entradas. Repetidos 282 tests Node conjuntos, sin fallos/omitidos. La nueva métrica de altas es incidents_creation_total y el ejecutor mantiene CITIZEN/OPERATOR, sin cambios de contrato RF08 ni implementación de permisos ajena.

Revisión de #348: 12 tests originales/modularidad y 2 comprobaciones locales adicionales de atomicidad/concurrencia aprobados; APPROVE emitido para el paso 1. Revisión de #346: 101 tests de mapa/detalle/evidencias/fallback/modularidad aprobados, pero los permisos reales de equipo/designación/reasignación necesitan la implementación complementaria de José. #205/#231 no se cierran con esos dobles.

Los ensayos del 11 de diciembre que siguen son evidencia histórica y no sustituyen la validación del nuevo esquema ni la campaña congelada. Los resultados y CI de la continuación se registran en #340/#238. Las muestras finales de nuevas altas siguen pendientes de validación representativa con José; el dataset precargado y su contraseña ya están disponibles.

Refs #238/#340. **Humo técnico, no campaña ni resultado de capacidad.** Backend de develop c422adbc; adaptador 726565f4; kit #338/6b7d98e; PostgreSQL 16 y k6 1.2.2 en contenedor, Java 17 local con dev,perf. Hubo tests concurrentes: no comparar estas latencias con SLO como evidencia oficial. No hubo tres repeticiones ni v0.2.0 congelada.

## Datos y restauración reales

- `volume.mjs generate --size 10000`: plantilla regenerada con scriptVersion=2, semilla 42, fecha de referencia 2026-11-01; 7 reglas del dominio aprobadas, verificada.
- Huella: `feec28d040ee83d2bc2470f8de69b53109399293b69341f7f444ecdc6de71daf`.
- `volume.mjs restore 10000`: 0,5 s, misma huella y recuentos; `verify`: 7 reglas aprobadas en urbanpulse_bench.
- Inicio de sesión con cuentas generadas reales a través de loginAll/accountSet del kit, no ACCOUNTS=dev. Máximo de cuentas por presupuesto comprobado en tests.

## Ejecución real, sin interceptar HTTP

Se montó block2 junto al kit revisado en rutas separadas del contenedor. `capacity.js` importó auth/operations/checks/pacing/SLO/summary reales del kit. No se copió ni modificó código de Nacho. La prueba directa de componentes **no pretende certificar run.sh completo con reposo/Prometheus**; la configuración generada sigue su contrato y la restauración se verificó por separado. Su orquestación de campaña queda para la referencia congelada.

| Perfil técnico | Resultado de medida |
|---|---|
| Mapa, llegada fija: 10/s, 12 s, presupuesto 2 VUs | 119 HTTP, 0 errores HTTP, checks 100%; **2 dropped_iterations** conservadas |
| Mapa, VUs crecientes: rampa 1→2 y meseta 4 s, pacing 1 s | 8 HTTP en meseta, 0 errores, checks 100%; evidencia insuficiente para percentiles/capacidad |
| Mapa, llegada creciente: rampa 1→2/s y meseta 4 s | 8 HTTP en meseta, 0 errores, checks 100%; evidencia insuficiente |
| Altas, llegada fija: 1/s, 3 s, 1 VU, sin calentamiento | 3 altas, 0 errores, checks 100%; evidencia insuficiente |

Las altas usaron una partición de 10 coordenadas/categorías únicas extraídas de los datos de José, con huella. Reutilizar puntos de la base solo sirve para este humo: **no es el pool representativo ni evita duplicados artificiales en la campaña**. Se restaura al terminar. No se inventan posiciones finales ni se optimiza el sistema para eliminar los drops.

## Exportación y análisis comprobados

- Exportador oficial sobre muestras crudas + binding de etiquetas desde el escenario declarado: las dos pérdidas de iteraciones siguen presentes, una en ventana completa y otra en parcial. La ventana completa tiene 100 muestras; la parcial 19 y complete=false/verifiable=false. No se convierten datos ausentes en cero.
- Los contadores del ejecutor real pueden carecer de phase/load/operation aunque tengan scenario: bindKitPoints completa solo desde el manifiesto y rechaza escenarios desconocidos o contradicciones. Regresión primero roja y luego verde. No infiere carga por tiempo ni recalcula percentiles fuera del estimador del kit.
- Los tres perfiles de mapa y las altas pasan el pipeline de ventanas real. El normalizador de summary por escenario y el agregado de tres repeticiones tienen tests de procedencia, duración, descartes, nivel, incomparabilidad y evidencia ausente.
- `privacy.mjs`: muestras/resumen del mapa y de las altas, sin url, ids ni tokens (2 ficheros por ensayo).

## Verificaciones automáticas

- Node: **282 tests**, 23 suites, 0 fallos/omitidos; block2, demo, volume-data y los 66 tests del kit real. Incluye regresión roja/verde para comparar tasas fijas distintas sin permitir presupuestos VU distintos entre niveles.
- `./mvnw -B clean verify` con configuración Maven del entorno: **2279 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**, contrato y modularidad incluidos.
- Regresiones del kit #338 repetidas; revisión APPROVE sobre 6b7d98e. No se modificó backend, frontend, contrato RF08, permisos, esquema ni dependencia.

## Pendiente antes de campaña

#338 aún debe integrarse sin conflictos (Nacho/equipo). #234 debe congelar v0.2.0. Registrar perfiles finales, recursos/reposo y muestra representativa de escritura acordada con José; restaurar entre al menos tres repeticiones. Más de 10 operadores/50 ciudadanos distintos requiere ampliar el contrato de cuentas de datos, no reciclarlas. #192 sigue pendiente y no se valida la privacidad futura usando el contrato actual.
