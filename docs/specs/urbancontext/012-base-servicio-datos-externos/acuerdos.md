# Acuerdos y dependencias de F4 · corte del 27/12/2026

Refs #243, #197 y #389. Separa arquitectura aceptada, contratos de integración
pendientes y validación externa. RF04/#335 se atiende después del servicio
obligatorio, sin cerrar D-05 ni declararlo implementado.

## Disponible: no volver a considerarlo bloqueo

- ADR-0022/0023/0024/0025/0027 aceptados: servicio/BD propios, HTTP durable,
  RS256, resiliencia y observabilidad; #359/#360/#363 integradas.
- Receptor audit/audit-db y emisor genérico #387 integrados. Se parte de ese
  patrón de arranque/logs; P5 no duplica el emisor ni modifica el servicio ajeno.
- #371 aprobada por Nacho, Javi y Fernando; fusionada con autorización del
  responsable el 26/12. UUID local nullable y auditoría de activo disponibles.
- #361/#362 integradas; detalle y permisos no son implementación pendiente.
- #197: José confirmó decisión 4 (URLs/referencia operativa y lifecycle) y Javi
  decisión 6 (unión desde search), y Fernando aceptó ambas respuestas. Incluye
  `reportsOf(incidentId)` para avisos por reporte. No volver a pedir ese visto
  bueno. **ADR-0029 aceptado en #392**; #353 integra el modelo inicial de
  reportes, no la unión/separación de la siguiente entrega.
- Fuentes municipales anteriores verificadas en #170: barrios, distritos y
  paradas EMT, formatos/campos/TLS y parsers ya contrastados. No valida callejero
  ni AEMET; no fabricar un dataset nuevo para aparentar una fuente verificada.

## Incremento que puede empezar sin los contratos de incidentes

[Spec y plan 012](spec.md): proceso Spring Boot, PostgreSQL propio, health,
configuración, métricas/logs, Docker/CI y contrato vacío. Fernando y José
aprobaron expresamente spec y plan en #391 el 26/12; se implementa sobre
develop 0a393cb9; código ya integrado en #391. No invoca P2 ni cambia foto/distrito/UUID.

## Qué pedir hoy a Fernando

1. **Resuelto:** aprobación de 012 y aceptación formal de ADR-0029.
2. **Confirmado por Fernando:** PR 2 de incidents/018 prevista en revisión el
   30; no se toma esa previsión como contrato/evento ya implementado.
3. **Propuesta de Fernando compatible con P5:** conservar foto por id original
   de reporte; detalle unido usa superviviente; separado usa foto del reporte
   separado con IncidentReportSplit. Fernando confirmó referencia persistida tras split aunque falte la foto,
   ausencia sin herencia y conservación histórica; Javier está conforme. Se desarrolla en [014](../014-entrega-contexto/spec.md).
4. **Retrospectiva aplazada:** P5 acepta la propuesta para despliegue con datos
   nuevos y registra D-UC5 abierta; no se eliminan fotos existentes ni se
   inventan fotos antiguas. No se pide una fachada de backfill para esta entrega.
5. **Nuevo acuerdo concreto con Nacho/Fernando:** el cliente común no devuelve
   el cuerpo de resolución. Fernando aprueba un método nuevo sin cambiar deliver; falta conformidad de
   Nacho. No se implementa un cliente paralelo ni se modifica auditoría.

## Dos specs siguientes, sin fragmentación adicional

- [013 · Fuentes y refresco](../013-fuentes-y-refresco/spec.md): extracción,
  normalización, persistencia, AEMET, refresco, idempotencia y resiliencia.
- [014 · Entrega e identidad](../014-entrega-contexto/spec.md): recibos/foto,
  integración durable, seguridad y distritos. Sin relleno retrospectivo.

Ambas siguen borradores. Se presenta un plan propuesto de 013 junto a su
política concreta por petición expresa, pendiente de aprobación; no habilita
build mientras falte revisión. 014 espera el contrato común restante. Las muestras AEMET reales ya están
contrastadas en 013, con ruta pública y descarga 17:08 UTC confirmadas; no se
vuelven a pedir esos datos. La clave permanece privada.

La firma de RF04/ADR-0030 no impide crear el servicio ni importar fuentes
urbanas ya conocidas: se retoma después, con su fuente municipal verificada.

## Otros acuerdos, con dueño y efecto

| Decisión | Estado | Responsable | Bloquea |
|---|---|---|---|
| Una implementación geo para monolito y servicio | Q-3 de DD-002 abierta; módulo Java mínimo es propuesta | Nacho/Juanjo | Extraer resolver/compilar geometría, no base ni validación de fuentes |
| Copia mínima de distritos, 0/1/N, versión y sincronización | Javier confirma evento incidentId/districtIds completo/occurredAt; copia externa aún por cerrar | Nacho/Javi/Juanjo | Retirar catálogos locales/activar consumidores, no base |
| eventId persistido una vez, recibos/huella, reenvío y retención | Sobre/cliente existen; contrato de contexto específico no aprobado | Fernando/Nacho/Juanjo | Receptor/emisor de contexto y corte; no duplicar cliente común |
| Fotos degradadas | Resuelto: sin cambios esta entrega; D-UC6 | Fernando/Juanjo | Revisión posterior aplazada, no conservar fotos ni resolver referencias tardías |
| AEMET observada, no predicción | ADR-0017 proposed, no aceptado | Juanjo y revisores | Implementar el producto meteorológico elegido |
| Producto/estación, campos, fechas/unidades, cobertura/licencia/cuota reales | Muestras 6175X y metadatos contrastados en 013; ausencia 6172X comunicada. Límites configurables delegados por Fernando: propuesta 6 h/25 km/1 h/7 d en ADR-0017 y 013; cuota contractual no acreditada | Juanjo y revisores | Parser/fixtures reales/elegibilidad/cadencia/retención |
| Presupuesto total de refresco/429 y uso del patrón Resilience4j | Patrón aceptado; presupuesto local propuesto 6 HTTP/h por clave, no cuota del proveedor | Nacho/Juanjo | Activación con proveedor, no base/operación |

## Orden de entrega y medición

1. Base 012 implementada e integrada (#391); no es un bloqueo pendiente.
2. Verificar muestra AEMET y resolver empaquetado geo; aprobar incremento de
   importación urbana, normalización, persistencia y refresco con fallos/rollback.
3. Aprobar ADR-0017 y spec de producto meteorológico, con evidencia saneada y
   límites configurables justificables; probar proveedor caído/429/datos ausentes.
4. Aprobar 014 (contexto, foto y proyección, sin backfill); integrar con cliente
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
