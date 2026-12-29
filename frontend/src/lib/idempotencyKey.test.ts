import { afterEach, describe, expect, it, vi } from 'vitest'
import { newIdempotencyKey } from './idempotencyKey'

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/

afterEach(() => vi.unstubAllGlobals())

describe('newIdempotencyKey (spec frontend/023, criterio 16)', () => {
  it('da un UUID v4 distinto cada vez', () => {
    const keys = Array.from({ length: 200 }, newIdempotencyKey)
    for (const key of keys) expect(key).toMatch(UUID_V4)
    expect(new Set(keys).size).toBe(200)
  })

  it('funciona en una página por HTTP, donde no existe crypto.randomUUID', () => {
    const random = crypto.getRandomValues.bind(crypto)
    vi.stubGlobal('crypto', { getRandomValues: random })
    expect(newIdempotencyKey()).toMatch(UUID_V4)
  })
})
