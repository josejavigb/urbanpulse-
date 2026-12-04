import { createCitizenScenario, previewToken } from './scenario.mjs'
import { saveSession } from '../../src/session/storage'

const scenario = new URLSearchParams(location.search).get('scenario') ?? 'list'
const api = createCitizenScenario(scenario)
const originalFetch = window.fetch.bind(window)
window.fetch = (input, init) => {
  const request = new Request(input, init)
  const url = new URL(request.url)
  if (url.origin === location.origin && url.pathname.startsWith('/api/')) return api.respond(request)
  return originalFetch(request)
}
saveSession(previewToken, 3600)

const controls = document.createElement('nav')
controls.setAttribute('aria-label', 'Escenarios de desarrollo')
controls.style.cssText = 'display:flex;flex-wrap:wrap;gap:.8rem;padding:.7rem;align-items:center'
const label = document.createElement('strong')
label.textContent = 'Vista previa ciudadana'
controls.append(label)
for (const [key, caption, path] of [
  ['list', 'Con reportes', '/incidents'], ['empty', 'Bandeja vacía', '/incidents'],
  ['upload', 'Segundo adjunto rechazado', '/incidents/new'], ['network', 'Error de red', '/incidents'],
]) {
  const link = document.createElement('a')
  link.href = path + '?scenario=' + key
  link.textContent = caption
  if (key === scenario) link.setAttribute('aria-current', 'true')
  controls.append(link)
}
if (scenario === 'network') {
  const restore = document.createElement('button')
  restore.textContent = 'Restablecer red'
  restore.onclick = () => { api.restoreNetwork(); restore.disabled = true }
  controls.append(restore)
}
document.body.prepend(controls)
await import('../../src/main.tsx')
