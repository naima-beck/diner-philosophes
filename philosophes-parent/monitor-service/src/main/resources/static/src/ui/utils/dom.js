/** Utilitaires DOM partagés par les composants. */

const ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

/** Échappe une valeur avant de l'insérer dans du HTML (les noms viennent du backend). */
export function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (char) => ESCAPES[char]);
}

/** Crée un élément avec classes, contenu HTML et tooltip natif optionnels. */
export function createEl(tag, { className = '', html = '', title = '' } = {}) {
  const el = document.createElement(tag);
  if (className) el.className = className;
  if (html) el.innerHTML = html;
  if (title) el.title = title;
  return el;
}

/** Positionne un élément (centre) en pourcentage de son parent. */
export function placeAt(el, { x, y }) {
  el.style.left = `${x}%`;
  el.style.top = `${y}%`;
}
