import { EVENT, EVENT_TO_STATE, STATE } from '../core/constants.js';
import { createInitialMockData } from './mockData.js';

/**
 * Simulateur de philosophes (aucune dépendance au navigateur).
 * Respecte l'exclusion mutuelle : un philosophe affamé attend que ses deux fourchettes soient libres.
 * Il joue le rôle des philosophes ET du monitor-service (il fournit l'état global des fourchettes).
 */
export function createSimulator({ random = Math.random, now = () => new Date() } = {}) {
  let data = createInitialMockData();

  // Le philosophe d'index i utilise les fourchettes i-1 (gauche) et i (droite)
  const forksOf = (index) => ({
    left: (index - 1 + data.philosophers.length) % data.philosophers.length,
    right: index,
  });

  const canAct = (philo, index) => {
    if (philo.state !== STATE.HUNGRY) return true;
    const { left, right } = forksOf(index);
    return data.forks[left].holder === null && data.forks[right].holder === null;
  };

  return {
    /** Format de l'événement SSE "snapshot". */
    snapshot() {
      return structuredClone({ ...data, stats: { totalMeals: 0, maxWait: 0 } });
    },

    /** Produit le prochain événement, ou null si personne ne peut agir. */
    tick() {
      const candidates = data.philosophers
        .map((philo, index) => (canAct(philo, index) ? index : -1))
        .filter((index) => index >= 0);
      if (candidates.length === 0) return null;

      const index = candidates[Math.floor(random() * candidates.length)];
      const philo = data.philosophers[index];
      const { left, right } = forksOf(index);

      const event =
        philo.state === STATE.THINKING ? EVENT.HUNGRY : philo.state === STATE.HUNGRY ? EVENT.EATING : EVENT.DONE;

      philo.clock += 1;
      philo.state = EVENT_TO_STATE[event];
      if (event === EVENT.EATING) data.forks[left].holder = data.forks[right].holder = philo.id;
      if (event === EVENT.DONE) data.forks[left].holder = data.forks[right].holder = null;

      return {
        philoId: philo.id,
        event,
        clock: philo.clock,
        timestamp: now().toISOString(),
        forks: structuredClone(data.forks),
      };
    },

    /** Comme la commande RESET du contrat : tout le monde pense, fourchettes libres, horloges à 0. */
    reset() {
      const initial = createInitialMockData();
      data = {
        philosophers: initial.philosophers.map((p) => ({ ...p, state: STATE.THINKING, clock: 0 })),
        forks: initial.forks.map((f) => ({ ...f, holder: null })),
        history: [],
      };
    },
  };
}
