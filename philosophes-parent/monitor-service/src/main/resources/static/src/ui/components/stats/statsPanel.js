import { renderOnChange } from '../../utils/renderOnChange.js';

const card = (role, label, initial) => `
  <div class="bg-slate-50 p-3 rounded-lg border border-slate-100">
    <span data-stat="${role}" class="block text-2xl font-semibold text-gray-900">${initial}</span>
    <span class="block text-[11px] font-medium text-gray-500 mt-1">${label}</span>
  </div>
`;

export function mountStatsPanel(slot) {
  slot.innerHTML = `
    <section class="w-full bg-white rounded-xl shadow-sm border border-gray-100 p-4">
      <h2 class="text-[11px] font-bold text-gray-400 mb-3 uppercase tracking-widest">Statistiques</h2>
      <div class="space-y-3">
        ${card('meals', 'Repas terminés', '0')}
        ${card('wait', 'Attente max', '0.0s')}
      </div>
    </section>
  `;
  const meals = slot.querySelector('[data-stat="meals"]');
  const wait = slot.querySelector('[data-stat="wait"]');

  return {
    render: renderOnChange(
      (state) => [state.stats],
      ({ stats }) => {
        meals.textContent = stats.totalMeals;
        wait.textContent = `${stats.maxWait.toFixed(1)}s`;
      },
    ),
  };
}
