import { STATE } from '../../../core/constants.js';
import { createEl, placeAt } from '../../utils/dom.js';
import { RADIUS, polarToPercent } from './tableGeometry.js';

export function createPlate(philo, angle) {
  const image = philo.state === STATE.EATING ? 'plate-food.png' : 'plate-empty.png';
  const el = createEl('div', {
    className: 'absolute transform -translate-x-1/2 -translate-y-1/2 z-20',
    html: `<img src="assets/${image}" class="w-10 h-10 object-contain drop-shadow-sm">`,
  });
  placeAt(el, polarToPercent(RADIUS.PLATE, angle));
  return el;
}
