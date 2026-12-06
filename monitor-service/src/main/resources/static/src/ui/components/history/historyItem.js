import { createEl, escapeHtml } from '../../utils/dom.js';

const EVENT_STYLE = {
  HUNGRY: {
    badge: 'bg-amber-50 text-amber-700 border-amber-200',
    border: 'border-l-amber-400',
    verb: 'a faim',
  },
  EATING: {
    badge: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    border: 'border-l-emerald-500',
    verb: 'mange',
  },
  DONE: {
    badge: 'bg-slate-100 text-slate-700 border-slate-200',
    border: 'border-l-slate-400',
    verb: 'a terminé',
  },
};

export function createHistoryItem(log) {
  const style = EVENT_STYLE[log.event] ?? {
    badge: 'bg-gray-100 text-gray-700 border-gray-200',
    border: 'border-l-gray-300',
    verb: log.event,
  };
  return createEl('li', {
    className: `flex items-center gap-2.5 p-2.5 rounded-lg bg-slate-50/70 border border-slate-100 border-l-4 ${style.border} hover:bg-slate-100/70 transition-colors`,
    html: `
      <div class="w-7 h-7 rounded-full overflow-hidden border border-slate-200 bg-white shrink-0 shadow-xs">
        <img src="${escapeHtml(log.avatar)}" alt="Avatar" class="w-full h-full object-cover">
      </div>
      <div class="flex-1 min-w-0">
        <div class="flex items-center gap-1.5 flex-wrap">
          <span class="font-semibold text-xs text-slate-900 truncate">${escapeHtml(log.name)}</span>
          <span class="text-[10px] font-semibold px-1.5 py-0.5 rounded border ${style.badge}">${escapeHtml(style.verb)}</span>
        </div>
        <span class="block text-[10px] text-slate-400 mt-0.5">Événement #${escapeHtml(log.seq)}</span>
      </div>
      <div class="text-[10px] font-mono font-semibold px-2 py-0.5 bg-white border border-slate-200 text-slate-600 rounded shrink-0" title="Horloge logique locale">
        H:${escapeHtml(log.clock)}
      </div>
    `,
  });
}