import { mountControlsPanel } from './components/controls/controlsPanel.js';
import { mountHistoryPanel } from './components/history/historyPanel.js';
import { mountStatsPanel } from './components/stats/statsPanel.js';
import { mountStatusBadge } from './components/status/statusBadge.js';
import { mountModeBadge } from './components/status/modeBadge.js';
import { mountTable } from './components/table/tableComponent.js';
import { buildLayout } from './layout/appLayout.js';

/**
 * Assemble l'interface. Chaque composant expose { render(state) } et ne connaît
 * ni le mock ni le vrai backend : il reçoit l'état, et ses commandes par injection.
 *
 * Pour ajouter un composant : créer son dossier dans ui/components, ajouter un slot
 * dans layout/appLayout.js, puis l'ajouter à la liste ci-dessous.
 *
 * @returns {() => void} fonction de démontage
 */
export function mountUi({ root, store, commands }) {
  const slots = buildLayout(root);

  const components = [
    mountModeBadge(slots.mode),
    mountStatusBadge(slots.status),
    mountControlsPanel(slots.controls, { commands }),
    mountStatsPanel(slots.stats),
    mountTable(slots.table),
    mountHistoryPanel(slots.history),
  ];

  const renderAll = (state) => components.forEach((component) => component.render(state));
  renderAll(store.getState());
  return store.subscribe(renderAll);
}
