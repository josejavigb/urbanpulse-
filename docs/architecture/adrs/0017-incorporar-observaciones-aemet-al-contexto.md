---
status: proposed
date: 2026-12-02
---

# Incorporar observaciones AEMET al contexto conservando su procedencia temporal

## Contexto

[DD-002](../../design-docs/DD-002-servicio-datos-externos.md) propone incorporar meteorología AEMET al contexto de las incidencias de Málaga (RF23), sin bloquear el alta (RF26). Una predicción, una observación pasada y el tiempo consultado hoy no significan lo mismo. La ausencia de información tampoco significa precipitación o temperatura cero.

Este ADR desarrolla esa elección de fuente y semántica. Sigue **proposed**: no implementa ni sustituye ADR vigentes. La extracción del servicio, su BD en contenedor propio, UUID y comunicación durable pertenecen a los ADR comunes coordinados en [#233](https://github.com/josejavigb/urbanpulse-/issues/233) y la validación registrada en [#272](https://github.com/josejavigb/urbanpulse-/pull/272). Las preguntas de detalle de DD-002 siguen abiertas.

Objetivos verificables: cero llamadas al proveedor en la petición de alta; cero observaciones futuras presentadas como contexto pasado; ausencia y procedencia preservadas al leer o repetir una resolución. No se afirma un SLO de producción ni cobertura meteorológica medida.

## Opciones consideradas

1. **Observaciones de estaciones AEMET elegibles para el lugar e instante del reporte.** Tienen procedencia temporal comprobable; cobertura, retraso y representatividad limitados.
2. **Predicción AEMET por municipio.** Describe lo previsto para un periodo y puede servir para otras funciones, pero no acredita lo observado cuando se reportó.
3. **Consultar el último dato disponible al abrir el detalle.** Simplifica el almacenamiento histórico, pero cambia el contexto con cada consulta y vincula la lectura al proveedor.

## Decisión

Proponer la opción 1, con estas reglas:

- Refrescar un conjunto configurable de estaciones verificadas en segundo plano. Resolver sobre datos ya importados, sin una descarga por incidencia ni al abrir el detalle.
- Elegir la estación más cercana entre las que tengan observación válida para el punto e instante originales, con límites explícitos de edad y distancia acordados en la futura spec. Reutilizar la geometría compartida; no decidir aquí su empaquetado (Q-3).
- Validar instante/zona horaria, unidades e intervalo de cada variable con metadatos oficiales. Un dato o agregado posterior al reporte no se presenta como observación anterior. No inferir causalidad en el punto de la incidencia.
- Guardar en la foto los valores utilizados, fuente/estación, instante o intervalo observado, distancia, unidades y versión; distinguir observación de descarga/vigencia. Si no hay observación elegible, conservar su ausencia y motivo, sin sustituirla por cero o tiempo actual.
- Una caída de AEMET no elimina territorio/activos válidos ni bloquea el alta. Conservar el último dato válido solo cuando siga siendo elegible; fuera de sus límites, declarar ausencia. El detalle lee la foto local y no reescribe sus valores al refrescar las fuentes.
- Mantener la respuesta estable al repetir la misma resolución según el contrato durable común. Una unión de reportes no autoriza sobrescribir fotos ni elegir una referencia común sin resolver Q-1. Completar posteriormente una foto degradada requiere la decisión Q-7.
- API key solo en entorno; TLS verificado, destinos restringidos y sin claves ni coordenadas en logs. No añadir autenticación, librerías ni recolectores propios en este ADR.

**Antes de implementar:** Q-4 debe concretar estaciones/producto/campos, cadencia y cuota reales, límites de elegibilidad y retención con evidencia. La foto conserva los valores usados aunque se purguen observaciones crudas conforme a esa política. Este ADR no fija una cuota, frecuencia o retención numéricas ni cierra Q-6 sobre recibos.

## Consecuencias

- (+) Contexto reproducible, ausencias interpretables y consultas independientes de una caída del proveedor.
- (+) Las descargas dependen del refresco y las estaciones configuradas, no del número de incidencias.
- (−) Una estación no garantiza el tiempo exacto en cada calle; puede no existir dato histórico elegible.
- (−) Hay que verificar metadatos, cuota, cobertura y retención antes de ponerlo en servicio.
- Revisar si aparece una observación posterior al reporte, una sustitución de ausencia por cero, cambio de foto por refresco o dependencia del alta respecto a AEMET. Son incumplimientos del diseño, no motivos para rebajar los checks.

## Verificación

Pruebas **previstas**, no ejecutadas de una integración AEMET existente:

- Reloj/fixtures: estación próxima sin dato válido y otra elegible; observación futura, agregados posteriores, unidades incompatibles, caducidad y ausencia. Resultado esperado: ninguna observación temporalmente inválida aceptada ni valor cero inventado.
- Fallo inyectado del proveedor con diez altas válidas: diez respuestas 201 y cero llamadas AEMET desde esas peticiones; los componentes urbanos útiles permanecen disponibles. El entorno de implementación debe declarar catálogo/datos iniciales y autenticación.
- Leer la foto antes/después de refrescar o purgar observaciones y repetir el evento: mismos valores/procedencia; cualquier dato ausente continúa explícito. No demuestra exactamente una vez ni resuelve la normalización pendiente.
- Validación externa con clave del equipo: estación, producto, metadatos, frecuencia y cuota reales. Registrar evidencia sin secretos; CI usa fixtures y no acredita esa comprobación.

El C4 conserva la fuente existente como **Futuro**, ahora identificada como AEMET OpenData. La nueva topología se modelará con el ADR común, sin presentar el microservicio como implantado.
