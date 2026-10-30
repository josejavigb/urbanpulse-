import { readFileSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { execFileSync } from 'node:child_process'

// Proyección efímera del contrato general: no existe otro contrato HTTP mantenido.
// Solo generar P5 evita duplicar tipos ajenos y diffs por cambios exclusivos de otros bloques.
const contract = JSON.parse(readFileSync(new URL('../../../docs/api/openapi.json', import.meta.url), 'utf8'))
const paths = Object.fromEntries(Object.entries(contract.paths).filter(([path]) =>
  /^\/api\/v1\/incidents\/\{incidentId\}\/urban-context(?::select-asset)?$/.test(path)))
if (Object.keys(paths).length !== 2) throw new Error('El contrato general debe contener las dos rutas de P5')
const components = {}
const visited = new Set()
function collect(node) {
  if (!node || typeof node !== 'object') return
  if (typeof node.$ref === 'string' && node.$ref.startsWith('#/components/')) {
    const [, , section, name] = node.$ref.split('/')
    if (!visited.has(node.$ref)) {
      visited.add(node.$ref)
      const value = contract.components?.[section]?.[name]
      if (!value) throw new Error(`Referencia ausente en OpenAPI: ${node.$ref}`)
      components[section] ??= {}
      components[section][name] = value
      collect(value)
    }
  }
  Object.values(node).forEach(collect)
}
collect(paths)
if (contract.components?.securitySchemes) components.securitySchemes = contract.components.securitySchemes
const projection = { openapi: contract.openapi, info: { title: 'UrbanPulse P5', version: 'v1' },
  security: contract.security, paths, components }
const directory = mkdtempSync(join(tmpdir(), 'urbanpulse-p5-types-'))
try {
  const input = join(directory, 'openapi.json')
  writeFileSync(input, JSON.stringify(projection))
  const output = fileURLToPath(new URL('../../src/features/urbancontext/generated/api.d.ts', import.meta.url))
  if (!process.env.npm_execpath) throw new Error('Ejecuta el generador mediante npm run generate:urban-context')
  execFileSync(process.execPath, [
    process.env.npm_execpath, 'exec', '--yes', '--package=openapi-typescript@7.13.0', '--', 'openapi-typescript', input, '-o', output,
  ], { stdio: 'inherit' })
} finally {
  rmSync(directory, { recursive: true, force: true })
}
