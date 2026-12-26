# Acuerdos y dependencias de F4 · corte del 26/12/2026

Refs #243, #197 y #389. Separa arquitectura aceptada, contratos de integración
pendientes y validación externa. RF04/#335 se atiende después del servicio
obligatorio, sin cerrar D-05 ni declararlo implementado.

## Disponible: no volver a considerarlo bloqueo

- ADR-0022/0023/0024/0025/0027 aceptados: servicio/BD propios, HTTP durable,
  RS256, resiliencia y observabilidad; #359/#360/#363 integradas.
- Receptor mínimo audit/audit-db de #376 integrado. El emisor genérico #387
  sigue en revisión y es de José: P5 no lo duplica ni le añade otro emisor.
- #371 aprobada por Nacho, Javi y Fernando; fusionada con autorización del
  responsable el 26/12. UUID local nullable y auditoría de activo disponibles.
- #361/#362 integradas; detalle y permisos no son implementación pendiente.
- #197: José confirmó decisión 4 (URLs/referencia operativa y lifecycle) y Javi
  decisión 6 (unión desde search), y Fernando aceptó ambas respuestas. Incluye
  `reportsOf(incidentId)` para avisos por reporte. No volver a pedir ese visto
  bueno. **ADR-0029 aún figura proposed en develop**; falta el cambio formal.
- Fuentes municipales anteriores verificadas en #170: barrios, distritos y
  paradas EMT, formatos/campos/TLS y parsers ya contrastados. No valida callejero
  ni AEMET; no fabricar un dataset nuevo para aparentar una fuente verificada.

## Incremento que puede empezar sin los contratos de incidentes

[Spec y plan 012](spec.md): proceso Spring Boot, PostgreSQL propio, health,
configuración, métricas/logs, Docker/CI y contrato vacío. Falta su revisión y
aprobación explícita, no el cierre de todos los acuerdos siguientes. No invoca
P2 ni cambia foto/distrito/UUID. No se crea código antes de esa aprobación.

## Qué pedir hoy a Fernando

1. **Aprobar spec/plan 012 para iniciar la base independiente.** No necesita
   nueva tecnología ni la PR 2 de reportes. Revisar con Nacho configuración/CI
   y con José coexistencia Compose. Es el único permiso de proceso de esta base.
2. **Cerrar formalmente ADR-0029 con las respuestas ya recibidas** y confirmar
   calendario/contrato de la PR 2 de incidents/018. P5 no puede sustituir esa
   aceptación ni implementar las fachadas ajenas.
3. **Acordar con P5/Nacho la identidad durable de solicitud/resultado y el
   contexto operativo tras unir/separar**: conservar fotos F-A/F-B originales,
   referencia explícita del detalle y nueva operativa al separar. No colapsar
   identidad histórica usando idOf(uuid absorbida), ni inventar un reportUuid.
   Es bloqueo del cableado de resolución/migración, no del proceso base.
4. **Aprobar el contrato público paginado para retrospectiva**: identidad original,
   punto/fecha, referencia y progreso reanudable. Precisar cobertura de legacy;
   nunca leer repositorios P2 ni llamar a una fachada desde P5 si la regla
   vigente solo permite eventos. Puede posponerse respecto a nuevas altas.

La firma de RF04/ADR-0030 no impide crear el servicio ni importar fuentes
urbanas ya conocidas: se retoma después, con su fuente municipal verificada.

## Otros acuerdos, con dueño y efecto

| Decisión | Estado | Responsable | Bloquea |
|---|---|---|---|
| Una implementación geo para monolito y servicio | Q-3 de DD-002 abierta; módulo Java mínimo es propuesta | Nacho/Juanjo | Extraer resolver/compilar geometría, no base ni validación de fuentes |
| Copia mínima de distritos, 0/1/N, versión y sincronización | Fachada actual conserva ADR-0015; #374/#375 no definen el despliegue externo | Nacho/Javi/Juanjo | Retirar catálogos locales/activar consumidores, no base |
| eventId persistido una vez, recibos/huella, reenvío y retención | Sobre/cliente existen; contrato de contexto específico no aprobado | Fernando/Nacho/Juanjo | Receptor/emisor de contexto y corte; no duplicar cliente común |
| Fotos degradadas inmutables o revisión posterior separada | Q-7 sin cierre | Javi/Fernando/Juanjo | Completar una foto aceptada, no preservar las actuales |
| AEMET observada, no predicción | ADR-0017 proposed, no aceptado | Juanjo y revisores | Implementar el producto meteorológico elegido |
| Producto/estación, campos, fechas/unidades, cobertura/licencia/cuota reales | Sin muestra autenticada | Juanjo con clave privada | Parser/fixtures reales/elegibilidad/cadencia/retención |
| Presupuesto total de refresco/429 y uso del patrón Resilience4j | Patrón aceptado; parámetros del proveedor pendientes | Nacho/Juanjo | Activación con proveedor, no base/operación |

## Orden de entrega y medición

1. Aprobar 012 e implementar/verificar base desplegable independiente.
2. Verificar muestra AEMET y resolver empaquetado geo; aprobar incremento de
   importación urbana, normalización, persistencia y refresco con fallos/rollback.
3. Aprobar ADR-0017 y spec de producto meteorológico, con evidencia saneada y
   límites configurables justificables; probar proveedor caído/429/datos ausentes.
4. Aprobar cableado de contexto, foto y proyección/backfill; integrar con cliente
   durable existente y permisos del monolito. Probar altas con servicio caído.
5. Antes del cierre funcional del **6 de enero**, validar C4/OpenAPI/env/Compose,
   recuperación y los criterios pendientes de #243. No dar F4 por terminado al
   crear un contenedor o consumir una fixture.
6. **7–8 de enero:** medición/despliegue; **9:** margen, según acuerdo del equipo.
   #389 mide arquitectura final con todos los servicios activos, datos/versiones
   declarados y outbox a cero antes de repetir. Exp2 sigue en v0.2.0 y no incluye
   el coste de F4. Los readiness/health del proveedor no deben fingir outbox vacía.

Los tiempos son el objetivo de entrega acordado, no permiso para omitir revisión
ni evidencia. Solicitar revisión en el día; no hacer merge de otras PR por esta
planificación. El microservicio requiere spec/plan aprobados en cada incremento.
