// @vitest-environment node
import { createServer as createHttpServer } from 'node:http'
import type { Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { createLogger, createServer } from 'vite'
import { afterEach, describe, expect, it, vi } from 'vitest'

const UUID = '3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90'
const PATH = `/audit/api/v1/audit-events?incidentUuid=${UUID}`

// src/test/setup.ts es común y vacía los almacenes del navegador, que en el entorno de Node no existen
vi.stubGlobal('sessionStorage', new Map())
vi.stubGlobal('localStorage', new Map())

const closers: (() => Promise<unknown>)[] = []

afterEach(async () => {
  for (const close of closers.splice(0).reverse()) await close()
  vi.unstubAllEnvs()
})

async function startService(received: string[]) {
  const service = createHttpServer((request, response) => {
    received.push(request.url ?? '')
    response.end('{}')
  })
  await new Promise<void>(done => service.listen(0, '127.0.0.1', done))
  closers.push(() => stop(service))
  return service
}

const stop = (server: Server) => new Promise(done => server.close(done))
const urlOf = (server: Server) => `http://127.0.0.1:${(server.address() as AddressInfo).port}`

// La configuración real: AUDIT_PROXY_TARGET se lee al cargarla
async function startVite(target: string) {
  vi.stubEnv('AUDIT_PROXY_TARGET', target)
  const logger = createLogger('silent')
  const logged = vi.spyOn(logger, 'error')
  const vite = await createServer({
    configFile: 'vite.config.ts',
    customLogger: logger,
    optimizeDeps: { noDiscovery: true },
    server: { host: '127.0.0.1', port: 0, ws: false },
  })
  await vite.listen()
  closers.push(() => vite.close())
  return { vite, logged, url: urlOf(vite.httpServer as Server) }
}

describe('proxy del servicio de auditoría', () => {
  it('lleva /audit/api al servicio sin el prefijo /audit', async () => {
    const received: string[] = []
    const { url } = await startVite(urlOf(await startService(received)))

    await fetch(url + PATH)

    expect(received).toEqual([`/api/v1/audit-events?incidentUuid=${UUID}`])
  })

  // Vite compara por el principio de la dirección
  it('no se lleva las pantallas /audit-logs ni /audit-panel', async () => {
    const { vite } = await startVite('http://127.0.0.1:1')
    const contexts = Object.keys(vite.config.server.proxy ?? {})

    expect(contexts).toContain('/audit/api')
    for (const screen of ['/audit-logs', '/audit-panel']) {
      expect(contexts.filter(context => screen.startsWith(context))).toEqual([])
    }
  })

  it('con el servicio parado responde 502 y no escribe el UUID en el log', async () => {
    const stopped = await startService([])
    const target = urlOf(stopped)
    await stop(stopped)
    const { url, logged } = await startVite(target)

    const response = await fetch(url + PATH)

    expect(response.status).toBe(502)
    const written = logged.mock.calls.map(([message]) => message).join('\n')
    expect(written).toContain('/api/v1/audit-events')
    expect(written).not.toContain(UUID)
  })
})
