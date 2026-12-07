import { CONNECTION, EVENT, EVENT_TO_STATE } from './constants.js';

/**
 * Réducteurs purs : (état, message) -> nouvel état.
 * Ils ne touchent ni au DOM, ni au réseau : testables avec `node --test`.
 */

export function createInitialState() {
  return {
    philosophers: [],
    forks: [],
    history: [],
    stats: { totalMeals: 0, maxWait: 0 },
    mode: null,      // PHILOSOPHER_MODE, envoyé dans le snapshot
    hungrySince: {}, // philoId -> timestamp (ms) du dernier HUNGRY
    seq: 0,          // ordre d'arrivée au moniteur
    connection: CONNECTION.IDLE,
  };
}

/** Remplace tout l'état affiché (connexion, reconnexion, reset). */
export function reduceSnapshot(state, snapshot) {
  const history = (snapshot.history ?? []).map((entry, i) => ({ ...entry, seq: entry.seq ?? i + 1 }));
  return {
    ...state,
    philosophers: snapshot.philosophers ?? [],
    forks: snapshot.forks ?? [],
    history,
    stats: snapshot.stats ?? { totalMeals: 0, maxWait: 0 },
    mode: snapshot.mode ?? null,
    hungrySince: {},
    seq: history.reduce((max, entry) => Math.max(max, entry.seq), 0),
  };
}

/** Applique un événement `philo-event`. */
export function reduceEvent(state, ev, { maxHistory = 200 } = {}) {
  const philo = state.philosophers.find((p) => p.id === ev.philoId);
  if (!philo) return state;

  const parsed = ev.timestamp ? Date.parse(ev.timestamp) : Number.NaN;
  const ts = Number.isNaN(parsed) ? Date.now() : parsed;

  const hungrySince = { ...state.hungrySince };
  let { totalMeals, maxWait } = state.stats;

  if (ev.event === EVENT.HUNGRY) {
    hungrySince[philo.id] = ts;
  } else if (ev.event === EVENT.EATING && hungrySince[philo.id] != null) {
    // Attente = durée entre HUNGRY et EATING du même philosophe
    maxWait = Math.max(maxWait, (ts - hungrySince[philo.id]) / 1000);
    delete hungrySince[philo.id];
  } else if (ev.event === EVENT.DONE) {
    totalMeals += 1;
  }

  const seq = state.seq + 1;
  const entry = {
    seq,
    philoId: philo.id,
    name: philo.name,
    event: ev.event,
    clock: ev.clock,
    avatar: philo.avatar,
  };

  return {
    ...state,
    philosophers: state.philosophers.map((p) =>
      p.id === philo.id ? { ...p, state: EVENT_TO_STATE[ev.event] ?? p.state, clock: ev.clock } : p,
    ),
    forks: ev.forks ?? state.forks,
    history: [...state.history, entry].slice(-maxHistory),
    // violations : total tenu par le moniteur, joint à chaque événement (CONTRACT.md §3)
    stats: { ...state.stats, totalMeals, maxWait, violations: ev.violations ?? state.stats.violations },
    hungrySince,
    seq,
  };
}

export function reduceConnection(state, connection) {
  return state.connection === connection ? state : { ...state, connection };
}
