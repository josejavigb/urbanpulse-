---
estado: borrador
modulo: urbancontext
rf: [RF04, RF26]
autor: Juanjo
fecha: 2026-12-09
---

# 011 · Dirección normalizada desde el callejero municipal

Issue #335 · F4/DD-002 · Relacionada con #243 y la aclaración de alcance #337. Spec en borrador, pendiente de fuente municipal y contratos compartidos.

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
- **Q-2 · Resolución/precisión (Juanjo/equipo, geometría con Nacho):** Nacho confirma en #339 que, para tramos, basta punto–segmento con proyección local en `shared.geo` (ADR-0006), sin librería nueva. La geometría real, umbral, desempate y representación de vía/tramo frente a portal siguen abiertos hasta Q-1. Haversine entre puntos no acredita distancia a una línea; no se decide un nuevo empaquetado geográfico.
- **Q-3 · Entrega y privacidad (Fernando/Juanjo, con DD-001/DD-004):** dirección en la foto de contexto, proyección en `normalizedAddress`, o ambas; identidad de reporte/foto y semántica de actualización, permisos, versionado/idempotencia y exposición de distancia/procedencia. Debe permitir la lectura de RF04 sin que P5 escriba en repositorios de P2. El cambio público requiere revisión de Fernando.
- **Q-4 · Relleno y copia local (Fernando/Nacho/Juanjo):** fachada paginada, estado/reanudación, foto retrospectiva y relación con Q-2/Q-5 de DD-002. No basta reutilizar un listado sin confirmar que aporta coordenadas, instante e identidad necesarios.
- **Q-5 · Refresco (Juanjo/Nacho):** confirmado por Nacho: manual o diario, como los catálogos actuales. Nunca una descarga por incidencia. La política de caducidad ante fallos se concretará con la fuente real.
- **Q-6 · Consumidores (Javier/Juanjo), acordada en #339:** el mapa muestra solo `normalizedAddress` tal como llega de incidents, nulo si falta, en la tarjeta del punto. El técnico lo verá solo en su ámbito cuando estén integradas ambas partes de #346/#192. La bandeja no muestra dirección. Distancia y procedencia permanecen en el contexto, solo OPERATOR; no se añaden a search. No hace falta cambiar RF08 ni search si incidents recibe la dirección por la API pública acordada con Fernando. Añadir procedencia al mapa exigiría otra spec y permiso.

## Orden de trabajo cuando se desbloquee

1. Validar la capa y resolver Q-1/Q-2 con muestras oficiales, sin importar aún en producción.
2. Acordar Q-3/Q-4/Q-6 con Fernando, Nacho y Javier; cerrar ADR compartidos necesarios de F4 y la revisión parcial de ADR-0015.
3. Aprobar esta spec y su plan, declarando cada cambio de módulo/contrato y las verificaciones.
4. Implementar por pasos con tests y API pública, fixture saneada y prueba de recuperación/retrospectiva.
5. Validar la fuente real, actualizar D-05 y cerrar #335 solo tras integración y revisión.

## Acuerdos y cuestiones pendientes

La dirección se escribirá por `reportId`, con el punto y fecha originales, mediante la API pública que defina Fernando en ADR-0030. La propuesta anterior por `incidentId` queda sustituida; la firma y la entrega idempotente siguen pendientes. El detalle conserva los permisos de incidents y no amplía RF24 ni RF08.

Para el relleno se propone usar las coordenadas conservadas desde `IncidentCreated`, con lotes y progreso reanudable. Falta verificar la cobertura histórica y el contrato de identidad original, sin leer repositorios ajenos.

La fuente municipal sigue sin validar (Q-1): hacen falta el recurso original, su ficha/URL, fecha, licencia y SHA-256, además de formato, CRS, geometrías, campos y cobertura. No se fijan umbral ni precisión antes de comprobarlos.

## Dependencias y estado

La distinción entre dirección por reporte y contexto operativo, la conservación de F-A/F-B y las dependencias de ADR-0029/ADR-0030 se detallan en [DD-002, §7.3](../../../design-docs/DD-002-servicio-datos-externos.md#reportes-dirección-e-identidad-histórica).

#337 aclara el reparto de RF04 para la entrega final; no añade el contrato ni el parser. ADR-0017 y ADR-0029 ya están accepted, y 013/#402 y014/#434 integrados: no se consideran bloqueos de RF04. Siguen pendientes su fuente propia Q-1, la resolución Q-2 y el contrato ADR-0030/Q-3. Este borrador no autoriza implementar esos contratos.

La validación Windows del01/01 acredita extracción de barrios/distritos/paradas y contexto territorial, no un callejero de direcciones. El [informe de evidencia](../015-validacion-integrada-automatica/evidencia-windows-20270101.md) distingue ambas cosas. No se infiere una dirección postal de un barrio/parada ni se cierra Q-1 sin ficha, licencia, campos, geometrías y hash del recurso correspondiente.

No se ha descargado/verificado la nueva capa, elegido umbral, añadido código, dependencia, esquema, migración ni optimización. Tampoco se cambia un ADR aceptado. El plan condicionado no autoriza comenzar código hasta aprobar esta spec, el plan y los contratos/ADR pendientes.
