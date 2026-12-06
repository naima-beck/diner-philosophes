import { renderOnChange } from '../../utils/renderOnChange.js';
import { createHistoryItem } from './historyItem.js';

export function mountHistoryPanel(slot) {
  let currentFilter = 'ALL';
  let lastHistory = [];

  slot.innerHTML = `
    <section class="w-full min-h-0 bg-white rounded-xl shadow-sm border border-slate-200/80 flex flex-col overflow-hidden">
      <div class="px-4 py-3.5 border-b border-slate-100 bg-slate-50/70 flex flex-col gap-2.5 shrink-0">
        <div class="flex items-center justify-between">
          <div class="flex items-center gap-2">
            <h2 class="text-[11px] font-bold text-slate-500 uppercase tracking-widest">Journal d'événements</h2>
            <span data-role="count" class="text-[10px] font-mono font-bold bg-slate-200/80 text-slate-700 px-1.5 py-0.5 rounded">0</span>
          </div>
          <span class="text-[9px] font-bold text-emerald-700 uppercase tracking-wider bg-emerald-50 border border-emerald-200 px-2 py-0.5 rounded-full">Flux SSE</span>
        </div>
        <div data-role="filters" class="flex items-center gap-1 text-[10px] font-semibold">
          <button data-filter="ALL" class="px-2 py-1 rounded-md bg-slate-900 text-white">Tous</button>
          <button data-filter="EATING" class="px-2 py-1 rounded-md bg-white text-slate-600 border border-slate-200 hover:bg-slate-100">Manger</button>
          <button data-filter="HUNGRY" class="px-2 py-1 rounded-md bg-white text-slate-600 border border-slate-200 hover:bg-slate-100">Faim</button>
          <button data-filter="DONE" class="px-2 py-1 rounded-md bg-white text-slate-600 border border-slate-200 hover:bg-slate-100">Terminé</button>
        </div>
      </div>
      <div class="flex-1 overflow-y-auto p-3">
        <ul data-role="list" class="space-y-2"></ul>
      </div>
    </section>
  `;

  const list = slot.querySelector('[data-role="list"]');
  const countEl = slot.querySelector('[data-role="count"]');
  const filterBtns = slot.querySelectorAll('[data-filter]');

  const paint = () => {
    const filtered = currentFilter === 'ALL'
      ? lastHistory
      : lastHistory.filter((item) => item.event === currentFilter);
    const sorted = [...filtered].sort((a, b) => b.seq - a.seq);
    countEl.textContent = String(sorted.length);
    list.replaceChildren(...sorted.map(createHistoryItem));
  };

  filterBtns.forEach((btn) => {
    btn.addEventListener('click', () => {
      currentFilter = btn.dataset.filter;
      filterBtns.forEach((b) => {
        const active = b.dataset.filter === currentFilter;
        b.className = active
          ? 'px-2 py-1 rounded-md bg-slate-900 text-white'
          : 'px-2 py-1 rounded-md bg-white text-slate-600 border border-slate-200 hover:bg-slate-100';
      });
      paint();
    });
  });

  return {
    render: renderOnChange(
      (state) => [state.history],
      ({ history }) => {
        lastHistory = history;
        paint();
      },
    ),
  };
}