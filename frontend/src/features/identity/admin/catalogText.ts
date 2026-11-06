import type { CatalogKind } from './adminApi'

// Los textos que cambian entre departamentos (masculino) y categorías (femenino)
export const catalogText: Record<CatalogKind, {
  active: string; inactive: string; created: string; updated: string; deactivated: string; activated: string
}> = {
  departments: { active: 'Activo', inactive: 'Inactivo', created: 'creado', updated: 'guardado', deactivated: 'dado de baja', activated: 'reactivado' },
  categories: { active: 'Activa', inactive: 'Inactiva', created: 'creada', updated: 'guardada', deactivated: 'dada de baja', activated: 'reactivada' },
}
