# CONTRACT.md : contrat d'interface du projet

> Ce document est la référence commune. Toute modification passe par une pull request relue par les 3 membres.
> Toutes les sections sont validées : implémentées et vérifiées par les tests (`docs/documentation/analyse-tests.md`).

## 1. Vocabulaire et conventions

| Terme | Définition |
|---|---|
| `philoId` | Entier de `1` à `N`. Identifiant d'un philosophe. |
| `forkId` | Entier de `0` à `N-1`. La fourchette `i` est entre `philoId = i+1` et `philoId = i+2` (modulo N : la fourchette `N-1` est entre `N` et `1`). Autrement dit, le philosophe `p` utilise la fourchette `(p-2) mod N` à droite et `p-1` à gauche (voir `ForkAssignment.forksOf`). Exemple N = 5 : philo 1 → [4, 0], philo 2 → [0, 1], philo 5 → [3, 4]. |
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
| `SUPERVISOR_URL` | Adresse du superviseur (sections 2 et 3.1/3.2) | `http://supervisor-service:8090` |
| `ZOOKEEPER_CONNECT` | Adresse de ZooKeeper pour le mode `zookeeper` (section 3.4) | `zookeeper:2181` |
| `SUPERVISOR_LOCK` | Superviseur seulement : `false` retire le verrou (démonstration §3.1) | `true` |
| `PHILOSOPHER_MODE` | Comportement du philosophe, **un seul à la fois** (tableau ci-dessous). Absent : `token`. Valeur inconnue : le philosophe refuse de démarrer | `token` |

Valeurs de `PHILOSOPHER_MODE` :

| Valeur | Section du sujet | Comportement | Responsable |
|---|---|---|---|
| `free` | §1 | Philosophes gâtés : aucune fourchette partagée, tous peuvent manger en même temps | Axelle |
| `supervisor` | §2 | Superviseur naïf : demande sa fourchette de droite, la garde, puis celle de gauche (`/forks/{id}/acquire`). Peut se bloquer | Axelle |
| `supervisor-lock` | §3.1, §3.2 | Demande les deux fourchettes d'un coup, tout ou rien (`/forks/acquire-both`). Ne se bloque jamais | Axelle |
| `token` | §3.3 | Protocole à jetons entre philosophes (§5 de ce contrat) | Naïma |
| `zookeeper` | §3.4 | Un verrou ZooKeeper (Curator) par fourchette, les deux pris dans un ordre fixe (§4.1). Ne se bloque jamais | Antonin |

Le **moniteur lit aussi `PHILOSOPHER_MODE`** : en mode `free`, un `EATING` sans fourchette n'est pas une violation. Avec Docker Compose, le mode vient de la variable `PHILOSOPHER_MODE` (défaut `token`) : `PHILOSOPHER_MODE=supervisor docker compose up -d` ; en Kubernetes, dans la ConfigMap `diner-config`.

En mode `supervisor`, `PHILOSOPHER_SUPERVISOR_BETWEEN_FORKS_MS` (défaut `1000`) fixe la pause entre la 1re et la 2de fourchette. Elle élargit la fenêtre où chacun tient une seule fourchette, pour que l'interblocage arrive vite pendant une démonstration.

Dans le code, chaque mode active ses beans avec `@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.FREE)` (constantes dans `PhilosopherMode.java`). Un mode apporte tout ce dont il a besoin : sa boucle, son écoute des commandes START / STOP / RESET (§2.2), ses routes. Tous les modes publient les mêmes événements (§2.1) : le moniteur et le dashboard fonctionnent sans changement.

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
| `heldForks` | int[] | oui | Fourchettes **détenues par ce philosophe** juste après l'événement. `[]` pour `HUNGRY` et `DONE`, deux valeurs pour `EATING`. Exceptions : `[]` pour `EATING` en mode `free` ; en mode `supervisor`, un second `HUNGRY` porte la 1re fourchette obtenue |

