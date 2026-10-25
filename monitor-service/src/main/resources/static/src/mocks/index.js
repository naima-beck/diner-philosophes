import { CONNECTION } from '../core/constants.js';
import { createSimulator } from './mockSimulator.js';

/**
 * Faux backend : imite le monitor-service (snapshot + philo-event) et les commandes.
 * Expose la MÊME interface que les modules de data/live, donc l'interface ne voit aucune différence.
 *
 * Ce dossier est chargé dynamiquement (voir bootstrap/createDataLayer.js) :
 * on peut le supprimer sans casser le mode réel.
 */
export function createMockBackend({ tickMs = 4000, autostart = true } = {}) {
  const simulator = createSimulator();
  let handlers = null;
  let timer = null;

  const run = () => {
    if (!handlers || timer) return;
    timer = setInterval(() => {
      const event = simulator.tick();
      if (event) handlers.onEvent(event);
    }, tickMs);
    handlers.onStatus(CONNECTION.CONNECTED);
  };

  const pause = () => {
    if (timer) {
      clearInterval(timer);
      timer = null;
    }
    handlers?.onStatus(CONNECTION.SUSPENDED);
  };

  const source = {
    start(h) {
      handlers = h;
      handlers.onSnapshot(simulator.snapshot());
      if (autostart) run();
      else handlers.onStatus(CONNECTION.SUSPENDED);
    },
    stop() {
      if (timer) clearInterval(timer);
      timer = null;
      handlers = null;
    },
  };

  const commands = {
    async start() {
      run();
    },
    async stop() {
      pause();
    },
    async reset() {
      pause();
      simulator.reset();
      handlers?.onSnapshot(simulator.snapshot());
    },
  };

  return { source, commands };
}
