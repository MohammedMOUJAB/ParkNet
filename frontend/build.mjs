// Build de l'interface : npm run build  (ou npm run dev pour le mode développement)
import * as esbuild from 'esbuild';
import { cpSync, mkdirSync } from 'node:fs';
import http from 'node:http';

mkdirSync('dist', { recursive: true });
cpSync('public', 'dist', { recursive: true });

const dev = process.argv.includes('--dev');
const options = {
  entryPoints: ['src/main.tsx'],
  bundle: true,
  outfile: 'dist/app.js',
  jsx: 'automatic',
  minify: !dev,
  define: { 'process.env.NODE_ENV': dev ? '"development"' : '"production"' },
  logLevel: 'info',
};

if (dev) {
  const ctx = await esbuild.context(options);
  await ctx.watch();
  // Sert dist/ et relaie /api vers le serveur Java (port 8080)
  const { hosts, port } = await ctx.serve({ servedir: 'dist', port: 5174 });
  http.createServer((req, res) => {
    const api = req.url.startsWith('/api/');
    const p = http.request(
      { host: api ? '127.0.0.1' : hosts[0], port: api ? 8080 : port, path: req.url, method: req.method, headers: req.headers },
      r => { res.writeHead(r.statusCode, r.headers); r.pipe(res); });
    p.on('error', () => { res.writeHead(502); res.end('Serveur indisponible'); });
    req.pipe(p);
  }).listen(5173, () => console.log('ParkNet (dev) : http://localhost:5173'));
} else {
  await esbuild.build(options);
}
