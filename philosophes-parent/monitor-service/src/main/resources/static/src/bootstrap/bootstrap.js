import { ENV } from '../config/env.js';
import { reduceConnection, reduceEvent, reduceSnapshot, createInitialState } from '../core/reducers.js';
import { createStore } from '../core/store.js';
import { validatePhiloEvent, validateSnapshot } from '../data/validation.js';
import { mountUi } from '../ui/mountUi.js';
import { createDataLayer } from './createDataLayer.js';

/**
 * Seul endroit qui connaît toutes les couches : il les branche entre elles.
 *   source (mock ou SSE) --> validation --> reducers --> store --> UI
 *   boutons de l'UI --> commands (mock ou HTTP)
 */
export async function bootstrap(env = ENV) {
  const store = createStore(createInitialState());
  const { source, commands } = await createDataLayer(env);
  const log = env.DEBUG_LOG ? (...args) => console.debug('[monitor]', ...args) : () => {};

  mountUi({ root: document.getElementById('app'), store, commands });

  const accept = (kind, message, validate) => {
    const errors = env.VALIDATE_EVENTS ? validate(message) : [];
    if (errors.length > 0) {
      console.warn(`[contrat] ${kind} rejeté :`, errors, message);
      return false;
    }
    log(kind, message);
    return true;
  };

  source.start({
    onSnapshot: (snapshot) => {
      if (accept('snapshot', snapshot, validateSnapshot)) {
        store.update((state) => reduceSnapshot(state, snapshot));
      }
    },
    onEvent: (event) => {
      if (accept('philo-event', event, validatePhiloEvent)) {
        store.update((state) => reduceEvent(state, event, { maxHistory: env.MAX_HISTORY }));
      }
    },
    onStatus: (status) => {
      log('connexion', status);
      store.update((state) => reduceConnection(state, status));
    },
  });
}
