# CONTRACT.md : contrat d'interface du projet

> Ce document est la référence commune. Toute modification passe par une pull request relue par les 3 membres.
> Les sections marquées **[À VALIDER B]** sont une proposition de départ : le responsable du protocole distribué (bloc B) peut les ajuster, à condition de prévenir les autres.

## 1. Vocabulaire et conventions

| Terme | Définition |
|---|---|
| `philoId` | Entier de `1` à `N`. Identifiant d'un philosophe. |
| `forkId` | Entier de `0` à `N-1`. La fourchette `i` est entre le philosophe d'index `i+1` et celui d'index `i+2` (index = `philoId - 1`).Philosophe d’index k, fourchette k-1 à droite, k à gauche |
| `clock` | Horloge logique de Lamport **locale** au philosophe. Entier croissant. Non comparable entre philosophes. |
| `timestamp` | Heure réelle (UTC, ISO 8601) de l'émission. Sert uniquement aux mesures de durée (temps d'attente). |
| `seq` | Ordre d'arrivée au moniteur. Attribué par le monitor-service, jamais par les philosophes. |

Noms de services (aussi les noms DNS dans Docker et Kubernetes) :

| Service | Nom | Port |
|---|---|---|
| Moniteur + dashboard | `monitor-service` | 8080 |
| Philosophe n° i | `philosopher-<i-1>` (StatefulSet), ex. `philosopher-0` pour `philoId=1` | 8081 |
| Superviseur (sections 2 et 3.1/3.2) | `supervisor-service` | 8090 |

Variables d'environnement communes à tous les services :

| Variable | Rôle | Exemple |
|---|---|---|
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | Adresse Kafka | `kafka:9092` (conteneur), `localhost:29092` (IDE) |
| `PHILO_ID` | Id du philosophe (déduit du nom du pod en Kubernetes) | `3` |
| `PHILO_COUNT` | Nombre N de philosophes | `5` |
| `PEERS_URL_TEMPLATE` | Modèle d'adresse des pairs | `http://philosopher-{index}:8081` |

## 2. Kafka

| Topic | Clé du message | Producteurs | Consommateurs | Partitions |
|---|---|---|---|---|
| `philosopher-events` | `philoId` (string) | philosophes | monitor-service | 3 |
| `philosopher-commands` | `all` ou `philoId` | monitor-service | philosophes | 1 |

La clé `philoId` garantit que les événements d'un même philosophe restent **dans l'ordre**. Il n'y a **aucun ordre garanti entre philosophes** : c'est normal, c'est pourquoi le moniteur attribue `seq`.

### 2.1 Événement : `philosopher-events`

```json
{
  "philoId": 2,
  "event": "EATING",
  "clock": 46,
  "timestamp": "2026-10-25T18:42:00.123Z",
  "heldForks": [0, 1]
}
```

| Champ | Type | Obligatoire | Règle |
|---|---|---|---|
| `philoId` | int | oui | |
| `event` | string | oui | `HUNGRY`, `EATING` ou `DONE` |
| `clock` | int | oui | Incrémentée à chaque événement émis (et à chaque réception de message, règle de Lamport) |
| `timestamp` | string | oui | UTC, ISO 8601 avec millisecondes |
| `heldForks` | int[] | oui | Fourchettes **détenues par ce philosophe** juste après l'événement. `[]` pour `HUNGRY` et `DONE`, deux valeurs pour `EATING` |

Règles :
- Cycle strict par philosophe : `HUNGRY` puis `EATING` puis `DONE` puis `HUNGRY`...
- `EATING` n'est émis que lorsque le philosophe détient bien ses deux fourchettes.
- **Pourquoi `heldForks` et pas l'état global ?** Un philosophe d'un système distribué ne connaît pas l'état des autres. Le **monitor-service** reconstruit l'état global des fourchettes à partir des `heldForks` de chacun, puis l'envoie au navigateur au format ci-dessous (section 3).
- Si deux philosophes déclarent la même fourchette en même temps, le moniteur doit le signaler dans ses logs (`VIOLATION_EXCLUSION_MUTUELLE`). C'est un excellent contrôle automatique pour les tests de concurrence.

### 2.2 Commande : `philosopher-commands`

```json
{ "command": "START" }
```

| `command` | Effet attendu |
|---|---|
| `START` | Démarre (ou reprend) la boucle penser, avoir faim, manger |
| `STOP` | Suspend après le repas en cours (ne coupe jamais un philosophe qui mange) |
| `RESET` | Arrête, remet l'horloge à 0, libère les fourchettes, renvoie à l'état `PENSER` |