Règles :
- Cycle strict par philosophe : `HUNGRY` puis `EATING` puis `DONE` puis `HUNGRY`... En mode `supervisor`, `HUNGRY` peut être émis deux fois de suite (avant puis après la 1re fourchette) : le moniteur garde l'heure du premier pour mesurer l'attente.
- Un philosophe publie `DONE` **avant** de rendre ses fourchettes, et attend que Kafka l'ait reçu (dans tous les modes, jetons compris) : un voisin ne peut pas annoncer `EATING` avec une fourchette encore déclarée par lui.
- `EATING` n'est émis que lorsque le philosophe détient bien ses deux fourchettes.
- **Pourquoi `heldForks` et pas l'état global ?** Un philosophe d'un système distribué ne connaît pas l'état des autres. Le **monitor-service** reconstruit l'état global des fourchettes à partir des `heldForks` de chacun, puis l'envoie au navigateur au format ci-dessous (section 3).
- Si deux philosophes déclarent la même fourchette en même temps, le moniteur doit le signaler dans ses logs (`VIOLATION_EXCLUSION_MUTUELLE`). C'est un excellent contrôle automatique pour les tests de concurrence.

### 2.2 Commande : `philosopher-commands`

```json
{ "command": "START" }
{ "command": "RESET", "gen": 1763491200000 }
```

| `command` | Effet attendu |
|---|---|
| `START` | Démarre (ou reprend) la boucle penser, avoir faim, manger |
| `STOP` | Suspend après le repas en cours (ne coupe jamais un philosophe qui mange) |
| `RESET` | Arrête, remet l'horloge à 0, libère les fourchettes, renvoie à l'état `PENSER`. Porte `gen` (voir 5.10) |

