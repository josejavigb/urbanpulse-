# Estado de P5 para revisión

## Entregas encadenadas, sin merges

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
| 9 | #78 | #90 → feature/urban-context-dependencies | HTTP protegido y mapa Leaflet conectado de Málaga | 570 pruebas backend, 23 UI y Chromium |

Tras integrar una base, dirigir la siguiente PR a develop y exigir CI y revisión
antes de integrar. No se han fusionado PR ni cerrado manualmente Issues; la combinación local de
dependencias de 009 está autorizada y no integra cambios en develop/main. El CI
general solo se activa contra develop/main: las pruebas locales de las ramas
encadenadas no equivalen a una ejecución CI. La vista y la recuperación añaden workflows propios de P5 para sus ramas encadenadas.

## Cobertura y pendientes

- RF21: cálculo territorial, importación y snapshot implementados con fixtures
  sintéticas en tests. Falta verificar mapeo/resultado con ficheros municipales reales.
- RF22: candidatos con prefiltro y Haversine, orden, asociación explícita y versión
  optimista. Concurrencia probada con transacciones reales: una selección gana y
  la perdedora recibe 409 URBAN_CONTEXT_CONFLICT sin sobrescribir. API Java
  probada; consulta y asociación HTTP implementadas en la integración aislada 009 sobre #66, aún sin integrar en develop.
- RF23: catálogos oficiales configurables, fechas de ingesta/caducidad y calidad.
  Descargas reales pendientes por decisión del usuario tras HTTP 403 del entorno.
- RF24: panel Leaflet conectado mediante HTTP, con mapa inicial de Málaga, roles
  reales de #66, consulta y selección persistida; preview sintética separada.
  Integración aislada 009 (#78), sin merges ni cambios propios en P1. Contrato
  generado acotado P5 y tipos generados; #39 general sigue siendo de P1.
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
2. Integrar también P1 #66 cuando su responsable la revise; el usuario autoriza
   desde la spec 009 combinarla como dependencia aislada, sin esperar su merge.
3. Revisar la entrega 009 de #78: endpoints, rol OPERATOR, 401/403, contrato
   acotado P5, tipos y contenedor; trasladar al contrato general cuando llegue #39.
4. Incorporar el componente P5 desde la sesión/navegación del equipo cuando su
   responsable lo integre; la entrada propia ya permite probar HTTP real.
5. Verificar fuentes municipales y teselas con acceso de red; no cargar fixtures
   de tests/preview como datos reales.
6. Añadir las Issues al Project UrbanPulse cuando se disponga de acceso de gestión.

P5 queda preparado por entregas, pero no se considera completo de extremo a extremo
hasta resolver esas dependencias. No ocultar los pendientes en una entrega final.

## Integración aislada 009

El usuario autoriza combinar #66 como dependencia sin fusionar PR. Base local
5c4ff57: entregas P5 anteriores + fachada P1, sin conflictos. Cambios propios
solo en P5, workflows propios, dependencias/scripts frontend, dependencia springdoc
3.0.3 necesaria para Boot4/ADR-0008 y entrada propia del changelog. No se edita
código ajeno. La dependencia web de seguridad hacia la API raíz identity queda
documentada en la spec 009. Instrucciones y capturas: 009-connected-context/uso-local.md.

PR #90 en borrador para revisión; base aislada de dependencias. Verificación final:
570 pruebas backend, 0 fallos/errores/omitidas; BUILD SUCCESS. 23 pruebas UI, lint
y ambos builds en verde. CI remoto se comprueba después de publicar.
