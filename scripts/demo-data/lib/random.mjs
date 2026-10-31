// Azar con semilla (mulberry32): la misma semilla da siempre la misma secuencia, así el plan es reproducible
// (spec identity/010, criterio 2). No sirve para nada de seguridad.
export function createRandom(seed) {
  let state = seed >>> 0
  const next = () => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = state
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
  return {
    next,
    /** Entero entre min y max, ambos incluidos. */
    int: (min, max) => min + Math.floor(next() * (max - min + 1)),
    /** true con probabilidad p. */
    chance: p => next() < p,
    pick: items => items[Math.floor(next() * items.length)],
    /** Una clave de { clave: peso } según su peso. */
    weighted(weights) {
      const entries = Object.entries(weights)
      let point = next() * entries.reduce((sum, [, weight]) => sum + weight, 0)
      for (const [key, weight] of entries) {
        point -= weight
        if (point < 0) return key
      }
      return entries[entries.length - 1][0]
    },
    /** Baraja una copia (Fisher-Yates). */
    shuffle(items) {
      const copy = [...items]
      for (let i = copy.length - 1; i > 0; i--) {
        const j = Math.floor(next() * (i + 1))
        ;[copy[i], copy[j]] = [copy[j], copy[i]]
      }
      return copy
    },
  }
}