`gen` n'existe que sur `RESET`. Il est fixé par le **monitor-service** : heure du RESET en millisecondes, forcée strictement croissante. Un `RESET` dont le `gen` est inférieur ou égal à celui déjà traité est ignoré (Kafka peut livrer deux fois).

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
  "stats": { "totalMeals": 0, "maxWait": 0, "violations": 0 },
  "mode": "token"
}
```

`mode` est le `PHILOSOPHER_MODE` lu par le moniteur ; le dashboard l'affiche en haut (section du sujet et nom du mode).

**`philo-event`** : un par événement Kafka, enrichi par le moniteur.

```json
{
  "philoId": 2, "event": "EATING", "clock": 46,
  "timestamp": "2026-10-25T18:42:00.123Z",
  "forks": [ { "id": 0, "holder": 2 }, { "id": 1, "holder": 2 }, { "id": 2, "holder": null } ],
  "violations": 0
}
```

`violations` est le total des violations depuis le dernier `RESET` : le compteur du dashboard suit sans attendre un nouveau `snapshot`. Le champ `forks` est l'état global **reconstruit par le moniteur** (c'est ce que lit `app.js`). `state` vaut `PENSER`, `AVOIR_FAIM` ou `MANGER`.


## 4. Sections 2, 3.1 et 3.2 : superviseur (bloc A)

Le superviseur détient l'état des N fourchettes. Les philosophes l'interrogent en HTTP.

| Méthode | Route | Corps | Réponse |
|---|---|---|---|
| POST | `/forks/{forkId}/acquire` | `{ "philoId": 2 }` | `200 {"granted": true}` ou `409 {"granted": false, "holder": 3}` ; `400` si `forkId` hors de `0..N-1` |
| POST | `/forks/{forkId}/release` | `{ "philoId": 2 }` | `200` ; `403` si ce philosophe n'est pas le détenteur |
| POST | `/forks/acquire-both` | `{ "philoId": 2, "forks": [1, 2] }` | `200 {"granted": true}` ou `409 {"granted": false, "holder": 3}` (**tout ou rien**, pour la version avec verrou 3.2) ; `400` si `forks` n'a pas deux valeurs distinctes de `0..N-1` |
| GET | `/forks` | | `[{ "id": 0, "holder": 2 }, ...]` |

Les philosophes de cette phase publient les mêmes événements Kafka que partout ailleurs (section 2.1). Toutes les routes sont exécutées sous `synchronized` : vérifier puis réserver se fait sans qu'une autre requête puisse s'intercaler. Pour le §3.1, `SUPERVISOR_LOCK=false` retire ce verrou : deux requêtes simultanées peuvent alors obtenir la même fourchette (démontré par `ForkControllerTest`). Sur `RESET`, chaque philosophe rend lui-même ses fourchettes ; le superviseur n'écoute pas Kafka.

### 4.1 Section 3.4 : verrou distribué ZooKeeper

Même boucle de philosophe que `supervisor-lock` (mêmes événements Kafka, même `RESET`), mais sans superviseur : la fourchette `i` est un verrou Curator `InterProcessMutex` sur le nœud `/diner/forks/i` du ZooKeeper déjà utilisé par Kafka (`zookeeper.connect`, défaut `zookeeper:2181`).

- **Exclusion mutuelle** : prendre le verrou crée un nœud éphémère séquentiel ; seul le plus petit numéro détient la fourchette, les autres attendent dans l'ordre d'arrivée (verrou équitable).
- **Pas d'interblocage** : les deux fourchettes sont toujours prises **la plus petite d'abord**. Personne ne tient une grande fourchette en attendant une petite, donc pas d'attente circulaire.
- **Panne** : session ZooKeeper de 20 s. Si un philosophe tombe, ses nœuds éphémères sont supprimés à l'expiration de sa session et ses fourchettes redeviennent libres. (Avec les jetons, §5, un jeton détenu par un philosophe tombé est perdu.)
- Attente maximale de 300 ms par tentative ; la boucle réessaie, ce qui laisse un `RESET` être pris en compte vite.
- **Limite** : un philosophe figé plus longtemps que sa session (machine saturée) perd ses verrous sans le savoir ; un autre peut alors prendre la même fourchette. Observé une fois sous Docker avec une charge de 20 et une session de 10 s. Log `SESSION_PERDUE`. La parade complète serait un jeton de clôture (fencing token).

## 5. Section 3.3 : protocole à jetons

### 5.1 Nom et principe

**Protocole à jetons avec demandes diffusées, ordonnées par horloge de Lamport.** Ce n'est pas Ricart-Agrawala (où chaque pair donne une *permission* et où il n'y a pas de jeton). On reprend de Ricart-Agrawala l'ordre total des demandes `(ts, philoId)`, et on y ajoute des jetons uniques (un par fourchette) qui circulent entre les philosophes.

- Chaque fourchette `Fi` a **un seul jeton**. Au démarrage, le philosophe `philoId = p` détient le jeton de la fourchette `p-1` (le philosophe 1 détient `F0`, le philosophe 2 détient `F1`, etc.).
- Pas de coordinateur : les philosophes se parlent en HTTP (routes de 5.4).
- Un philosophe mange **uniquement** s'il détient physiquement les deux jetons de ses fourchettes.
- Toute demande est **diffusée à tous les autres philosophes** : chacun connaît donc toutes les demandes en attente et sait à qui donner un jeton qu'il détient.

### 5.2 Règle d'attribution des deux fourchettes

La demande contient la liste `forks` des deux fourchettes voulues (le protocole accepte deux fourchettes quelconques). Dans la simulation, le philosophe `philoId = p` demande `{(p-2) mod N, p-1}` : ce sont les deux fourchettes qui l'entourent (§1). Le philosophe 1 demande `{N-1, 0}`, le philosophe 2 demande `{0, 1}`, ce qui est cohérent avec `heldForks` de la section 2.1.

**Règle de priorité (ordre total)** : la demande `(ts, philoId)` la plus petite passe d'abord (comparaison de `ts`, puis de `philoId` en cas d'égalité).

**Règle de cession** : un philosophe qui détient le jeton de `f` et ne mange pas le donne à l'auteur de la **plus petite demande en attente qui contient `f`**. S'il est lui-même l'auteur de cette demande, il le garde.

### 5.3 Données et horloge

Variables locales de chaque philosophe :

| Variable | Rôle |
|---|---|
| `clock` | Horloge de Lamport locale |
| `state` | `PENSER`, `AVOIR_FAIM` ou `MANGER` (mêmes noms que le moniteur) |
| `myReq` | Ma demande en cours `(ts, forks)`, ou `null`. **`ts` est figé au moment où j'ai faim et ne change plus jusqu'à la fin du repas** |
| `tokens[f]` | `{held: bool, epoch: int}` : je détiens le jeton de `f` ? `epoch` = nombre de transferts déjà vus pour ce jeton |
| `known[p]` | Dernière demande en attente connue du philosophe `p` : `(ts, forks)` |
| `lastDone[p]` | Plus grand `ts` de demande de `p` déjà terminée (sert à ignorer les messages en retard) |

Horloge : chaque message **envoyé** fait `clock = clock + 1` puis porte `ts = clock`. Chaque message **reçu** fait `clock = max(clock, ts_reçu) + 1`. Chaque événement Kafka (section 2.1) porte la valeur de `clock` à cet instant. La priorité compare **uniquement le `ts` de la demande** (figé), jamais `clock` : sinon l'ordre changerait à chaque message reçu.

### 5.4 Routes

Toutes répondent `202` tout de suite (le traitement se fait ensuite, sous verrou local). `400` si le corps est invalide. `409` si le message a un `gen` plus récent que celui du destinataire (voir 5.10). Les trois messages portent `gen` (absent = `0`).

| Méthode | Route | Corps | Rôle |
|---|---|---|---|
| POST | `/protocol/request` | `{ "from": 2, "ts": 17, "forks": [0, 1], "gen": 5 }` | Diffusion d'une demande à tous les autres |
| POST | `/protocol/token` | `{ "from": 3, "forkId": 0, "epoch": 4, "ts": 21, "gen": 5 }` | Transfert du jeton de `forkId` au philosophe appelé |
| POST | `/protocol/release` | `{ "from": 2, "reqTs": 17, "ts": 30, "gen": 5 }` | Diffusion de fin de repas : la demande `(from, reqTs)` est terminée, tout le monde l'oublie |
| GET | `/protocol/state` | | `{ "philoId", "clock", "state", "myReq", "tokens", "epochs", "known" }` (debug et tests) |

Une demande, un jeton ou une fin de repas reçus **deux fois** ne changent rien (idempotence, voir 5.5). Identifiants : demande et release = `(from, ts)` ; jeton = `(forkId, epoch)`.

### 5.5 Algorithme (tout est exécuté sous un verrou local, un message à la fois)

```
avoirFaim():                            // fin de la réflexion
    clock++ ; state = AVOIR_FAIM
    myReq = (ts = clock, forks = fourchettesVoulues())
    known[moi] = myReq
    Kafka : HUNGRY (heldForks = [])
    diffuser POST /protocol/request {moi, myReq.ts, myReq.forks} à tous les autres
        (retransmis toutes les 2 s tant que state == AVOIR_FAIM)
    evaluer()

