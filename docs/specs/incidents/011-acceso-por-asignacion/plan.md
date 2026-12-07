# Plan · 011 · Acceso por asignación

Spec: [spec.md](spec.md)

Preparación de #192. El primer paso resuelve dependencias. Los pasos de código son una propuesta condicionada a la matriz y a las fachadas acordadas. La spec tiene decisiones pendientes.

## Pasos

### 1. Acordar la matriz y los contratos (30–45 min)

- Ficheros: Esta spec, los contratos públicos de identity y lifecycle y las specs de #235 y #225.
- Prueba y resultado esperado: Contrastar cada fila de la matriz (rol, pertenencia, asignación y acción) con P1/P3. Identificar la entrega de #235 que expone las pertenencias y confirmar si #225 cubre el ámbito de la asignación activa o hace falta otra entrega de P3. Acordar cuándo surten efecto los cambios, cómo responder si el ámbito no se puede resolver y cómo combinar los permisos de varios roles.
- Verificar: Revisar #235, #225 y #181 en GitHub y contrastar las dependencias con ADR-0003. Registrar el acuerdo y presentar spec y plan para aprobación.
- [x] Hecho (matriz decidida por Fernando y contratos de P1 y P3 acordados en la #293; ver "Supuestos" de la spec)

Con el contrato acordado, los casos CA1–CA5 se prueban con las pertenencias reales de `identity` (#280, ya en develop) y con un doble de la interfaz de la asignación vigente, que define `incidents` e implementa `lifecycle` (José, #225). Los dobles se limitan a las pruebas y se registran como deuda hasta que llegue la implementación de `lifecycle`.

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

- Ficheros: Fachada pública acordada en incidents y sus pruebas. Confirmar con Juanjo si la ampliación se integra en `IncidentService.findForMap(IncidentMapCriteria)` o en un contrato público equivalente.
- Prueba y resultado esperado: CA5. P2 prueba la consulta de su fachada con `bbox`, filtros y ámbito aplicados antes de ordenar y limitar. Juanjo verifica la petición HTTP al mapa en el mapa integrado por #181. Casos separados:
  1. Más puntos ajenos que `limit` preceden en el orden al único punto visible que cumple el área y los filtros. Incluir un punto del mismo ámbito fuera del área y otro que no cumple los filtros. Devuelve solo la coincidencia con `truncated=false`.
  2. Más de `limit` puntos visibles cumplen los filtros. Devuelve los primeros `limit` y `truncated=true`.
  3. Todos los puntos que cumplen los filtros son ajenos. Devuelve una lista vacía y `truncated=false`.
  4. Dos técnicos de ámbitos distintos consultan la misma `bbox` y filtros. Cada uno recibe solo los puntos de su ámbito.
  5. Tras confirmar una reasignación entre ámbitos, ambos técnicos repiten la consulta con sus sesiones vigentes. El anterior pierde el punto y el nuevo lo recibe según la matriz acordada.
  6. Operador y administrador conservan la lectura del mapa prevista en la matriz acordada.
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
