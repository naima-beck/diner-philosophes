import { EVENT } from '../core/constants.js';

/**
 * Validation des messages reçus, selon CONTRACT.md (section 3).
 * Retourne la liste des erreurs ; liste vide = message valide.
 */

export function validatePhiloEvent(ev) {
  if (!ev || typeof ev !== 'object') return ['message vide ou non-objet'];
  const errors = [];
  if (!Number.isInteger(ev.philoId)) errors.push('philoId doit être un entier');
  if (!Object.values(EVENT).includes(ev.event)) errors.push(`event inconnu : ${ev.event}`);
  if (!Number.isInteger(ev.clock)) errors.push('clock doit être un entier');
  if (ev.timestamp !== undefined && Number.isNaN(Date.parse(ev.timestamp))) errors.push('timestamp invalide');
  if (ev.forks !== undefined && !Array.isArray(ev.forks)) errors.push('forks doit être un tableau');
  return errors;
}

export function validateSnapshot(snapshot) {
  if (!snapshot || typeof snapshot !== 'object') return ['snapshot vide ou non-objet'];
  const errors = [];
  if (!Array.isArray(snapshot.philosophers)) errors.push('philosophers doit être un tableau');
  if (!Array.isArray(snapshot.forks)) errors.push('forks doit être un tableau');
  return errors;
}
