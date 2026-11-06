import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { createRandom } from './random.mjs'
import { duplicateTitle, GENERIC, incidentText, topicFor } from './texts.mjs'

// Las 8 categorías reales del catálogo (migraciones de identity): si alguna se renombra, este test avisa
const REAL_CATEGORIES = ['Agua y alcantarillado', 'Alumbrado público', 'Calzada y aceras', 'Limpieza viaria',
  'Mobiliario urbano', 'Parques y jardines', 'Residuos y contenedores', 'Señalización y semáforos']

describe('textos de la demo (criterio 5)', () => {
  it('cada categoría real tiene sus propios textos, no los genéricos', () => {
    const topics = REAL_CATEGORIES.map(topicFor)
    for (const [index, topic] of topics.entries()) assert.notEqual(topic, GENERIC, REAL_CATEGORIES[index])
    assert.equal(new Set(topics).size, REAL_CATEGORIES.length)
  })

  it('el título sale de los de su categoría y la descripción empieza por él', () => {
    const random = createRandom(3)
    const { title, description } = incidentText(random, 'Alumbrado público')
    assert.ok(topicFor('Alumbrado público').titles.includes(title))
    assert.ok(description.startsWith(title))
  })

  it('el título de una casi repetida se parece al original', () => {
    const random = createRandom(4)
    for (let i = 0; i < 50; i++) {
      assert.ok(duplicateTitle(random, 'Farola apagada').toLowerCase().includes('farola apagada'))
    }
  })
})
