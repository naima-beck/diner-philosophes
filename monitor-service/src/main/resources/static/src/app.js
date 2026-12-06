import { bootstrap } from './bootstrap/bootstrap.js';

bootstrap().catch((err) => {
  console.error('[bootstrap] échec du démarrage', err);
  const app = document.getElementById('app');
  if (app) {
    app.innerHTML = `<pre style="padding:20px;color:#b91c1c;background:#fef2f2;margin:20px;border-radius:8px;white-space:pre-wrap;">Erreur UI: ${err?.stack || err}</pre>`;
  }
});