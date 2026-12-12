---
estado: borrador
modulo: urbancontext
autor: Juanjo
fecha: 2026-12-11
---

# Plan condicionado · RF04 municipal (#335)

Refs #339, #243. Preparación autorizada; **no aprobado para implementación**. La spec sigue en borrador. No da por aceptado el ADR propuesto por Fernando ni ADR-0017.

## Puertas de entrada

1. Q-1: URL/capa oficial, licencia, CRS, identificador y nombre; confirmar número de portal. Registrar muestras positivas y sin candidato. El proxy sigue bloqueando el portal el 11 de diciembre; no inventar campos.
2. Q-2: concretar umbral, empates y precisión según fuente. Nacho acepta punto–segmento en shared.geo sin dependencia nueva si hay tramos; no implementar hasta conocer la geometría.
3. Q-3/Q-6: Fernando, Nacho y Juanjo acuerdan proyección, foto y dirección del reporte (#197/ADR-0029). El nuevo ADR estrecho de fachada debe aprobarse antes de escribir en incidents. Javier revisa lo visible; RF08 no cambia.
4. Aprobar spec y este plan con rutas concretas una vez resueltas las puertas. Cualquier servicio, esquema o dependencia requiere su decisión compartida previa.

## Pasos previstos, archivos y pruebas

| Paso | Propiedad y archivos previstos | Criterios/tests/comando |
|---|---|---|
| 1. Fuente y contrato | Juanjo: esta spec/plan y DD-002; fixture municipal saneada bajo src/test/resources/urbancontext, cuando exista fuente verificada | CA8–9: URL/licencia/CRS/campos; revisión documental, sin afirmar parser existente |
| 2. Geometría | Juanjo: shared/geo y su test; nombres concretos tras decidir geometría | CA1–4: extremos, segmento degenerado, punto en tramo, umbral/empate, coordenadas inválidas; test unitario geo |
| 3. Importación/resolución local | Juanjo: urbancontext, siguiendo paquetes actuales de importación/geometría; recursos de configuración y fixture oficial | CA1–5,8: parser real, última copia válida, distancia/calidad/procedencia; unitarios y PostgreSQL 16/Testcontainers |
| 4. Entrega de dirección | **P2, revisión Fernando**: única fachada pública propuesta IncidentService.recordNormalizedAddress y tests; P5: listener/servicio de resolución. Solo tras nuevo ADR aceptado y acuerdo con #197 | CA3,5–6: idempotencia, rol no exigido al listener, solo dirección, alta independiente, ausencia de ciclo; ModularityTests y regresión de incidents |
| 5. Relleno | Juanjo: proyección/coordenadas ya guardadas en urbancontext; persistencia de progreso en mecanismo aprobado, sin lectura de repositorios P2 | CA7: lotes acotados, reinicio, reentrega, coordenadas históricas ausentes, marca retrospectiva y conservación de originales |
| 6. Contrato visible | Solo cambios de consumo aprobados; dueño del detalle revisa. No tocar mapa/frontend por anticipado | CA1,6: permisos de incidents/contexto, no fuga entre reportes, tests web y OpenApiContractTest si hay cambio público |
| 7. Validación y cierre | Juanjo: evidencia de fuente real y spec/plan; Fernando: deuda D-05 | Todos los CA: suite específica, ./mvnw -B verify, snapshot OpenAPI si cambia, diff/status, CI y revisión humana; nunca cerrar por documentación sola |

Las rutas de clases/migraciones del servicio F4 no se inventan antes del contrato de #243. No habrá índices, PostGIS, caché ni optimización anticipada. Una migración nueva solo si el modelo aprobado la exige; nunca editar migraciones integradas.

## #243 y lo que no desbloquea este plan

#324 ya integrada aporta ADR-0020–0026. #337 fija alcance; #327 equipos y #329 confirmación no deciden la foto ni la normalización. ADR-0017 permanece propuesto. Siguen pendientes identidad de reporte/foto, copia de distritos, empaquetado geo compartido, contrato AEMET/cuota/retención, relleno, recibos/revisión y presupuesto de proveedores. Documentar avances no autoriza el microservicio, su esquema ni HTTP compartido.

## Estado verificable actual

Actualización 2026-12-12: Q-6 confirmada por Javier (solo normalizedAddress en mapa; distancia/procedencia OPERATOR en contexto; bandeja sin dirección). Fernando aprueba el borrador y será autor de ADR-0030, después de ADR-0029 y de validar Q-1. Los intentos de catálogo estatal/municipal y referencias públicas no proporcionan aún una capa verificable. Se mantiene la puerta de entrada; no hay autorización para código RF04/F4.

Spec actualizada con comentarios de Nacho y propuesta explícita de Fernando, conflictos con develop resueltos conservando ambas entradas del CHANGELOG. Portal aún bloqueado por proxy. Sin código funcional RF04/F4 ni cierre de D-05. Próxima acción: evidencia Q-1 y acuerdo del nuevo ADR, no implementación especulativa.