## 3. monitor-service vers navigateur (SSE)

| Méthode | Route | Description |
|---|---|---|
| GET | `/api/stream` | Flux SSE (`text/event-stream`) |
| POST | `/api/command/start` | Publie `START` sur `philosopher-commands` |
| POST | `/api/command/stop` | Publie `STOP` |
| POST | `/api/command/reset` | Publie `RESET` et vide l'historique du moniteur |
| GET | `/api/historique` | Dernier historique en JSON (secours si SSE indisponible) |

Deux types d'événements SSE.

**`snapshot`** : envoyé à chaque connexion et reconnexion.

```json
{
  "philosophers": [
    { "id": 1, "name": "Hannah Arendt", "state": "PENSER", "clock": 12, "avatar": "assets/philo-1.png" }
  ],
  "forks": [ { "id": 0, "holder": 2 }, { "id": 1, "holder": 2 }, { "id": 2, "holder": null } ],
  "history": [ { "seq": 1, "philoId": 1, "name": "Hannah Arendt", "event": "DONE", "clock": 12, "avatar": "assets/philo-1.png" } ],
  "stats": { "totalMeals": 0, "maxWait": 0 }
}
```

**`philo-event`** : un par événement Kafka, enrichi par le moniteur.

```json
{
  "philoId": 2, "event": "EATING", "clock": 46,
  "timestamp": "2026-10-25T18:42:00.123Z",
  "forks": [ { "id": 0, "holder": 2 }, { "id": 1, "holder": 2 }, { "id": 2, "holder": null } ]
}
```

Le champ `forks` est l'état global **reconstruit par le moniteur** (c'est ce que lit `app.js`). `state` vaut `PENSER`, `AVOIR_FAIM` ou `MANGER`.


## 3.3 Protocole à jetons (Algorithme de Ricart-Agrawala)

1. Variables d'état (Ce que chaque philosophe doit stocker en mémoire)
philoId : Son identifiant unique (de 0 à 4).

localClock : Son horloge de Lamport (un entier qui démarre à 0).

state : Son état actuel (THINKING, HUNGRY, ou EATING).

tokens : L'état physique de ses deux fourchettes/jetons (ex: Gauche=Possédé, Droite=Prêté).

requestQueue : Une liste d'attente locale pour stocker les demandes de ses voisins.

2. Règle absolue de l'horloge (Lamport)
À chaque fois qu'un philosophe envoie ou reçoit un message HTTP, il doit mettre à jour son horloge :localClock = Math.max(localClock, receivedClock) + 1

3. Le cycle de vie d'un repas (L'algorithme)
Étape A : Avoir faim (Demander les jetons)
Quand le philosophe a faim, il passe à l'état HUNGRY. Il incrémente son horloge, et envoie un POST /protocol/request avec son (localClock, philoId) à ses deux voisins pour leur demander leurs jetons.

