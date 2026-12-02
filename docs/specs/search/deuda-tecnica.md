# Deuda técnica · search

| ID | Decisión | Por qué | Riesgo si no se revisa | Revisar cuando | Se resuelve con | Origen (spec) | Estado |
|---|---|---|---|---|---|---|---|
| D-S1 | RF08 usa 500 puntos por defecto, máximo 1000 y 0,5° por eje | Presupuesto inicial acordado para una consulta urbana acotada; no hay benchmark todavía | Coste SQL o representación inadecuados aunque la respuesta esté limitada | Kit/métricas de Fernando, datos de José y pruebas de la pantalla disponibles | Experimentos de capacidad y revisión coordinada del contrato si los datos lo justifican | search/008, ADR-0016 | Abierta |
| D-S2 | El mapa RF08 no admite `TECHNICIAN` (403) | Aún no existe el departamento del técnico, así que no se puede acotar a lo suyo; devolver todo filtraría incidencias de otros ámbitos | Los técnicos no pueden usar el mapa | Se integren #192 y #225 | Volver a admitir `TECHNICIAN` aplicando su ámbito antes de `limit` y `truncated`, con pruebas de dos técnicos de ámbitos distintos | search/008, revisión de #181 | Abierta |
