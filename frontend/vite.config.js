import { defineConfig } from 'vitest/config'
import react from '@vitejs/plugin-react'
import { localTestKey } from './dev/localTestKey.js'

export default defineConfig({
  plugins: [react(), localTestKey()],
  test: { environment: 'jsdom', globals: true },
})