surRequest(from, ts, forks):
    clock = max(clock, ts) + 1
    si ts <= lastDone[from] ou (known[from] existe et known[from].ts >= ts) : ignorer   // doublon ou retard
    known[from] = (ts, forks)          // remplace une demande plus ancienne du même philosophe
    evaluer()

surToken(from, f, epoch, ts):
    clock = max(clock, ts) + 1
    si epoch <= tokens[f].epoch : ignorer                                                // doublon
    tokens[f] = {held: true, epoch: epoch}
    si state == PENSER : renvoyer POST /protocol/release {moi, lastDone[moi], clock} à `from`
        // on m'envoie un jeton alors que je ne demande rien : ma vieille demande traîne chez lui (release perdue)
        // sans cela, deux demandes « fantômes » pourraient se renvoyer le jeton sans fin
    evaluer()

surRelease(from, reqTs, ts):
    clock = max(clock, ts) + 1
    lastDone[from] = max(lastDone[from], reqTs)
    si known[from] existe et known[from].ts <= reqTs : supprimer known[from]
    evaluer()

evaluer():
    si state == MANGER : retour                       // on ne coupe jamais un repas
    pour chaque f tel que tokens[f].held :
        m = plus petite demande (ts, p) de known qui contient f
        si m existe et m.p != moi : ceder(f, m.p)     // même si j'ai faim : je perds l'arbitrage
    si state == AVOIR_FAIM et je détiens les deux jetons de myReq.forks :
        manger()

