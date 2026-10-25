import { STATE } from '../../../core/constants.js';
import { getStateConfig } from '../../../core/stateConfig.js';
import { createEl, escapeHtml, placeAt } from '../../utils/dom.js';
import { bubbleHtml } from './bubbleView.js';
import { RADIUS, isLeftSide, polarToPercent } from './tableGeometry.js';

export function createPhilosopher(philo, angle) {
  const config = getStateConfig(philo.state);
  const pos = polarToPercent(RADIUS.AVATAR, angle);
  const isEating = philo.state === STATE.EATING;

  const el = createEl('div', {
    className: 'absolute transform -translate-x-1/2 -translate-y-1/2 z-30 flex flex-col items-center',
    html: `
      <div class="relative group cursor-pointer flex flex-col items-center">
        <div class="w-16 h-16 rounded-full overflow-hidden border-[3px] border-white shadow-md bg-white transition-transform group-hover:scale-105">
          <img src="${escapeHtml(philo.avatar)}" alt="${escapeHtml(philo.name)}" class="w-full h-full object-cover">
        </div>
        ${isEating ? '' : bubbleHtml({ stateImg: config.stateImg, flipped: isLeftSide(pos.x) })}
        <div class="absolute bottom-full mb-2 left-1/2 -translate-x-1/2 bg-slate-900 text-white text-[11px] font-medium px-3 py-1.5 rounded-md opacity-0 group-hover:opacity-100 transition-opacity whitespace-nowrap pointer-events-none shadow-lg z-40">
          ${escapeHtml(philo.name)} • H: ${escapeHtml(philo.clock)}
        </div>
      </div>
    `,
  });
  placeAt(el, pos);
  return el;
}
