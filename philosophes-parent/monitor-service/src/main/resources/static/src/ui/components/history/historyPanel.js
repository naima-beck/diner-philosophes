import { renderOnChange } from '../../utils/renderOnChange.js';
import { createHistoryItem } from './historyItem.js';

export function mountHistoryPanel(slot) {
  slot.innerHTML = `
    <section class="w-full min-h-0 bg-white rounded-xl shadow-sm border border-gray-100 flex flex-col overflow-hidden">
      <div class="px-5 py-4 border-b border-gray-100 bg-gray-50/50 flex items-center justify-between shrink-0">
        <h2 class="text-[11px] font-bold text-gray-400 uppercase tracking-widest">Journal d'événements</h2>
        <span class="text-[9px] font-bold text-gray-500 uppercase tracking-wider bg-white border border-gray-200 px-2 py-1 rounded shadow-sm">Temps réel</span>
      </div>
      <!-- Ce conteneur flex-1 permet de scroller uniquement la liste -->
      <div class="flex-1 overflow-y-auto p-0">
        <ul data-role="list" class="p-5 space-y-4"></ul>
      </div>
    </section>
  `;
  const list = slot.querySelector('[data-role="list"]');

  return {
    render: renderOnChange(
      (state) => [state.history],
      ({ history }) => {
        // Ordre d'arrivée au moniteur (seq), le plus récent en haut.
        // Les horloges `clock` sont locales à chaque philosophe : on ne les compare pas entre elles.
        const sorted = [...history].sort((a, b) => b.seq - a.seq);
        list.replaceChildren(...sorted.map(createHistoryItem));
      },
    ),
  };
}
