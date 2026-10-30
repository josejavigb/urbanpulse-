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
  },
})