Étape B : Recevoir une demande (L'Arbitrage)
Quand un philosophe reçoit un POST /protocol/request d'un voisin :

Si le philosophe est THINKING : Il s'en fiche, il envoie immédiatement le jeton demandé via POST /protocol/token.

Si le philosophe est EATING : Il garde le jeton pour finir son repas, et ajoute la demande du voisin dans sa requestQueue.

Si le philosophe est aussi HUNGRY (Conflit !) : On compare les horloges.

Priorité au plus ancien : Celui qui a le plus petit localClock gagne.

Égalité : En cas d'horloges identiques, le plus petit philoId gagne.

Si le récepteur perd l'arbitrage, il cède son jeton (POST /protocol/token). S'il gagne, il garde son jeton et met le voisin dans sa requestQueue.

Étape C : Manger
Le philosophe ne passe à l'état EATING que lorsqu'il possède physiquement les deux jetons. Dès qu'il mange, il envoie son nouvel état au Monitor via Kafka.

Étape D : Finir de manger
Le philosophe repasse à l'état THINKING. Il regarde immédiatement sa requestQueue. S'il y a des voisins en attente, il leur envoie les jetons (POST /protocol/token) et vide sa file d'attente.

## 4. Sections 2, 3.1 et 3.2 : superviseur (bloc A)

Le superviseur détient l'état des N fourchettes. Les philosophes l'interrogent en HTTP.

| Méthode | Route | Corps | Réponse |
|---|---|---|---|
| POST | `/forks/{forkId}/acquire` | `{ "philoId": 2 }` | `200 {"granted": true}` ou `409 {"granted": false, "holder": 3}` |
| POST | `/forks/{forkId}/release` | `{ "philoId": 2 }` | `200` ; `403` si ce philosophe n'est pas le détenteur |
| POST | `/forks/acquire-both` | `{ "philoId": 2, "forks": [1, 2] }` | `200 {"granted": true}` ou `409` (**tout ou rien**, pour la version avec verrou 3.2) |
| GET | `/forks` | | `[{ "id": 0, "holder": 2 }, ...]` |

Les philosophes de cette phase publient les mêmes événements Kafka que partout ailleurs (section 2.1).

## 5. Section 3.3 : protocole à jetons **[À VALIDER B]**

Chaque philosophe `Pi` gère la fourchette `Fi` et possède initialement son jeton. Pas de coordinateur. Les philosophes communiquent en HTTP, avec des timeouts et des retransmissions.

| Méthode | Route | Corps | Rôle |
|---|---|---|---|
| POST | `/protocol/request` | `{ "from": 2, "ts": 17, "forks": [1, 2] }` | Diffusion d'une demande horodatée (Lamport). Le récepteur la mémorise et met à jour son horloge |
| POST | `/protocol/token` | `{ "from": 3, "forkId": 3, "ts": 21 }` | Transfert du jeton d'une fourchette |
| POST | `/protocol/release` | `{ "from": 2, "forkId": 1, "ts": 30 }` | Notification de fin de repas (utile à la mémorisation des files) |
| GET | `/protocol/state` | | État interne : horloge, jetons détenus, file des demandes (pour le debug et les tests) |

Règles à respecter dès le départ (le détail de l'arbitrage est du ressort du bloc B) :
- **Idempotence** : un message reçu deux fois (retransmission) ne doit rien casser. Chaque message porte `(from, ts)`, qui sert d'identifiant unique.
- **Ordre total** : en cas de demandes concurrentes, la priorité va au plus petit couple `(ts, philoId)`.
- Une réponse HTTP rapide (`202`) suffit : le traitement lourd ne bloque pas l'appelant.
- Aucun philosophe ne mange sans détenir **physiquement** les deux jetons.

## 6. Section 5 : Master-Worker (bloc C) **[À VALIDER C]**

Il n'y a **pas de service dédié** : le Master et les Workers sont des **philosophes** (énoncé : un philosophe joue le rôle de Master, les autres sont Workers). Les routes ci-dessous sont donc exposées par `philosopher-service` (port 8081), et le rôle est choisi au démarrage de chaque calcul.

- **Master** : le philosophe qui reçoit la demande de calcul. Il découpe le graphe, envoie une tâche à chaque Worker, collecte et fusionne les résultats.
- **Workers** : les autres philosophes, adresses via `PEERS_URL_TEMPLATE`.

| Méthode | Route | Rôle qui la sert | Corps | Réponse |
|---|---|---|---|---|
| POST | `/tasks` | Worker | `{ "taskId": "t-12", "partition": 3, "nodes": [..], "edges": [[u,v], ...] }` | `202` |
| POST | `/results` | Master | `{ "taskId": "t-12", "degrees": { "u": 3, "v": 1 } }` | `200` |
| GET | `/health` | tous | | `200` |

Règles :
- `taskId` est unique et sert à l'idempotence : un résultat reçu deux fois pour la même tâche est ignoré (relance après timeout).
- Chaque arête est attribuée à **une seule** partition (celle du nœud source), pour éviter le double comptage.
- Un philosophe peut être Master pour un calcul et Worker pour un autre ; le calcul ne doit pas bloquer son cycle penser/avoir faim/manger.

## 7. Santé, logs et erreurs

- Tous les services exposent `GET /actuator/health` (probes Kubernetes).
- Format des logs : `[service] philoId=2 clock=46 event=EATING message...`. Les traces d'exécution demandées dans l'énoncé viennent de là.
- Codes d'erreur HTTP : `400` message invalide, `403` action non autorisée, `409` conflit (fourchette occupée), `503` service indisponible.
- Tous les appels HTTP sortants ont un **timeout** (2 s par défaut) et un nombre de tentatives borné (3, avec attente croissante).

## 8. Gestion du contrat

- Version du contrat : `1.0`. Toute modification incompatible incrémente la version et est annoncée à l'équipe.
- Les tests d'intégration vérifient ce contrat (schéma JSON des événements, codes de retour).
- Répartition des responsabilités : bloc A (sections 4), bloc B (section 5), bloc C (section 6, dans `philosopher-service`), plateforme et moniteur (sections 1, 2, 3, 7).
