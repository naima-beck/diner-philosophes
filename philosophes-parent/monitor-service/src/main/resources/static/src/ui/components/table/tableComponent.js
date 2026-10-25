import { renderOnChange } from '../../utils/renderOnChange.js';
import { createFork } from './forkView.js';
import { createPhilosopher } from './philosopherView.js';
import { createPlate } from './plateView.js';

function drawTable(container, { philosophers, forks }) {
  const count = philosophers.length;
  if (count === 0) {
    container.replaceChildren();
    return;
  }

  const step = 360 / count;
  const forkById = new Map(forks.map((fork) => [fork.id, fork]));
  const philoById = new Map(philosophers.map((philo) => [philo.id, philo]));
  const fragment = document.createDocumentFragment();

  philosophers.forEach((philo, index) => {
    const angle = index * step;
    // La fourchette i est entre le philosophe i et le philosophe i+1
    const holderId = forkById.get(index)?.holder ?? null;

    fragment.append(
      createPlate(philo, angle),
      createFork({ forkId: index, angle: angle + step / 2, holder: philoById.get(holderId) ?? null }),
      createPhilosopher(philo, angle),
    );
  });

  container.replaceChildren(fragment);
}

export function mountTable(slot) {
  slot.innerHTML = `
    <section class="w-full bg-white rounded-xl shadow-sm border border-gray-100 flex items-center justify-center p-8 relative min-h-[500px]">
      <h2 class="absolute top-5 left-5 text-[11px] font-bold text-gray-400 uppercase tracking-widest">État du Cluster (Table)</h2>
      <!-- Zone de 480x480 px : tout y est positionné en % par trigonométrie -->
      <div class="relative w-[480px] h-[480px] flex items-center justify-center">
        <div class="absolute w-[260px] h-[260px] rounded-full border-4 border-slate-100 bg-slate-50 shadow-inner"></div>
        <div data-role="round-table" class="absolute inset-0"></div>
      </div>
    </section>
  `;
  const container = slot.querySelector('[data-role="round-table"]');

  return {
    render: renderOnChange(
      (state) => [state.philosophers, state.forks],
      (state) => drawTable(container, state),
    ),
  };
}
