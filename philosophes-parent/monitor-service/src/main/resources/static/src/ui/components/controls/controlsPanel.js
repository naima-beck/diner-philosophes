const ACTIONS = ['start', 'stop', 'reset'];

/**
 * @param {HTMLElement} slot
 * @param {{ commands: { start(): Promise<void>, stop(): Promise<void>, reset(): Promise<void> } }} deps
 *   commands est injecté : ce composant ignore si c'est le mock ou le vrai backend.
 */
export function mountControlsPanel(slot, { commands }) {
  slot.innerHTML = `
    <section class="w-full bg-white rounded-xl shadow-sm border border-gray-100 p-4">
      <h2 class="text-[11px] font-bold text-gray-400 mb-3 uppercase tracking-widest">Panneau de contrôle</h2>
      <div class="flex flex-col gap-2">
        <button data-action="start" class="w-full bg-slate-900 text-white text-sm font-medium py-2 px-4 rounded-lg hover:bg-slate-800 transition-colors shadow-sm disabled:opacity-50">
          Démarrer
        </button>
        <button data-action="stop" class="w-full bg-white text-slate-700 text-sm font-medium py-2 px-4 rounded-lg border border-slate-200 hover:bg-slate-50 transition-colors disabled:opacity-50">
          Suspendre
        </button>
        <button data-action="reset" class="w-full bg-transparent text-slate-500 text-sm font-medium py-2 px-4 rounded-lg hover:bg-red-50 hover:text-red-600 transition-colors mt-1 disabled:opacity-50">
          Réinitialiser
        </button>
      </div>
    </section>
  `;

  slot.addEventListener('click', async (event) => {
    const button = event.target.closest('button[data-action]');
    const action = button?.dataset.action;
    if (!ACTIONS.includes(action)) return;

    button.disabled = true;
    try {
      await commands[action]();
    } catch (err) {
      console.error(`[commande ${action}]`, err);
    } finally {
      button.disabled = false;
    }
  });

  return { render() {} }; // aucun état à afficher
}
