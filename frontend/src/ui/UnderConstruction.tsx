import { Card } from './Card'

/** Hueco de una pantalla que todavía no existe: su dueño lo sustituye por la suya (spec frontend/001, "Rutas"). */
export function UnderConstruction({ screen }: { screen: string }) {
  return (
    <Card className="up-under-construction">
      <h2>{screen}</h2>
      <p>En construcción</p>
    </Card>
  )
}
