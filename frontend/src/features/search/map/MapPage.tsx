import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Page } from '../../../app/Page'
import { Alert } from '../../../ui/Alert'
import { loadInboxCategories, loadInboxDepartments, loadInboxDistricts, type InboxFilters } from '../inbox/inboxApi'
import { describeFilters, filtersFromParams, filtersToParams, type FilterNames } from '../inbox/inboxQuery'
import '../inbox/inbox.css'
import { MapExplorer } from './MapExplorer'
import { selectedFromParams, viewFromParams, withViewAndSelection, type MapView } from './mapQuery'
import './map.css'

const EMPTY_NAMES: FilterNames = { categories: new Map(), districts: new Map(), departments: new Map() }

export function MapPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const queryKey = filtersToParams(filtersFromParams(searchParams)).toString()
  const appliedFilters = useMemo(() => filtersFromParams(new URLSearchParams(queryKey)), [queryKey])
  const selectedId = selectedFromParams(searchParams)
  // La zona de la URL solo se lee al abrir: después manda el mapa (decisión 1)
  const [initialView] = useState(() => viewFromParams(searchParams))
  const view = useRef<MapView>(initialView)
  const [names, setNames] = useState<FilterNames>(EMPTY_NAMES)

  // Los catálogos solo hacen falta para nombrar un filtro activo de ese tipo (decisión 7)
  const needsCategories = Boolean(appliedFilters.categoryId)
  const needsDistricts = Boolean(appliedFilters.districtId)
  const needsDepartments = Boolean(appliedFilters.departmentId)
  useEffect(() => {
    if (!needsCategories && !needsDistricts && !needsDepartments) return
    const request = new AbortController()
    Promise.all([
      needsCategories ? loadInboxCategories(request.signal) : [],
      needsDistricts ? loadInboxDistricts(request.signal) : [],
      needsDepartments ? loadInboxDepartments(request.signal) : [],
    ]).then(([categories, districts, departments]) => {
      if (request.signal.aborted) return
      setNames({
        categories: new Map(categories.flatMap(({ id, name }) => id == null || name == null ? [] : [[id, name] as const])),
        districts: new Map(districts.flatMap(({ externalId, name }) =>
          externalId == null || name == null ? [] : [[externalId, name] as const])),
        departments: new Map(departments.flatMap(({ id, name }) =>
          id == null || name == null ? [] : [[String(id), name] as const])),
      })
    }).catch(() => {
      // Sin nombres se muestran los identificadores: el mapa sigue funcionando
    })
    return () => request.abort()
  }, [needsCategories, needsDistricts, needsDepartments])

  function writeUrl(filters: InboxFilters, selected?: number) {
    setSearchParams(withViewAndSelection(filtersToParams(filters), view.current, selected), { replace: true })
  }

  function handleMove(nextView: MapView) {
    view.current = nextView
    writeUrl(appliedFilters, selectedId)
  }

  const activeFilters = describeFilters(appliedFilters, names)
  const onlyListFilters = Boolean(appliedFilters.districtId || appliedFilters.departmentId)
  const listLink = queryKey ? `/inbox?${queryKey}` : '/inbox'

  return (
    <Page title="Mapa">
      <div className="up-map">
        <div className="up-map__toolbar">
          <Link to={listLink} className="up-map__link">Ver en la lista</Link>
          <span className="up-map__hint">Los filtros se cambian en la lista y se mantienen aquí.</span>
        </div>

        {activeFilters.length > 0 && (
          <ul className="up-inbox__chips" aria-label="Filtros activos">
            {activeFilters.map(filter => (
              <li key={filter.key}>
                <button type="button" className="up-inbox__chip" aria-label={`Quitar filtro ${filter.label}`}
                  onClick={() => writeUrl(filter.without)}>
                  {filter.label}<span aria-hidden="true"> ×</span>
                </button>
              </li>
            ))}
          </ul>
        )}

        {onlyListFilters && (
          <Alert tone="info" message={{
            title: 'Distrito y departamento solo filtran la lista.',
            detail: 'El mapa muestra las incidencias de la zona con el resto de filtros.',
          }} />
        )}

        <MapExplorer filters={appliedFilters} initialView={initialView} selectedId={selectedId}
          onSelect={id => writeUrl(appliedFilters, id)} onMove={handleMove} />
      </div>
    </Page>
  )
}
