# Estado de P5 para revisión

## Cierre técnico del 30/10: develop 90f498d

#70, #73, #75, #77, #79, #82, #83, #85 y #116 ya están incorporadas a develop
mediante las integraciones del equipo. Roles #66, permisos comunes #89,
auditoría y contrato OpenAPI general #101 también están disponibles.

Issue #78 está cerrada con #116: endpoints de operador, auditoría bajo INCIDENT,
tipos del contrato general y mapa Leaflet de Málaga. D-UC2 está cerrada.
#90 permanece cerrada sin fusionar; #92 recoge el informe final para revisión.
Inventario y evidencia vigentes: [informe-cierre-p5.md](informe-cierre-p5.md).
El merge de #116 fue autorizado expresamente por el usuario; #92 no se fusiona aquí.

Pendientes: revisión e integración del cierre #92, montaje desde sesión/navegación
por sus responsables y las dos verificaciones externas aplazadas por el usuario
(datos municipales reales y teselas OSM). D-UC4/D-UC5 conservan sus límites de
fechas desconocidas y ausencia de backfill, sin ampliar la v1.

## Inventario histórico de las entregas encadenadas

Las bases, cifras y dependencias siguientes describen las entregas originales;
no representan el estado actual de develop indicado arriba.

| Orden | Issue | PR | Entrega | Evidencia local |
|---|---|---|---|---|
| 1 | #69 | #70 → develop | Coordenadas WGS84 y Haversine | 439 pruebas backend |
| 2 | #71 | #73 → feature/geo-distance | Caja conservadora y polígonos con huecos | 453 pruebas backend |
| 3 | #72 | #75 → feature/geo-territory | Catálogos municipales y fuentes trazables | 460 pruebas backend |
| 4 | #74 | #77 → feature/urban-catalogs | Contexto asíncrono y candidatos con asociación Java | 468 pruebas backend |
| 5 | #76 | #79 → feature/incident-urban-context | Vista contextual Leaflet aislada | 11 pruebas UI, lint, builds y Chromium |
| 6 | #80 | #82 → feature/urban-context-view | Publicaciones JDBC y recuperación tras reinicio | 471 pruebas backend |
| 7 | #81 | #83 → fix/urban-context-event-recovery | Validación GeoJSON y rollback de catálogos | 483 pruebas backend |
| 8 | #84 | #85 → fix/municipal-catalog-validation | Conflicto 409 e idempotencia concurrente | 485 pruebas backend |

Tras integrar una base, dirigir la siguiente PR a develop y exigir CI y revisión
antes de integrar. No se han hecho merges ni cierres manuales de Issues. El CI
general solo se activa contra develop/main: las pruebas locales de las ramas
encadenadas no equivalen a una ejecución CI. La vista conserva su workflow UI;
el backend usa el CI general al dirigirse a develop, sin un workflow duplicado.

## Cobertura y pendientes

- RF21: cálculo territorial, importación y snapshot implementados con fixtures
  sintéticas en tests. Falta verificar mapeo/resultado con ficheros municipales reales.
- RF22: candidatos con prefiltro y Haversine, orden, asociación explícita y versión
  optimista. Concurrencia probada con transacciones reales: una selección gana y
  la perdedora recibe 409 URBAN_CONTEXT_CONFLICT sin sobrescribir. API Java
  probada; asociación HTTP pendiente de P1.
- RF23: catálogos oficiales configurables, fechas de ingesta/caducidad y calidad.
  Descargas reales pendientes por decisión del usuario tras HTTP 403 del entorno.
- RF24: panel y mapa Leaflet verificables en preview, sin conexión al backend.
  Consulta/selección protegida, generación de tipos y conexión final se siguen en #78 y esperan P1 #66
  y contrato OpenAPI #39. No se implementa autenticación paralela ni se modifica P1.
- RF26: alta 201 sin llamadas externas, consumo después del commit, calidad
  degradada/no disponible e idempotencia comprobadas con PostgreSQL real.
  Registro JDBC y recuperación tras reinicio probados en spec 006 (D-UC1 cerrada).
  Los fallos se reanudan al arrancar; no hay planificador de reintentos periódicos.

No se implementan RF08 (P4), geocodificador, meteorología, modelos ni RF25.
Detalles de deuda en [deuda-tecnica.md](deuda-tecnica.md).

## Archivos compartidos

Dependencia JDBC en pom.xml y configuración de publicaciones autorizadas expresamente
para la recuperación de eventos. Además, entradas propias en CHANGELOG.md y dependencias/scripts/lockfile frontend
necesarios para P5. CI de P5 en archivo nuevo. Sin cambios en App.tsx, navegación,
entidades o repositorios de P1–P4, ni en migraciones ya existentes.

## Para terminar la integración

1. Integrar las PR revisadas por orden, con CI verde; actualizar develop.
2. Esperar P1 #66 como ha pedido el usuario y acordar el acceso de P5 a su fachada.
3. Resolver la Issue #78 de endpoints: completar rol de operador, 401/403, consulta de
   contexto y selección de candidato, contrato OpenAPI y cliente generado.
4. Conectar el panel mediante un contenedor propio P5 y probar API con MSW.
5. Verificar fuentes municipales y teselas con acceso de red; no cargar fixtures
   de tests/preview como datos reales.
6. Añadir las Issues al Project UrbanPulse cuando se disponga de acceso de gestión.

P5 queda preparado por entregas, pero no se considera completo de extremo a extremo
hasta resolver esas dependencias. No ocultar los pendientes en una entrega final.
