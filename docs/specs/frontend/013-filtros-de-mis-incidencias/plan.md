# Plan · 013 · Filtros de la bandeja ciudadana

Spec: [spec.md](spec.md)

Fernando aprobó este plan para la pantalla de #193 el 30 de noviembre de 2026. Usar el contrato de incidents/012, datos controlados en los tests y la API del proyecto en la pantalla.

## Pasos

### 1. Construir la petición y reiniciar la página (20–45 min)

- Ficheros: frontend/src/features/incidents/list/myIncidentsApi.ts y sus pruebas.
- Prueba y resultado esperado: CA1–CA3. Serializar solo filtros activos, mantener reporter=me y descartar el cursor al cambiar criterios.
- Verificar: Desde frontend: `npm test -- src/features/incidents/list`
- [ ] Hecho

### 2. Integrar los controles y los estados (30–60 min)

- Ficheros: MyIncidentsPage.tsx, MyIncidentsPage.test.tsx, list.css y useCursorList.ts solo si necesita cambios.
- Prueba y resultado esperado: CA2–CA4. Intercalar respuesta lenta de la búsqueda anterior y respuesta actual. Distinguir vacío inicial, sin coincidencias y error con reintento.
- Verificar: Desde frontend: `npm test -- src/features/incidents/list src/features/incidents/detail/useCursorList.test.ts`
- [ ] Hecho

### 3. Revisar el recorrido completo (20–45 min)

- Ficheros: Pantalla /incidents, sus tests y este plan.
- Prueba y resultado esperado: CA3 y CA5. Con una cuenta de prueba, cambiar el orden, cargar otra página, limpiar filtros y abrir un reporte propio. Comprobar teclado, vista estrecha y temas claro y oscuro.
- Verificar: Desde frontend: `npm test`, `npm run lint` y `npm run build`. Registrar tamaños de pantalla y resultado.
- [ ] Hecho

## Verificación final

- [ ] Registrar evidencia por CA1–CA5 y verificar frontend/005 con el backend actualizado.
- [ ] Ejecutar `./mvnw -B verify` desde la raíz y comprobar CI. Revisar OpenAPI/tipos y actualizar changelog.
- [ ] Usar `Closes #193` solo cuando API y pantalla cumplan el flujo completo.

## ¿Qué haría fallar esto?

- Una petición atrasada puede mezclar reportes de dos filtros. La prueba de respuestas en orden inverso debe detectarlo.
- Un vacío tras aplicar un filtro puede confundirse con la primera visita. Verificar que la acción principal permite limpiar filtros.

## Riesgos y notas

Registrar aquí comandos ejecutados, resultados y criterios pendientes al implementar.
