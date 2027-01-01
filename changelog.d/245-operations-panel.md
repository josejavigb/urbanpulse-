### Added

- Pantalla del panel de operación (spec `frontend/021`, issue #245, DD-006): `/panel` para `OPERATOR`, `TECHNICIAN` y `ADMIN`, y primera pantalla del operador y del técnico. Periodos rápidos de 1 día a 1 año o fechas a mano y filtros en la URL con los nombres de la API. Totales, barras por estado, prioridad, categoría y distrito, tiempo de resolución, evolución semanal con su tabla, "Datos actualizados" y "Actualizar". El mapa va dentro, con los mismos filtros y la lista de lo que se ve, y comparte componente con `/map`; en el móvil, pestañas "Indicadores" y "Mapa y lista". La bandeja completa, a un enlace con los mismos filtros.

### Changed

- El `TECHNICIAN` vuelve a tener el mapa (`/map` y "Mapa" en la navegación, spec `frontend/021`): `search` ya lo acota a su ámbito (D-S2 cerrada con la spec `incidents/011`).
