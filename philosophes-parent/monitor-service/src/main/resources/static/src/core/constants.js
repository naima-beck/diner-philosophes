/** Types d'événements émis par les philosophes (voir CONTRACT.md, section 2.1). */
export const EVENT = Object.freeze({
  HUNGRY: 'HUNGRY',
  EATING: 'EATING',
  DONE: 'DONE',
});

/** États affichés d'un philosophe. */
export const STATE = Object.freeze({
  THINKING: 'PENSER',
  HUNGRY: 'AVOIR_FAIM',
  EATING: 'MANGER',
});

export const EVENT_TO_STATE = Object.freeze({
  [EVENT.HUNGRY]: STATE.HUNGRY,
  [EVENT.EATING]: STATE.EATING,
  [EVENT.DONE]: STATE.THINKING,
});

/** État de la liaison avec la source de données. */
export const CONNECTION = Object.freeze({
  IDLE: 'idle',
  CONNECTING: 'connecting',
  CONNECTED: 'connected',
  SUSPENDED: 'suspended',
  DISCONNECTED: 'disconnected',
});
