import { getStateConfig } from '../../../core/stateConfig.js';
import { createEl, escapeHtml } from '../../utils/dom.js';

export function createHistoryItem(log) {
  const config = getStateConfig(log.event);
  return createEl('li', {
    className: 'flex items-center gap-3 text-sm pb-3 border-b border-gray-50 last:border-0 last:pb-0',
    html: `
      <div class="w-6 h-6 rounded-full overflow-hidden border border-gray-200 bg-gray-50 shrink-0">
        <img src="${escapeHtml(log.avatar)}" alt="Avatar" class="w-full h-full object-cover">
      </div>
      <div class="flex-1 text-xs">
        <span class="font-medium text-gray-900">${escapeHtml(log.name)}</span>
        <span class="text-gray-500"> a émis </span>
        <span class="font-medium ${config.textColor}">${escapeHtml(log.event)}</span>
      </div>
      <div class="text-[10px] font-mono px-1.5 py-0.5 bg-gray-100 text-gray-600 rounded" title="Horloge logique locale">
        H: ${escapeHtml(log.clock)}
      </div>
    `,
  });
}
