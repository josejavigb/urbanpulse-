import '@testing-library/jest-dom/vitest'
import { cleanup, configure } from '@testing-library/react'
import { afterEach } from 'vitest'

// Con la suite entera en paralelo, una máquina cargada tarda más de 1 s (el valor por defecto) en pintar una pantalla
// tras la respuesta simulada, y findBy* y waitFor fallaban en "Cargando…" sin que nada estuviera mal (issue #157).
// Solo es la espera máxima: un test que pasa no tarda más, y uno que no encuentra lo que busca sigue fallando.
configure({ asyncUtilTimeout: 5000 })

// Sin los globals de Vitest, Testing Library no desmonta solo entre tests
afterEach(() => {
  cleanup()
  sessionStorage.clear()
  localStorage.clear()
})
