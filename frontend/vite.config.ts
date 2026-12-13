import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import { readFileSync } from 'node:fs'

export default defineConfig(({ command }) => {
  const demoPfx = command === 'serve' ? process.env.POS_DEV_TLS_PFX : undefined
  const demoPassword = process.env.POS_DEV_TLS_PASSWORD
  if (demoPfx && !demoPassword) throw new Error('POS_DEV_TLS_PASSWORD is required with POS_DEV_TLS_PFX')
  return {
  plugins: [react()],
  server: {
    host: 'localhost',
    port: 5173,
    strictPort: true,
    https: demoPfx ? { pfx: readFileSync(demoPfx), passphrase: demoPassword } : undefined,
    proxy: {
      '/api': { target: demoPfx ? 'https://127.0.0.1:8080' : 'https://localhost:8080', secure: !demoPfx },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: './src/test/setup.ts',
  },
  }
})
