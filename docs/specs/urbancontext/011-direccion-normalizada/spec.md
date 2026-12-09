---
estado: borrador
modulo: urbancontext
rf: [RF04, RF26]
autor: Juanjo
fecha: 2026-12-09
---

# 011 · Dirección normalizada desde el callejero municipal

Issue #335 · F4/DD-002 · Relacionada con #243 y la aclaración de alcance #337. Esta propuesta documental está autorizada por Juanjo; no es una implementación ni da por aprobados los contratos compartidos.

## Objetivo

Completar RF04 con una dirección obtenida de datos municipales de Málaga y su distancia al punto reportado. Preservar el alta independiente del proveedor y distinguir una coincidencia aproximada de una dirección postal exacta. La dirección no se solicita a un geocodificador externo ni se inventa si no hay evidencia suficiente.

## Alcance

- Dentro de F4: importar una capa municipal verificada de portales o vías/tramos, resolver contra una copia local y conservar fuente, identificador, distancia y vigencia. Actualizar el detalle y el histórico mediante los contratos públicos que se acuerden.
- Resolver para el punto y fecha del reporte, sin cambiar sus coordenadas originales. Las uniones de reportes no autorizan sobrescribir las direcciones originales.
- Incluir las incidencias anteriores mediante el relleno de V1-15, con marca explícita de resolución retrospectiva cuando proceda.
- Fuera: Nominatim/Google u otro geocodificador externo, red en la petición de alta/detalle, escritura de P5 en entidades/repositorios de incidents, índices/PostGIS/caché anticipados y código antes de resolver dependencias y aprobar spec/plan.

## Criterios de aceptación propuestos

1. Dada una incidencia con coordenadas válidas y una copia municipal utilizable, el enriquecimiento produce la dirección sustentada por el registro seleccionado y la distancia en metros; su detalle la presenta solo a quien tenga acceso. Número solo si la fuente lo aporta; si solo hay vía/tramo, se identifica como tal.
2. Sin candidato dentro del umbral acordado, se conserva ausencia explícita, sin fabricar nombre/número ni usar un centro de distrito como dirección. El umbral y su justificación siguen abiertos (Q-2).
3. Caída del callejero o del servicio: el alta sigue devolviendo 201 y no espera al proveedor; se conserva contexto pendiente/degradado según el contrato de F4 y se puede completar tras la recuperación sin duplicar la foto ni alterar el punto original.
4. Dos candidatos a igual distancia se resuelven según una regla explícita, determinista y revisada; no se atribuye precisión postal a una elección arbitraria (Q-2).
5. Se conserva fuente/identificador, versión o fecha de ingesta conocida, distancia y calidad de la resolución. Una fecha municipal de observación ausente no se sustituye por la fecha de descarga.
6. La dirección llega a incidents/detalle mediante una API/evento público aprobado con Fernando. Repetir la misma resolución es idempotente y no permite modificar el reporte equivocado ni perder fotos previas al unir reportes (Q-3).
7. El relleno de incidencias anteriores usa paginación y lotes públicos acotados, sin acceso a tablas ajenas. Distingue enriquecimiento retrospectivo de una observación histórica y se puede reanudar (Q-4).
8. La verificación manual con datos municipales reales registra URL, formato/CRS, campos, licencia/fechas disponibles, caso positivo y sin candidato; no se presenta una fixture sintética como dato del portal.
9. D-05 se cierra con la implementación y la revisión de Fernando, no por publicar este borrador. N1 de DD-002 distingue normalización local municipal de un geocodificador externo.

## Contrato y preguntas abiertas

No se añade todavía un endpoint, campo de evento ni escritura en Incident. `normalizedAddress` pertenece a incidents; su existencia no autoriza a P5 a rellenarlo directamente.

