import { renderOnChange } from '../../utils/renderOnChange.js';
import { escapeHtml } from '../../utils/dom.js';

/** PHILOSOPHER_MODE -> section du sujet et nom lisible (CONTRACT.md §1). */
const MODES = {
  free: { section: '§1', label: 'Philosophes gâtés', tone: 'bg-sky-50 text-sky-700 border-sky-200' },
  supervisor: { section: '§2', label: 'Superviseur naïf', tone: 'bg-amber-50 text-amber-800 border-amber-200' },
  'supervisor-lock': { section: '§3.2', label: 'Superviseur avec verrou', tone: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  token: { section: '§3.3', label: 'Protocole à jetons', tone: 'bg-indigo-50 text-indigo-700 border-indigo-200' },
  zookeeper: { section: '§3.4', label: 'Verrous ZooKeeper', tone: 'bg-violet-50 text-violet-700 border-violet-200' },
};

/** Affiche le mode en cours, envoyé par le moniteur dans le snapshot. */
export function mountModeBadge(slot) {
  return {
    render: renderOnChange(
      (state) => [state.mode],
      ({ mode }) => {
        if (!mode) {
          slot.innerHTML = '';
          return;
        }
        const view = MODES[mode] ?? { section: '', label: mode, tone: 'bg-slate-50 text-slate-700 border-slate-200' };
        slot.innerHTML = `
          <div class="flex items-center gap-2 px-3 py-1.5 rounded-full border text-xs font-semibold ${view.tone}">
            <span class="uppercase tracking-wider opacity-70">Mode</span>
            <span>${escapeHtml(view.section)} · ${escapeHtml(view.label)}</span>
          </div>`;
      },
    ),
  };
}
