import { renderOnChange } from '../../utils/renderOnChange.js';
import { getStateConfig } from '../../../core/stateConfig.js';
import { STATE } from '../../../core/constants.js';
import { escapeHtml } from '../../utils/dom.js';

const kpiCard = (role, label, initial, accentClass) => `
  <div class="bg-slate-50/90 p-3 rounded-xl border border-slate-200/70">
    <span class="block text-[10px] font-bold uppercase tracking-wider text-slate-400">${label}</span>
    <span data-stat="${role}" class="block text-2xl font-bold mt-1 ${accentClass}">${initial}</span>
  </div>
`;

export function mountStatsPanel(slot) {
  slot.innerHTML = `
    <section class="w-full bg-white rounded-xl shadow-sm border border-slate-200/80 p-4 flex flex-col justify-between gap-4">
      <div>
        <div class="flex items-center justify-between mb-3">
          <h2 class="text-[11px] font-bold text-slate-500 uppercase tracking-widest">Statistiques en direct</h2>
          <span class="w-2 h-2 rounded-full bg-emerald-500 animate-pulse"></span>
        </div>
        <div class="grid grid-cols-2 gap-2.5">
          ${kpiCard('meals', 'Repas terminés', '0', 'text-emerald-600')}
          ${kpiCard('wait', 'Attente max', '0.0s', 'text-amber-600')}
          ${kpiCard('eating', 'En train de manger', '0 / 5', 'text-slate-900')}
          ${kpiCard('forks', 'Fourchettes prises', '0 / 5', 'text-indigo-600')}
        </div>
        <div data-stat="violations-card" class="mt-2.5 p-3 rounded-xl border bg-emerald-50 border-emerald-200 flex items-center justify-between">
          <span class="text-[10px] font-bold uppercase tracking-wider text-slate-500">Violations d'exclusion mutuelle</span>
          <span data-stat="violations" class="text-2xl font-bold text-emerald-600">0</span>
        </div>
      </div>

      <div class="border-t border-slate-100 pt-3 flex-1 flex flex-col min-h-0">
        <h3 class="text-[10px] font-bold text-slate-400 uppercase tracking-widest mb-2.5">Équité par philosophe</h3>
        <div data-stat="per-philo" class="space-y-2.5 overflow-y-auto pr-1"></div>
      </div>
    </section>
  `;

  const meals = slot.querySelector('[data-stat="meals"]');
  const wait = slot.querySelector('[data-stat="wait"]');
  const eating = slot.querySelector('[data-stat="eating"]');
  const forks = slot.querySelector('[data-stat="forks"]');
  const violations = slot.querySelector('[data-stat="violations"]');
  const violationsCard = slot.querySelector('[data-stat="violations-card"]');
  const perPhilo = slot.querySelector('[data-stat="per-philo"]');

  return {
    render: renderOnChange(
      (state) => [state.stats, state.philosophers, state.forks, state.history],
      ({ stats = {}, philosophers = [], forks: forkList = [], history = [] }) => {
        meals.textContent = stats.totalMeals ?? 0;
        wait.textContent = `${Number(stats.maxWait ?? 0).toFixed(1)}s`;

        const eatingCount = philosophers.filter((p) => p.state === STATE.EATING).length;
        eating.textContent = `${eatingCount} / ${philosophers.length || 5}`;

        const busyForks = forkList.filter((f) => f && f.holder != null).length;
        forks.textContent = `${busyForks} / ${forkList.length || 5}`;

        // Doit rester à 0 : en vert si c'est le cas, en rouge sinon (compteur du moniteur, CONTRACT.md §3)
        const v = stats.violations ?? 0;
        violations.textContent = String(v);
        violations.className = `text-2xl font-bold ${v === 0 ? 'text-emerald-600' : 'text-red-600'}`;
        violationsCard.className = `mt-2.5 p-3 rounded-xl border flex items-center justify-between ${
          v === 0 ? 'bg-emerald-50 border-emerald-200' : 'bg-red-50 border-red-200'}`;

        const mealsById = {};
        for (const entry of history) {
          if (entry && entry.event === 'DONE') {
            mealsById[entry.philoId] = (mealsById[entry.philoId] ?? 0) + 1;
          }
        }
        const maxMeals = Math.max(1, ...Object.values(mealsById));

        perPhilo.innerHTML = philosophers.map((p) => {
          const count = mealsById[p.id] ?? 0;
          const pct = Math.round((count / maxMeals) * 100);
          const cfg = getStateConfig(p.state);
          const badgeBg = p.state === STATE.EATING
            ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
            : p.state === STATE.HUNGRY
              ? 'bg-amber-50 text-amber-700 border-amber-200'
              : 'bg-slate-100 text-slate-600 border-slate-200';
          return `
            <div class="bg-slate-50/70 rounded-lg p-2 border border-slate-100">
              <div class="flex items-center justify-between text-xs mb-1">
                <span class="font-semibold text-slate-800 truncate">${escapeHtml(p.name ?? '')}</span>
                <div class="flex items-center gap-1.5 shrink-0">
                  <span class="text-[10px] font-medium px-1.5 py-0.5 rounded border ${badgeBg}">${escapeHtml(cfg.label)}</span>
                  <span class="font-mono font-bold text-slate-700 text-[11px]">${count}</span>
                </div>
              </div>
              <div class="w-full h-1.5 bg-slate-200/80 rounded-full overflow-hidden">
                <div class="h-full bg-emerald-500 rounded-full transition-all duration-300" style="width: ${pct}%"></div>
              </div>
            </div>
          `;
        }).join('');
      },
    ),
  };
}