ceder(f, vers):
    tokens[f].held = false ; tokens[f].epoch++
    clock++ ; envoyer POST /protocol/token {moi, f, tokens[f].epoch, clock} à vers
        (retransmis jusqu'à réponse 202)

manger():
    state = MANGER ; Kafka : EATING (heldForks = myReq.forks)

finDeRepas():
    state = PENSER ; Kafka : DONE (heldForks = [])
    lastDone[moi] = myReq.ts ; supprimer known[moi] ; r = myReq ; myReq = null
    clock++ ; diffuser POST /protocol/release {moi, r.ts, clock} à tous les autres
    evaluer()                                         // donne les jetons aux demandeurs en attente
```

**Le perdant n'a rien à redemander.** Sa demande `(ts, forks)` est déjà connue de tous, avec son `ts` d'origine (il ne perd donc pas sa place). Dès que le jeton cédé est libre (fin du repas de celui qui l'a reçu), son détenteur l'envoie à la plus petite demande en attente, qui sera de nouveau la sienne ou une plus ancienne. La retransmission périodique de `request` couvre une demande perdue.

**Philosophe suspendu (`STOP`) :** il ne devient plus affamé, mais il **continue de répondre aux messages du protocole** et de céder ses jetons. Sinon il bloquerait tout le monde.

### 5.6 Timeouts, retransmissions, pannes

- Chaque appel sortant : timeout **2 s**, **3 tentatives** avec attente croissante (200 ms, 400 ms, 800 ms) comme au §7.
- Au-delà : on continue d'essayer toutes les 5 s tant que le message est utile (`request` tant que `AVOIR_FAIM`, `token` et `release` jusqu'à un `202`). Chaque philosophe a une file d'envoi par pair, pour qu'un pair lent ne ralentisse pas les autres.
- Un jeton en cours d'envoi est considéré comme **non détenu** par l'expéditeur : personne ne peut le croire à deux endroits (priorité à la sûreté).
- Une `release` perdue se corrige d'elle-même : la prochaine demande du même philosophe (plus grand `ts`) remplace l'ancienne dans `known`.
- **Limite connue :** si un philosophe qui détient un jeton tombe définitivement, ce jeton est perdu et les demandeurs de cette fourchette attendent. Pas de régénération de jeton (elle demanderait un consensus). C'est un point de comparaison avec ZooKeeper (section 3.4).

### 5.7 Propriétés et arguments

- **Exclusion mutuelle.** Il n'existe qu'un jeton par fourchette, et il n'est cédé que si son détenteur ne mange pas. Donc deux philosophes ne peuvent pas manger avec la même fourchette. Les `epoch` empêchent un doublon de jeton retardé de le faire revivre.
- **Pas d'interblocage.** Les demandes sont totalement ordonnées. Soit `R*` la plus petite demande en attente. Tout détenteur d'un jeton qui la concerne (et qui ne mange pas) le lui cède, car `R*` est la plus petite pour ses deux fourchettes. Un détenteur qui mange finit en temps fini. `R*` obtient donc ses deux jetons et mange. Il n'y a pas de cycle d'attente, car chaque cession se fait vers une demande plus petite.
- **Pas de famine, équité.** Le `ts` d'une demande est figé. Une fois sa diffusion reçue par tous, tout philosophe qui demande ensuite obtient un `ts` plus grand (règle de Lamport). Les demandes qui peuvent passer avant elle sont donc celles déjà en attente (au plus `N-1`, un philosophe n'ayant qu'une demande à la fois) ou diffusées en même temps. Une demande est ainsi dépassée au plus `N-1` fois, ce qui donne une attente bornée. Cette preuve suppose que les messages finissent par arriver (d'où les retransmissions de 5.6).

### 5.8 Exemples

**Conflit à 2 (N = 5).** P1 veut `{4, 0}` et P2 veut `{0, 1}`. Ils se disputent `F0`, détenue par P1. Tous deux ont faim avec `clock = 0` : `ts = 1` chacun, donc `(1, P1) < (1, P2)`.
1. P1 et P2 diffusent leur demande. P1 garde `F0` : sa demande est la plus petite pour `F0`.
2. P5 est en train de penser et détient `F4` : il la donne à P1 (seule demande pour `F4`). P1 a `F4` et `F0` : il **mange**.
3. P2 attend `F0` : P1 mange, il ne cède rien. À la fin du repas, P1 diffuse `release`, puis `evaluer()` cède `F0` à P2 (plus petite demande restante pour `F0`).
4. P2 a `F0` et `F1` : il mange. Il n'y a eu ni interblocage ni inversion de priorité.

**Conflit à 3 (N = 3), cas classique d'interblocage.** P1 veut `{2, 0}`, P2 veut `{0, 1}`, P3 veut `{1, 2}`. Chacun détient sa fourchette (`F0`, `F1`, `F2`) : sans protocole, chacun attend celle d'un autre pour toujours. Tous ont faim en même temps : `ts = 1`, donc l'ordre est P1 < P2 < P3.
1. `F2` est à P3 : la plus petite demande pour `F2` est celle de P1, donc P3 **perd l'arbitrage et cède `F2` à P1**, bien qu'il ait faim. P1 a `F2` et `F0` : il mange.
2. P2 garde `F1` (la plus petite demande pour `F1` est la sienne). P3 n'a plus rien mais sa demande `(1, P3)` est connue de tous.
3. Fin du repas de P1 : `F0` va à P2 (plus petite demande), `F2` va à P3. P2 a `F0` et `F1` : il mange.
4. Fin du repas de P2 : `F1` va à P3. P3 a `F1` et `F2` : il mange. Ordre `P1, P2, P3` : le plus ancien passe d'abord et personne ne reste bloqué.

### 5.9 Ce que les tests vérifient (correspondance point par point : `docs/documentation/analyse-tests.md` §2)

- `request` reçue deux fois, ou en retard (`ts <= lastDone`) : rien ne change. `token` avec `epoch` déjà vu : ignoré.
- Détenteur de jeton qui pense : cède immédiatement à la plus petite demande. Détenteur qui mange : ne cède pas, et cède à la fin du repas.
- Égalité de `ts` : le plus petit `philoId` gagne.
- Le scénario à 3 philosophes de 5.8 se termine, dans l'ordre attendu.
- Jamais deux `EATING` avec la même fourchette dans les événements Kafka (le moniteur le signale par `VIOLATION_EXCLUSION_MUTUELLE`).
- Pair lent ou indisponible : retransmission, pas de blocage des autres philosophes.

### 5.10 Génération (`gen`) et `RESET`

**Problème :** un jeton envoyé juste avant un `RESET` peut arriver juste après. Le destinataire, qui a déjà remis ses jetons à leur place de départ, en aurait alors un en trop : deux philosophes croiraient détenir la même fourchette.

**Règle :** chaque philosophe garde `gen`, le numéro du dernier `RESET` traité (`0` au démarrage). Il le met dans chaque message qu'il envoie. À la réception, **avant toute autre chose** (même l'horloge) :

| `gen` du message | Réaction | Réponse |
|---|---|---|
| plus petit que le mien | message d'avant le `RESET` : ignoré | `202` (l'expéditeur arrête de l'envoyer) |
| égal | traitement normal | `202` |
| plus grand | l'expéditeur a déjà reçu un `RESET` que je n'ai pas encore traité | `409` : il réessaie (5.6), le message passera après mon `RESET` |

**Pourquoi le moniteur fixe `gen` :** si chaque philosophe comptait ses `RESET` lui-même, un philosophe redémarré repartirait à 0 et serait désynchronisé pour toujours. Avec l'heure du `RESET` fixée par le moniteur, tout le monde a le même `gen`, même après un redémarrage du moniteur.

**Limite :** un philosophe redémarré a `gen = 0` jusqu'au prochain `RESET` : ses messages sont ignorés par les autres. Après le redémarrage d'un philosophe, faire `RESET` (ses jetons sont de toute façon perdus, voir 5.6).

### 5.11 Points encore ouverts
- Délais de retransmission (2 s, 5 s) à ajuster selon les tests.
- Besoin éventuel d'un champ `to` dans `/protocol/token` si le routage change.

## 6. Section 5 : Master-Worker (bloc C)

Il n'y a **pas de service dédié** : le Master et les Workers sont des **philosophes** (énoncé : un philosophe joue le rôle de Master, les autres sont Workers). Les routes ci-dessous sont donc exposées par `philosopher-service` (port 8081), et le rôle est choisi au démarrage de chaque calcul.

- **Master** : le philosophe qui reçoit la demande de calcul. Il découpe le graphe, envoie une tâche à chaque Worker, collecte et fusionne les résultats.
- **Workers** : les autres philosophes, adresses via `PEERS_URL_TEMPLATE`.

| Méthode | Route | Rôle qui la sert | Corps | Réponse |
|---|---|---|---|---|
| POST | `/graph/degrees` | Master (celui qui reçoit l'appel) | `{ "nodes": ["a", ...], "edges": [["a","b"], ...] }` | `200 {"masterId": 1, "degrees": {"a": 3, ...}}` ; `503` si une tâche n'a pu être rendue par aucun Worker |
| POST | `/graph/reachable` | Master (celui qui reçoit l'appel) | `{ "nodes": [..] (facultatif), "edges": [["a","b"], ...] (orientées), "source": "a" }` | `200 {"source": "a", "reachable": ["a", ...], "rounds": 3, "workers": 4, "reassignments": 0}` ; `400` si la source est inconnue ou une arête invalide |
| POST | `/graph/reach/load` | Worker | `{ "key": "job-partition", "edges": [[u,v], ...] }` | `200` |
| POST | `/graph/reach/expand` | Worker | `{ "key": "job-partition", "frontier": ["u", ...] }` | `200 {"neighbors": ["v", ...]}` ; `404` si la partition est inconnue |
| POST | `/graph/reach/drop` | Worker | `{ "jobId": "job" }` | `200` |
| POST | `/tasks` | Worker | `{ "taskId": "t-12", "partition": 3, "nodes": [..], "edges": [[u,v], ...], "masterUrl": "http://philosopher-0:8081" }` | `202` |
| POST | `/results` | Master | `{ "taskId": "t-12", "degrees": { "u": 3, "v": 1 } }` | `200` |
| GET | `/health` | tous | | `200` |

Règles :
- `taskId` est unique et sert à l'idempotence : un résultat reçu deux fois pour la même tâche est ignoré (relance après timeout).
- Relance : si un Worker refuse la connexion ou ne rend pas son résultat en 2 s, la tâche part au Worker **suivant**, jusqu'à 3 Workers. Le Master attend au plus 3 × (2 s d'envoi + 2 s de calcul) + 1 s = 13 s.
- Une boucle `[u, u]` compte 2 dans le degré de `u`.
- Chaque arête est attribuée à **une seule** partition (celle du nœud source), pour éviter le double comptage.
- Un philosophe peut être Master pour un calcul et Worker pour un autre ; le calcul ne doit pas bloquer son cycle penser/avoir faim/manger.

## 7. Santé, logs et erreurs

- Tous les services exposent `GET /actuator/health` (probes Kubernetes).
- Format des logs : `[service] philoId=2 clock=46 event=EATING message...`. Les traces d'exécution demandées dans l'énoncé viennent de là.
- Codes d'erreur HTTP : `400` message invalide, `403` action non autorisée, `409` conflit (fourchette occupée), `503` service indisponible.
- Tous les appels HTTP sortants ont un **timeout** (2 s par défaut) et un nombre de tentatives borné (3, avec attente croissante).

## 8. Gestion du contrat

- Version du contrat : `1.5` (1.5 : mode `zookeeper` (§4.1) ; accessibilité `/graph/reachable` (§6) ; le mode se choisit par la variable `PHILOSOPHER_MODE` dans Docker Compose ; champs SSE ajoutés `mode` (snapshot) et `violations` (philo-event). 1.4 : le moniteur lit `PHILOSOPHER_MODE` ; second `HUNGRY` en mode `supervisor` ; `DONE` avant de rendre les fourchettes ; `400` du superviseur ; route `/graph/degrees`, `masterUrl` et relance vers un autre Worker, §6. 1.3 : `PHILOSOPHER_MODE` remplace `PHILOSOPHER_PROTOCOL_ENABLED` ; un seul mode actif. 1.2 : champ `gen` sur `RESET` et sur les trois messages du protocole, réponse `409`, §5.10. 1.1 : §5 réécrit. `/protocol/release` porte `reqTs` au lieu de `forkId`, `/protocol/token` porte `epoch`. Le brouillon 3.3 est supprimé. Ajout : règle anti-fantôme à la réception d'un jeton, `epochs` dans `/protocol/state`, variable `PHILOSOPHER_PROTOCOL_ENABLED`). Toute modification incompatible incrémente la version et est annoncée à l'équipe.
- Les tests d'intégration vérifient ce contrat (schéma JSON des événements, codes de retour).
- Répartition des responsabilités : bloc A (sections 4), bloc B (section 5), bloc C (section 6, dans `philosopher-service`), plateforme et moniteur (sections 1, 2, 3, 7).
