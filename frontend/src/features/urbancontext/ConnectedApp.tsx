import { useState } from 'react'
import { ConnectedUrbanContext } from './ConnectedUrbanContext'
import { ContextMap } from './ContextMap'
import './urban-context.css'

/** Entrada aislada de integración: utiliza un token existente, sin guardarlo. */
export function ConnectedApp() {
  const [connection, setConnection] = useState<{ incidentId: number; token: string }>()
  function connect(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const incidentId = Number(data.get('incidentId'))
    const token = String(data.get('token') ?? '').trim()
    if (Number.isSafeInteger(incidentId) && incidentId > 0 && token) {
      setConnection({ incidentId, token })
      event.currentTarget.reset()
    }
  }
  return <main className="uc-workspace">
    <header><p className="uc-eyebrow">URBANPULSE · MÁLAGA</p><h1>Contexto urbano</h1>
      <p>Consulta la ubicación, el barrio, el distrito y los activos próximos de una incidencia.</p></header>
    {connection ? <>
      <button className="uc-button" type="button" onClick={() => setConnection(undefined)}>Cambiar consulta y borrar token</button>
      <ConnectedUrbanContext {...connection} />
    </> : <>
      <form className="uc-connection" onSubmit={connect}>
        <label>Identificador de incidencia<input name="incidentId" type="number" min="1" step="1" required /></label>
        <label>Token de sesión de operador<input name="token" type="password" autoComplete="off" required /></label>
        <button className="uc-button" type="submit">Consultar contexto</button>
        <p className="uc-muted">Usa una sesión existente de UrbanPulse. El token se mantiene solo en memoria durante esta consulta.</p>
      </form>
      <ContextMap snapshot={null} />
    </>}
  </main>
}
