/**
 * Squelette de la page : crée la grille et retourne les emplacements (slots)
 * dans lesquels chaque composant se monte. Aucune logique métier ici.
 */
export function buildLayout(root) {
  root.innerHTML = `
    <main class="max-w-[1600px] w-full mx-auto p-4 md:p-6 flex flex-col flex-1 min-h-0 overflow-hidden">
      <header class="mb-6 border-b border-gray-200 pb-4 flex items-center justify-between shrink-0">
        <div>
          <h1 class="text-2xl font-semibold text-gray-900">Dîner des Philosophes</h1>
          <p class="text-sm text-gray-500 mt-1">Supervision en temps réel du système distribué</p>
        </div>
        <div data-slot="status"></div>
      </header>

      <div class="grid grid-cols-1 lg:grid-cols-12 gap-6 flex-1 min-h-0">
        <aside class="lg:col-span-3 flex flex-col gap-4 pr-2 min-h-0">
          <div data-slot="controls" class="flex"></div>
          <div data-slot="stats" class="flex flex-1"></div>
        </aside>
        <div data-slot="table" class="lg:col-span-6 flex min-h-0"></div>
        <div data-slot="history" class="lg:col-span-3 flex min-h-0"></div>
      </div>
    </main>
  `;

  const slot = (name) => root.querySelector(`[data-slot="${name}"]`);
  return {
    status: slot('status'),
    controls: slot('controls'),
    stats: slot('stats'),
    table: slot('table'),
    history: slot('history'),
  };
}
