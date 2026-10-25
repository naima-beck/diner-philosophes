import { CONNECTION } from '../../core/constants.js';

/**
 * Source de données réelle : flux SSE du monitor-service (GET /api/stream).
 * Respecte l'interface { start(handlers), stop() }.
 */
export function createSseSource({ url }) {
  let eventSource = null;

  const parse = (message, callback) => {
    try {
      callback(JSON.parse(message.data));
    } catch (err) {
      console.error('[SSE] message illisible :', message.data, err);
    }
  };

  return {
    start({ onSnapshot, onEvent, onStatus }) {
      onStatus(CONNECTION.CONNECTING);
      eventSource = new EventSource(url);

      eventSource.onopen = () => onStatus(CONNECTION.CONNECTED);
      eventSource.onerror = () => {
        // EventSource se reconnecte seul tant qu'il n'est pas fermé
        onStatus(eventSource.readyState === EventSource.CLOSED ? CONNECTION.DISCONNECTED : CONNECTION.CONNECTING);
      };

      eventSource.addEventListener('snapshot', (m) => parse(m, onSnapshot));
      eventSource.addEventListener('philo-event', (m) => parse(m, onEvent));
    },

    stop() {
      eventSource?.close();
      eventSource = null;
    },
  };
}
