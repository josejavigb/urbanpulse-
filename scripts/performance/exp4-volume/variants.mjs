// Parámetros de las variantes del experimento 4 (volumen). Módulo puro: lo importan k6 y Node. Las cajas del mapa y los
// filtros de la bandeja son los de C1 y C2 de scripts/volume-data/lib/queries.mjs, para que k6 mida de punta a punta lo
// mismo que explain.mjs analiza en PostgreSQL.

/** Cajas del mapa: la del centro es lo que ve un móvil con el mapa ampliado; la otra cubre todos los distritos generados. */
export const CENTER_BOX = Object.freeze({ minLatitude: 36.7113, maxLatitude: 36.7313, minLongitude: -4.4344, maxLongitude: -4.4084 });
export const CITY_BOX = Object.freeze({ minLatitude: 36.6, maxLatitude: 36.8, minLongitude: -4.6, maxLongitude: -4.3 });
export const MAP_LIMIT = 500;

/** Días de la ventana de la bandeja filtrada (C1) y prioridad de ese filtro. */
export const WINDOW_DAYS = 30;
export const FILTER_PRIORITY = 'HIGH';

/** Suma días a una fecha AAAA-MM-DD (UTC) y la devuelve así. */
export function addDays(date, days) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date ?? '')) throw new Error(`Fecha no válida: ${date}`);
  return new Date(Date.parse(`${date}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);
}

/** Los parámetros de la bandeja del personal de cada variante de C1. */
export function inboxParams(operation, { categoryId, referenceDate, departmentId, pageToken } = {}) {
  switch (operation) {
    case 'inbox_default':
      return {};
    case 'inbox_filtered':
      if (!categoryId) throw new Error('inbox_filtered necesita CATEGORY_ID');
      return { categoryId, priority: FILTER_PRIORITY, createdFrom: addDays(referenceDate, -WINDOW_DAYS), createdTo: referenceDate };
    case 'inbox_cursor':
      if (!pageToken) throw new Error('inbox_cursor necesita el pageToken de la primera página');
      return { pageToken };
    case 'inbox_department':
      if (!departmentId) throw new Error('inbox_department necesita DEPARTMENT_ID');
      return { departmentId };
    default:
      throw new Error(`Variante de la bandeja desconocida: ${operation}`);
  }
}

/** Los filtros de C4 de un ciudadano: el estado y la categoría de una de sus incidencias, para que el filtro devuelva filas. */
export function mineFilters(firstPage) {
  const item = firstPage?.items?.[0];
  if (!item) throw new Error('El ciudadano no tiene incidencias: no hay filtros de C4');
  return { status: item.status, categoryId: item.categoryId };
}

/**
 * Tamaños de página con los que se busca el cursor de la página profunda (C4), de mayor a menor, y hasta cuántas filas se
 * baja. Con muchas incidencias por ciudadano (1.000.000) sirve el primero; con pocas (1.000) hace falta uno pequeño.
 */
export const DEEP_PAGE_SIZES = Object.freeze([100, 20, 5, 1]);
export const DEEP_MAX_ROWS = 1000;

/** Cuántas páginas de ese tamaño hay que recorrer como mucho para llegar a DEEP_MAX_ROWS filas. */
export const deepPages = pageSize => Math.ceil(DEEP_MAX_ROWS / pageSize);

export const SORTS = Object.freeze({ desc: 'createdAtDesc', asc: 'createdAtAsc' });

/** Los parámetros de mis incidencias de cada variante de C4. */
export function mineParams(operation, { filters, deepToken } = {}) {
  switch (operation) {
    case 'mine_filtered_desc':
      return Object.assign({ sort: SORTS.desc }, filters);
    case 'mine_filtered_asc':
      return Object.assign({ sort: SORTS.asc }, filters);
    case 'mine_deep':
      if (!deepToken) throw new Error('mine_deep necesita un pageToken de página profunda');
      return { sort: SORTS.desc, pageToken: deepToken };
    default:
      throw new Error(`Variante de mis incidencias desconocida: ${operation}`);
  }
}
