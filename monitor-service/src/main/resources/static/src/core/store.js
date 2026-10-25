/**
 * Mini store observable : un état, des abonnés, des mises à jour par fonction pure.
 * Aucune dépendance au navigateur.
 */
export function createStore(initialState) {
  let state = initialState;
  const listeners = new Set();

  return {
    getState: () => state,

    /** @param {(state: object) => object} reducer fonction pure ; retourner le même état = aucun rendu */
    update(reducer) {
      const next = reducer(state);
      if (next === state) return;
      state = next;
      listeners.forEach((listener) => listener(state));
    },

    /** @returns {() => void} fonction de désabonnement */
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
  };
}
