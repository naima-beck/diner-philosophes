import { bootstrap } from './bootstrap/bootstrap.js';

bootstrap().catch((err) => console.error('[bootstrap] échec du démarrage', err));
