# Plan · 011 · Acceso por asignación

Spec: [spec.md](spec.md)

Preparación de #192. El primer paso resuelve dependencias. Los pasos de código son una propuesta condicionada a la matriz y a las fachadas acordadas. La spec tiene decisiones pendientes.

## Pasos

### 1. Acordar la matriz y los contratos (30–45 min)

- Ficheros: Esta spec, los contratos públicos de identity y lifecycle y las specs de #235 y #225.
- Prueba y resultado esperado: Contrastar cada fila de la matriz (rol, pertenencia, asignación y acción) con P1/P3. Identificar consultas y consumidores de P4, y el momento en que surte efecto una reasignación.
- Verificar: Revisar #235, #225 y #181 en GitHub y contrastar las dependencias con ADR-0003. Registrar el acuerdo y presentar spec y plan para aprobación.
- [ ] Hecho

### 2. Proteger la consulta directa (30–60 min)

- Ficheros: IncidentService.java y sus consumidores de detalle. Mantener los usos internos de findById que no representan una petición del usuario.
- Prueba y resultado esperado: CA1, CA3 y CA4. Dos técnicos, departamentos distintos, acceso tras reasignación y permisos existentes del ciudadano y administrador.
- Verificar: `./mvnw "-Dtest=IncidentServiceTest,IncidentApiIntegrationTest" test`
- [ ] Hecho

### 3. Aplicar el ámbito a evidencias y comentarios (30–60 min)

- Ficheros: AttachmentService.java, CommentService.java y sus pruebas de servicio/web.
- Prueba y resultado esperado: CA2 y CA4. Acceso por URL de contenido, escritura denegada sin cambios y descarga con el mismo 404 que para un recurso inexistente.
- Verificar: `./mvnw "-Dtest=AttachmentServiceTest,AttachmentControllerTest,CommentControllerTest" test`
- [ ] Hecho

### 4. Verificar el contrato consumidor y la modularidad (30–60 min)

- Ficheros: Fachada pública acordada en incidents y sus pruebas. Coordinar la consulta geográfica con #181.
- Prueba y resultado esperado: CA5. Con datos mixtos, el ámbito se aplica antes del límite. P2 entrega evidencia del contrato y P4 verifica el endpoint en su propia rama.
- Verificar: `./mvnw "-Dtest=ModularityTests,IncidentApiIntegrationTest" test` y la prueba nueva del contrato.
- [ ] Hecho

## Verificación final

- [ ] Ejecutar `./mvnw -B verify`. Adjuntar la evidencia CA1–CA5 indicando la parte de #181 que corresponde a P4.
- [ ] Regenerar OpenAPI si cambia el contrato observable. Actualizar D-22 y el changelog según el alcance realmente integrado.
- [ ] Revisar dependencias de módulos y actualizar el modelo o el ADR si cambia la arquitectura.

## ¿Qué haría fallar esto?

- Dar acceso con pertenencias vacías o antiguas se detecta con los casos sin departamento y con reasignación.
- Un filtrado en memoria posterior al límite oculta resultados propios y puede revelar la existencia de otros mediante truncated.

## Riesgos y notas

Registrar aquí comandos ejecutados, resultados y criterios pendientes al implementar.
