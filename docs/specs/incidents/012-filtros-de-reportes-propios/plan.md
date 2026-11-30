# Plan · 012 · Filtrar y ordenar reportes propios

Spec: [spec.md](spec.md)

Propuesta para la parte de API de #193. Revisar conjuntamente los controles con frontend/013 antes del primer cambio de código.

## Pasos

### 1. Fijar el contrato HTTP (20–40 min)

- Ficheros: IncidentController.java e IncidentControllerTest.java.
- Prueba y resultado esperado: CA1 y CA5. Petición histórica y parámetros opcionales, dominio del estado, categoría positiva, sentido del orden y token mal formado.
- Verificar: `./mvnw "-Dtest=IncidentControllerTest" test`
- [ ] Hecho

### 2. Consultar los reportes propios con orden total (30–60 min)

- Ficheros: IncidentService.java, IncidentRepository.java e IncidentListIntegrationTest.java.
- Prueba y resultado esperado: CA2 y CA3. Insertar reportes de dos usuarios, estados y categorías distintos, fechas iguales. Recorrer con pageSize=1 en ambos sentidos. Comprobar IDs y última página.
- Verificar: `./mvnw "-Dtest=IncidentListIntegrationTest" test`
- [ ] Hecho

### 3. Preservar y validar los cursores (30–45 min)

- Ficheros: Paginación de incidents y sus tests. Mantener PageCursor de shared compatible con sus consumidores.
- Prueba y resultado esperado: CA1, CA3 y CA4. Cursor antiguo en la consulta por defecto, cursor incompatible al cambiar filtros u orden y propietario autenticado en cada página.
- Verificar: `./mvnw "-Dtest=IncidentListIntegrationTest,IncidentServiceTest" test`
- [ ] Hecho

### 4. Publicar el contrato para frontend (15–30 min)

- Ficheros: docs/api/openapi.json, esta spec, el changelog y el plan.
- Prueba y resultado esperado: Verificar que el diff del contrato solo amplía la consulta ciudadana. Ejecutar de nuevo el test de instantánea sin regenerarla.
- Verificar: `./mvnw "-Dtest=OpenApiContractTest" "-DupdateSnapshot=true" test` y `./mvnw "-Dtest=OpenApiContractTest" test`
- [ ] Hecho

## Verificación final

- [ ] Ejecutar `./mvnw -B verify` y registrar el resumen real.
- [ ] Mapear CA1–CA5 a clase y método ejecutados. Comprobar compatibilidad con frontend/005 y revisar el diff de OpenAPI.
- [ ] Usar `Refs #193` si la integración de pantalla aún está abierta.

## ¿Qué haría fallar esto?

- Si se filtra después de paginar, desaparecen coincidencias de páginas posteriores. Incluir expresamente esa distribución en el fixture.
- Si solo se invierte la fecha, el desempate por ID puede omitir filas. Cubrir ascendente y descendente con fechas idénticas.

## Riesgos y notas

Registrar aquí comandos ejecutados, resultados y criterios pendientes al implementar.
