import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Servidor independiente y sin proxy al backend. El build normal conserva su entrada.
export default defineConfig({
  plugins: [
    react(),
    {
      name: 'citizen-preview-entry',
      apply: 'serve',
      transformIndexHtml: {
        order: 'pre',
        handler: html => html.replace('src="/src/main.tsx"', 'src="/scripts/citizen-preview/start.js"'),
      },
    },
  ],
  server: { host: '127.0.0.1', port: 5176, strictPort: true },
})
