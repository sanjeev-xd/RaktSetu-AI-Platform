import {existsSync} from 'node:fs';
import {preview} from 'vite';

const [outDir, port, stopFile] = process.argv.slice(2);
const server = await preview({
  build: {outDir},
  preview: {host: '127.0.0.1', port: Number(port), strictPort: true},
});
const watcher = setInterval(() => {
  if (!existsSync(stopFile)) return;
  clearInterval(watcher);
  server.httpServer.close();
}, 200);
