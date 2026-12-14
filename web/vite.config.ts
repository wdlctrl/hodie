import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'

// Build vai direto para os assets do APK: o celular serve o painel.
// Em desenvolvimento, `PHONE=https://192.168.0.10:8443 npm run dev` encaminha /api para o celular
// (certificado autoassinado do celular: secure false).
export default defineConfig({
  plugins: [svelte()],
  build: {
    outDir: '../app/src/main/assets/web',
    emptyOutDir: true,
  },
  server: {
    proxy: process.env.PHONE ? { '/api': { target: process.env.PHONE, secure: false } } : undefined,
  },
})
