/**
 * Enveloppe une fonction de rendu pour qu'elle ne s'exécute que si les valeurs
 * sélectionnées ont changé (comparaison par référence).
 *
 * @param {(state: object) => unknown[]} select  dépendances du composant
 * @param {(state: object) => void} render
 */
export function renderOnChange(select, render) {
  let previous = null;
  return (state) => {
    const next = select(state);
    if (previous && next.every((value, i) => Object.is(value, previous[i]))) return;
    previous = next;
    render(state);
  };
}