- **Q-1 · Fuente (Juanjo, con evidencia municipal):** capa de portales o de vías/tramos, URL real, campos de identificador/nombre/número, geometrías, CRS, cobertura, licencia y fecha. No están verificados aquí; no se propone una URL ni campos supuestos. La comprobación de barrios/paradas anterior no valida esta capa nueva.
- **Q-2 · Resolución/precisión (Juanjo/equipo, geometría con Nacho):** según la geometría verificada, cálculo de proximidad con una sola implementación compartida, umbral, desempate y representación de vía/tramo frente a portal. Haversine entre puntos no acredita por sí solo la distancia a una línea. No se decide aquí un nuevo empaquetado geográfico ni una precisión numérica arbitraria.
- **Q-3 · Entrega y privacidad (Fernando/Juanjo, con DD-001/DD-004):** dirección en la foto de contexto, proyección en `normalizedAddress`, o ambas; identidad de reporte/foto y semántica de actualización, permisos, versionado/idempotencia y exposición de distancia/procedencia. Debe permitir la lectura de RF04 sin que P5 escriba en repositorios de P2. El cambio público requiere revisión de Fernando.
- **Q-4 · Relleno y copia local (Fernando/Nacho/Juanjo):** fachada paginada, estado/reanudación, foto retrospectiva y relación con Q-2/Q-5 de DD-002. No basta reutilizar un listado sin confirmar que aporta coordenadas, instante e identidad necesarios.
- **Q-5 · Refresco (Juanjo/Nacho):** descarga inicial, refresco manual/poco frecuente y política de caducidad; confirmar el comentario del profesor registrado en DD-002. No se fija una descarga por incidencia ni una cadencia sin evidencia.
- **Q-6 · Consumidores (Javier/Juanjo):** el contexto actual es exclusivo OPERATOR, mientras RF04 usa el campo de incidents. Acordar qué roles ven dirección/distancia/procedencia en detalle/mapa sin ampliar permisos de contexto por accidente. Mantener el contrato RF08 salvo cambio explícitamente aprobado.

## Orden de trabajo cuando se desbloquee

1. Validar la capa y resolver Q-1/Q-2 con muestras oficiales, sin importar aún en producción.
2. Acordar Q-3/Q-4/Q-6 con Fernando, Nacho y Javier; cerrar ADR compartidos necesarios de F4 y la revisión parcial de ADR-0015.
3. Aprobar esta spec y su plan, declarando cada cambio de módulo/contrato y las verificaciones.
4. Implementar por pasos con tests y API pública, fixture saneada y prueba de recuperación/retrospectiva.
5. Validar la fuente real, actualizar D-05 y cerrar #335 solo tras integración y revisión.

## Pruebas necesarias (todavía no ejecutadas)

- Unitarias: cálculo para la geometría elegida, borde de umbral, empate, dato inválido/CRS no admitido, ausencia y procedencia sin fechas inventadas.
- Parser/contrato con fixtures oficiales saneadas: campos ausentes, variantes geométricas y respuesta inválida, conservando la última copia utilizable.
- Integración con PostgreSQL 16/Testcontainers: importación atómica, resolución, idempotencia, recuperación tras fallo y relleno paginado reanudable.
- Contrato de módulo/evento y HTTP: permisos del detalle, casos permitido/denegado, alta no bloqueada y OpenAPI regenerado si cambia. Mantener ModularityTests.
- Regresión: dos reportes unidos con puntos/horas distintos conservan sus direcciones/fotos y la referencia común acordada. No seleccionar una dirección por UUID operativo sin ese acuerdo.
- Manual: muestras reales del portal, dentro/fuera de cobertura, precisión representada de forma honesta y revisión de Fernando sobre D-05.

## Dependencias y estado

#337 aclara el reparto de RF04 para la entrega final; no añade el contrato ni el parser. #243 sigue condicionado a las decisiones de F4. #324 ya está integrada, pero ADR-0017 sigue proposed y las preguntas compartidas de DD-002 no quedan resueltas por esa aceptación. Este borrador no cierra ninguna de ellas ni autoriza implementar el servicio.

No se ha descargado/verificado la nueva capa, elegido umbral, añadido código, dependencia, esquema, migración ni optimización. Tampoco se cambia un ADR aceptado. El plan de implementación se preparará después de la revisión del contrato.
