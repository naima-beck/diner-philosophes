import { createEl, escapeHtml, placeAt } from '../../utils/dom.js';
import { RADIUS, polarToPercent } from './tableGeometry.js';

/**
 * @param {{forkId: number, angle: number, holder: object|null}} params
 *   angle : position de la fourchette sur le cercle (entre deux assiettes)
 *   holder : philosophe qui la tient, ou null si elle est libre
 */
export function createFork({ forkId, angle, holder }) {
  const style = holder ? 'opacity-20 grayscale' : 'opacity-100 drop-shadow-md';
  const label = holder ? `Fourchette ${forkId} tenue par ${escapeHtml(holder.name)}` : `Fourchette ${forkId} libre`;

  const el = createEl('div', {
    className: `absolute transition-all duration-300 ${style} z-10`,
    title: label,
    html: '<img src="assets/fork.png" class="w-4 h-12 object-contain">',
  });
  placeAt(el, polarToPercent(RADIUS.FORK, angle));
  // translate ET rotate dans le même transform : l'image tourne autour de son centre
  el.style.transform = `translate(-50%, -50%) rotate(${angle + 180}deg)`;
  return el;
}
