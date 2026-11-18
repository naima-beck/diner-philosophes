/**
 * Données factices de départ. Tout ce qui est "faux" vit dans le dossier mocks/.
 * Fonction (et non constante) : chaque appel retourne des objets neufs.
 */
export function createInitialMockData() {
  return {
    philosophers: [
      { id: 1, name: 'Hannah Arendt', state: 'PENSER', clock: 12, avatar: 'assets/philo-1.png' },
      { id: 2, name: 'Angela Davis', state: 'MANGER', clock: 45, avatar: 'assets/philo-2.png' },
      { id: 3, name: 'Hypatie d\'Alexandrie', state: 'AVOIR_FAIM', clock: 23, avatar: 'assets/philo-3.png' },
      { id: 4, name: 'Platon', state: 'PENSER', clock: 15, avatar: 'assets/philo-6.png' },
      { id: 5, name: 'Aristote', state: 'MANGER', clock: 34, avatar: 'assets/philo-5.png' },
    ],
    // La fourchette i est entre le philosophe d'index i et celui d'index i+1
    forks: [
      { id: 0, holder: 2 },
      { id: 1, holder: 2 },
      { id: 2, holder: null },
      { id: 3, holder: 5 },
      { id: 4, holder: 5 },
    ],
    history: [
      { seq: 1, philoId: 1, name: 'Hannah Arendt', event: 'DONE', clock: 12, avatar: 'assets/philo-1.png' },
      { seq: 2, philoId: 3, name: 'Hypatie d\'Alexandrie', event: 'HUNGRY', clock: 23, avatar: 'assets/philo-3.png' },
      { seq: 3, philoId: 2, name: 'Angela Davis', event: 'EATING', clock: 45, avatar: 'assets/philo-2.png' },
    ],
  };
}
