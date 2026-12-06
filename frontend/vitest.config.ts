import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Configuración común de los tests del frontend (spec frontend/001): incluye también los de P5, que conservan su
// propia configuración en vitest.urban-context.config.ts. MSW se arranca en cada fichero con src/test/server.ts.
export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: ['src/test/setup.ts'],
    // Por encima de la espera de findBy* y waitFor (5 s, src/test/setup.ts), para que un test con varias esperas no se
    // corte antes de que Testing Library diga qué no encuentra (issue #157)
    testTimeout: 15000,
  },
})
