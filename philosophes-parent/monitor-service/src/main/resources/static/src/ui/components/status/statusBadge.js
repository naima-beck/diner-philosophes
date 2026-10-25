import { CONNECTION } from '../../../core/constants.js';
import { renderOnChange } from '../../utils/renderOnChange.js';

const VIEWS = {
  [CONNECTION.CONNECTED]: { dot: 'bg-emerald-500', halo: 'bg-emerald-400', pulse: true, label: 'Système actif' },
  [CONNECTION.CONNECTING]: { dot: 'bg-amber-500', halo: 'bg-amber-400', pulse: true, label: 'Connexion...' },
  [CONNECTION.SUSPENDED]: { dot: 'bg-slate-400', halo: 'bg-slate-300', pulse: false, label: 'Suspendu' },
  [CONNECTION.DISCONNECTED]: { dot: 'bg-red-500', halo: 'bg-red-400', pulse: false, label: 'Hors ligne' },
  [CONNECTION.IDLE]: { dot: 'bg-slate-300', halo: 'bg-slate-200', pulse: false, label: 'En attente' },
};

/** Pastille d'état de la liaison avec la source de données. */
export function mountStatusBadge(slot) {
  slot.innerHTML = `
    <div class="flex items-center gap-2 bg-white px-3 py-1.5 rounded-full shadow-sm border border-gray-100">
      <span class="relative flex h-2.5 w-2.5">
        <span data-role="halo"></span>
        <span data-role="dot"></span>
      </span>
      <span data-role="label" class="text-xs font-semibold text-gray-700 tracking-wide uppercase"></span>
    </div>
  `;
  const halo = slot.querySelector('[data-role="halo"]');
  const dot = slot.querySelector('[data-role="dot"]');
  const label = slot.querySelector('[data-role="label"]');

  return {
    render: renderOnChange(
      (state) => [state.connection],
      ({ connection }) => {
        const view = VIEWS[connection] ?? VIEWS[CONNECTION.IDLE];
        halo.className = `absolute inline-flex h-full w-full rounded-full opacity-75 ${view.halo} ${view.pulse ? 'animate-ping' : 'hidden'}`;
        dot.className = `relative inline-flex rounded-full h-2.5 w-2.5 ${view.dot}`;
        label.textContent = view.label;
      },
    ),
  };
}
