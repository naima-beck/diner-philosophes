/**
 * Types partagés avec le backend (voir CONTRACT.md, section 3).
 * Fichier de documentation uniquement : aucun code exécuté.
 *
 * @typedef {Object} Philosopher
 * @property {number} id
 * @property {string} name
 * @property {'PENSER'|'AVOIR_FAIM'|'MANGER'} state
 * @property {number} clock        horloge logique locale
 * @property {string} avatar
 *
 * @typedef {Object} Fork
 * @property {number} id
 * @property {number|null} holder  philoId du détenteur, ou null si libre
 *
 * @typedef {Object} PhiloEvent    SSE "philo-event"
 * @property {number} philoId
 * @property {'HUNGRY'|'EATING'|'DONE'} event
 * @property {number} clock
 * @property {string} [timestamp]  ISO 8601 UTC
 * @property {Fork[]} [forks]      état global reconstruit par le monitor-service
 *
 * @typedef {Object} Snapshot      SSE "snapshot"
 * @property {Philosopher[]} philosophers
 * @property {Fork[]} forks
 * @property {Object[]} [history]
 * @property {{totalMeals:number, maxWait:number}} [stats]
 *
 * Interface d'une SOURCE de données (live ou mock) :
 *   start({ onSnapshot, onEvent, onStatus }) / stop()
 *
 * Interface des COMMANDES (live ou mock) :
 *   start(), stop(), reset()  -> chacune retourne une Promise
 */
export {};
