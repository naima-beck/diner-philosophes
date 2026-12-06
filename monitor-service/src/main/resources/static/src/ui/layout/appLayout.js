export function buildLayout(root) {
  root.innerHTML = `
    <main class="max-w-[1600px] w-full mx-auto p-4 md:p-6 flex flex-col flex-1 min-h-0 overflow-hidden">
      <header class="mb-5 bg-white rounded-xl border border-slate-200/80 shadow-sm px-5 py-3.5 flex items-center justify-between shrink-0">
        <div class="flex items-center gap-3">
          <div class="w-9 h-9 rounded-lg bg-slate-900 text-white flex items-center justify-center font-bold text-sm shadow-sm">DP</div>
          <div>
            <h1 class="text-lg font-bold text-slate-900 tracking-tight">Dîner des Philosophes</h1>
            <p class="text-xs text-slate-500">Supervision temps réel · Synchronisation distribuée</p>
          </div>
        </div>
        <div class="flex items-center gap-3">
          <div data-slot="mode"></div>
          <div data-slot="status"></div>
        </div>
      </header>

      <div class="grid grid-cols-1 lg:grid-cols-12 gap-5 flex-1 min-h-0">
        <aside class="lg:col-span-3 flex flex-col gap-4 overflow-y-auto pr-1 min-h-0">
          <div data-slot="controls" class="flex shrink-0"></div>
          <div data-slot="stats" class="flex flex-1 min-h-0"></div>
        </aside>
        <div data-slot="table" class="lg:col-span-6 flex min-h-0"></div>
        <div data-slot="history" class="lg:col-span-3 flex min-h-0"></div>
      </div>
    </main>
  `;

  const slot = (name) => root.querySelector(`[data-slot="${name}"]`);
  return {
    mode: slot('mode'),
    status: slot('status'),
    controls: slot('controls'),
    stats: slot('stats'),
    table: slot('table'),
    history: slot('history'),
  };
}