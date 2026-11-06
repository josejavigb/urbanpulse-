import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
// En desarrollo, /api va al backend local, sin CORS (ADR-0012)
export default defineConfig({
  plugins: [react()],
  // API_PROXY_TARGET lo define docker-compose (el backend es otro contenedor)
  server: { proxy: { '/api': process.env.API_PROXY_TARGET ?? 'http://localhost:8080' } },
})
