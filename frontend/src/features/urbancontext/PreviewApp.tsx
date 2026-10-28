import { useState } from 'react'
import { UrbanContextPanel } from './UrbanContextPanel'
import { previewSnapshot } from './preview-fixture'
import type { ContextViewModel } from './model'

export function PreviewApp() {
  const [snapshot, setSnapshot] = useState<ContextViewModel>(previewSnapshot)
  return <main style={{ maxWidth: 1160, margin: '32px auto', padding: '0 16px' }}>
    <h1 style={{ font: '700 22px system-ui', color: '#193247' }}>UrbanPulse · Contexto urbano</h1>
    <p style={{ font: '14px/1.6 system-ui', color: '#526878' }}>
      Previsualización de P5 con datos sintéticos. La selección solo se simula aquí; no se guarda en el servidor.
      La conexión protegida espera la integración de P1.
    </p>
    <UrbanContextPanel snapshot={snapshot} onSelect={selection => setSnapshot(current => ({ ...current, selectedAsset: selection }))} />
  </main>
}
