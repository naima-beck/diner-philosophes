import { STATE, EVENT } from './constants.js';

const THINKING = { label: 'Penser', textColor: 'text-slate-600', stateImg: 'penser' };
const EATING = { label: 'Manger', textColor: 'text-emerald-600', stateImg: 'manger' };
const HUNGRY = { label: 'Avoir faim', textColor: 'text-amber-600', stateImg: 'faim' };
const UNKNOWN = { label: 'Inconnu', textColor: 'text-gray-600', stateImg: 'penser' };

const BY_KEY = {
  [STATE.THINKING]: THINKING,
  [EVENT.DONE]: THINKING,
  [STATE.EATING]: EATING,
  [EVENT.EATING]: EATING,
  [STATE.HUNGRY]: HUNGRY,
  [EVENT.HUNGRY]: HUNGRY,
};

/**
 * Configuration visuelle d'un état (PENSER...) ou d'un événement (HUNGRY...).
 * @param {string} key
 */
export function getStateConfig(key) {
  return BY_KEY[key] ?? UNKNOWN;
}
