# Le Dîner des Philosophes - Microservices

Système distribué basé sur le problème des philosophes avec Spring Boot, Kafka et ZooKeeper.
Rq : Pour éditer le README, il faut : Faire un clic droit sur README.md > Sélectionner Open With > Choisir Text Editor

## 1. Structure du projet

* `monitor-service/` : Moniteur (consomme Kafka) + dashboard web.
* `philosopher-service/` : Microservice des philosophes : 5 modes (gâtés, superviseur naïf, superviseur avec verrou, protocole à jetons, ZooKeeper) et le Master-Worker.
* `supervisor-service/` : Microservice du superviseur.
* `docker-compose.yml` : Lancement local de tout le système.
* `k8s/` : Déploiement Kubernetes.
* `CONTRACT.md` : Contrat d'interface entre les services (Kafka, HTTP, protocole).
* `docs/` : Rapport du projet (PDF), énoncé du sujet (`enonceProjet.pdf`), `documentation/` (analyse des tests, failles du superviseur, comparaison jetons / ZooKeeper, Master-Worker, guide du protocole à jetons) et `captures/`.
* `.github/workflows/` : Pipeline d'intégration continue GitHub Actions.

### Organisation du code

Chaque service range son code par thème : un dossier par mode ou par responsabilité.
Les tests suivent la même arborescence que le code qu'ils testent.

```
philosopher-service/src/main/java/com/projet/philosopher/
├── PhilosopherServiceApplication.java   point d'entrée Spring Boot
├── common/          commun à tous les modes : choix du mode, état d'un philosophe, numéros des fourchettes
├── events/          publication des événements Kafka (philosopher-events), utilisée par tous les modes
├── free/            §1   philosophes gâtés (mode free)
├── supervisor/      §2, §3.1, §3.2   philosophes qui demandent leurs fourchettes au superviseur
├── zookeeper/       §3.4 verrou distribué Curator, une fourchette = un verrou
├── token/           §3.3 protocole à jetons (horloge de Lamport, cession, RESET)
│   ├── message/     messages échangés entre philosophes (demande, jeton, fin de repas)
│   └── network/     envoi HTTP entre pairs, avec réessais, et routes /protocol/*
└── masterworker/    §5   calculs répartis sur les philosophes
    ├── degrees/     degrés des sommets d'un graphe
    └── reachability/ accessibilité dans un graphe orienté

philosopher-service/src/test/java/com/projet/philosopher/
└── mêmes dossiers, plus benchmark/ (comparaison jetons / ZooKeeper, lancée avec -Dperf=true)

supervisor-service/src/main/java/com/projet/supervisor/
├── SupervisorServiceApplication.java
└── fork/            attribution des fourchettes (avec ou sans verrou)

monitor-service/src/main/java/com/projet/monitor/
├── MonitorServiceApplication.java
├── messaging/       Kafka : lecture des événements, envoi des commandes
├── model/           objets échangés (événements, commandes, vues pour le tableau de bord)
├── state/           état de la table, détection des violations, statistiques
├── service/         orchestration : événement reçu -> état -> diffusion SSE
├── sse/             diffusion en direct vers le navigateur
├── web/             routes HTTP (état, flux SSE, commandes START/STOP/RESET)
└── dev/             faux philosophes pour développer le tableau de bord sans Kafka

monitor-service/src/main/resources/static/src/   tableau de bord (JavaScript)
├── core/            store et reducers (état de l'interface)
├── data/            contrat, validation, sources live (SSE, commandes HTTP)
├── bootstrap/ config/ mocks/
└── ui/              layout, composants (table, historique, statistiques, contrôles, badges), utilitaires
```

---

## 2. Prérequis

* **Java 17+**
* **Maven** (intégré dans Eclipse ou installé en CLI)
* **Docker Desktop** (Engine en cours d'exécution)

---

## 3. Configuration de l'environnement Docker

### Sur macOS
Si la commande `docker` renvoie `command not found`, exécuter :
```bash
echo 'export PATH="$PATH:/Applications/Docker.app/Contents/Resources/bin"' >> ~/.zshrc
source ~/.zshrc
```

### Sur Windows
- Installer Docker Desktop et s'assurer que l'option WSL 2 backend est cochée dans les réglages.

- Ouvrir PowerShell ou un terminal Git Bash.

- Vérifier la détection de Docker :

```bash
docker --version
```

---

## 4. Services et ports

| Service | Port | Rôle | Santé |
|---|---|---|---|
| `monitor-service` | 8080 | Moniteur + dashboard (http://localhost:8080) | `/actuator/health` |
| `philosopher-0` à `philosopher-4` | 8081 | Philosophes (mode choisi par `PHILOSOPHER_MODE`, voir §5) | `/actuator/health` |
| `supervisor-service` | 8090 | Superviseur des fourchettes (sections 2 et 3) | `/actuator/health` |
| `kafka` | 9092 (conteneurs), 29092 (depuis le Mac) | Événements et commandes | — |
| `zookeeper` | 2181 (22181 depuis le Mac) | Utilisé par Kafka, et par les philosophes en mode `zookeeper` (§3.4) | — |

Les variables d'environnement (`PHILO_ID`, `PHILO_COUNT`, `PEERS_URL_TEMPLATE`, `SUPERVISOR_URL`…) sont décrites dans `CONTRACT.md` §1.

---

## 5. Démarrage avec Docker Compose

Avant toute chose, il faut lancer Docker Desktop.

Pour ouvrir le terminal à la racine du projet (Eclipse) :

- Clic droit sur le projet racine philosophes-parent dans le Package Explorer.
- Clique sur Show In > Terminal

Tout lancer (Kafka, ZooKeeper, moniteur, superviseur, 5 philosophes) :

```bash
docker compose up -d --build
```

Le premier démarrage est long (build Maven dans Docker, puis ~1 à 2 min de démarrage des JVM). Kafka doit passer `healthy` avant que les services démarrent :

```bash
docker compose ps                         # tous « Up », kafka « (healthy) »
docker compose logs -f monitor-service    # chaque ligne commence par [nom-du-service]
```

Ouvrir http://localhost:8080 et cliquer sur **Démarrer**.

Vérifier qu'il n'y a jamais deux philosophes sur la même fourchette :

```bash
docker compose logs monitor-service | grep VIOLATION_EXCLUSION_MUTUELLE   # aucune ligne = OK
```

Le compteur `violations` est aussi visible sur le dashboard et dans `curl localhost:8080/api/snapshot`.

### Changer de mode (sections du sujet)

Une seule commande ; seuls les philosophes et le moniteur redémarrent (Kafka reste allumé) :

```bash
PHILOSOPHER_MODE=supervisor docker compose up -d   # free | supervisor | supervisor-lock | token | zookeeper
docker compose up -d                               # retour au mode par défaut : token
```

| Mode | Section | Ce qu'on doit voir sur le dashboard |
|---|---|---|
| `free` | §1 | Plusieurs philosophes mangent en même temps, aucune fourchette prise, 0 violation |
| `supervisor` | §2 | Après quelques secondes, les 5 ont faim et tiennent chacun une fourchette : **interblocage**. RESET débloque |
| `supervisor-lock` | §3.1, §3.2 | Les philosophes mangent sans jamais se bloquer, 0 violation |
| `token` | §3.3 | Protocole à jetons, 0 violation |
| `zookeeper` | §3.4 | Verrous ZooKeeper, les philosophes mangent sans se bloquer, 0 violation |

État des fourchettes vu par le superviseur (modes `supervisor` et `supervisor-lock`) : `curl localhost:8090/forks`.
Verrous ZooKeeper (mode `zookeeper`) : `docker compose exec zookeeper zookeeper-shell localhost:2181 ls -R /diner/forks`.

Master-Worker (§5), degrés d'un graphe, depuis n'importe quel mode : le philosophe appelé devient Master.

```bash
docker compose exec philosopher-0 curl -s -X POST localhost:8081/graph/degrees \
  -H 'Content-Type: application/json' \
  -d '{"nodes":["a","b","c","d"],"edges":[["a","b"],["a","c"],["b","c"],["c","d"]]}'
# {"masterId":1,"degrees":{"a":2,"b":2,"c":3,"d":1}}
```

Accessibilité (§5) dans un graphe orienté : quels sommets peut-on atteindre depuis `a` ?

```bash
docker compose exec philosopher-0 curl -s -X POST localhost:8081/graph/reachable \
  -H 'Content-Type: application/json' \
  -d '{"edges":[["a","b"],["b","c"],["d","a"]],"source":"a"}'
# {"source":"a","reachable":["a","b","c"],"rounds":3,"workers":4,"reassignments":0}
```

Tout éteindre :

```bash
docker compose down
```

---

## 6. Compilation et tests

Pour compiler l'intégralité des modules et exécuter les tests :

```bash
mvn clean verify
```

Le test d'intégration (`TokenProtocolIntegrationTest`) lance Kafka dans Docker avec Testcontainers ; sans Docker, il est ignoré.

Documents du projet :

| Document | Contenu |
|---|---|
| `docs/Rapport_Java_EE_-_Beck_Biette_Le_Poul.pdf` | **Rapport du projet** : architecture, chaque version du philosophe, moniteur, Master-Worker, déploiement, tests et résultats |
| `docs/enonceProjet.pdf` | Énoncé du sujet |
| `docs/documentation/analyse-tests.md` | Stratégie de tests (§4 du sujet) : ce qui est vérifié, ce qui ne l'est pas, limites |
| `docs/documentation/failles-superviseur.md` | Failles du superviseur naïf et sans verrou (§2, §3.1), test qui montre chacune |
| `docs/documentation/comparaison-jetons-zookeeper.md` | Protocole à jetons contre verrous ZooKeeper (§3.4) |
| `docs/documentation/master-worker.md` | Master-Worker (§5) : degrés et accessibilité, partitionnement, pannes, mesures |
| `docs/documentation/LISEZMOI-PROTOCOLE.md` | Guide du code du protocole à jetons (§3.3) : où se trouve chaque partie |
| `docs/captures/` | Captures d'écran du tableau de bord (interblocage du superviseur naïf…) |

---

## 7. Lancer le moniteur depuis l'IDE

Démarrer seulement Kafka et ZooKeeper : `docker compose up -d kafka`

Puis clic droit sur `MonitorServiceApplication.java` > Run As > Java Application.

Dashboard : http://localhost:8080/ — santé : http://localhost:8080/actuator/health

⚠️ Ce moniteur occupe le port 8080 : l'arrêter (bouton rouge dans Eclipse) avant de lancer le compose ou le `port-forward` Kubernetes.

---

## 8. Déploiement Kubernetes (local, Docker Desktop)

Activer Kubernetes dans Docker Desktop (Settings > Kubernetes), puis :

1. Construire les 3 images (depuis la racine). Le compose leur donne déjà les bons noms :
   ```bash
   docker compose build
   ```
   ou une par une : `docker build -t monitor-service:latest -f monitor-service/Dockerfile .` (idem `philosopher-service`, `supervisor-service`). Le `.` final est obligatoire : le build a besoin du `pom.xml` racine.
2. Arrêter le compose pour libérer la mémoire : `docker compose down`
3. Déployer : `kubectl apply -f k8s/diner-deployment.yaml`
4. Attendre que les 9 pods soient `1/1 Running` (2 à 5 min) : `kubectl get pods -w`
5. Accéder au dashboard : `kubectl port-forward svc/monitor-service 8080:8080`, puis http://localhost:8080
6. Tout supprimer : `kubectl delete -f k8s/diner-deployment.yaml`

Après une modification du code : reconstruire l'image, puis `kubectl rollout restart deployment/monitor-service` (ou `statefulset/philosopher`, `deployment/supervisor-service`).

Choix du manifeste :

- **StatefulSet** pour les philosophes : noms stables `philosopher-0..4`, `PHILO_ID` déduit du nom du pod, service headless pour que chacun joigne ses pairs par DNS.
- **startupProbe** : jusqu'à 5 min pour démarrer (JVM lentes), puis liveness et readiness via `/actuator/health/*`.
- **`enableServiceLinks: false`** : sinon Kubernetes injecte `KAFKA_PORT=tcp://...`, que l'image Kafka prend pour sa config et refuse de démarrer.

Avec kind au lieu de Docker Desktop : `kind load docker-image <image>:latest` avant l'étape 3.

---

## 9. Intégration continue

À chaque PR vers `main`, GitHub Actions (`.github/workflows/ci.yml`) :

1. **build-and-test** : compile et lance tous les tests (`mvn verify`) ;
2. **docker-and-deploy** : construit les 3 images, les déploie dans un cluster Kubernetes jetable (kind), attend que tous les pods soient prêts et vérifie `/actuator/health` du moniteur ;
3. sur `main` seulement : publie les images sur `ghcr.io/naima-beck/diner-<service>` (tags `latest` et le hash du commit).

Si `docker-and-deploy` échoue, l'étape « En cas d'échec » affiche l'état des pods et leurs logs.

---

## 10. Dépannage

| Symptôme | Cause | Solution |
|---|---|---|
| `dependency failed to start: container ...kafka` | Kafka pas encore prêt | Relancer `docker compose up -d` ; vérifier que Docker a assez de mémoire (6 Go conseillés) |
| `START` renvoie 500, philosophes figés en `PENSER` | Un moniteur lancé depuis Eclipse occupe le port 8080 et ne voit pas Kafka | Arrêter le moniteur Eclipse |
| Pods Kubernetes qui redémarrent (`RESTARTS` > 0) | Machine trop chargée (compose encore lancé ?) | `docker compose down`, puis `kubectl get pods -w` |
| `ErrImageNeverPull` | Image absente en local | `docker compose build` (étape 1 du §8) |
| `docker build` échoue sur le `pom.xml` parent | Build lancé depuis le dossier du service | Lancer depuis la racine avec `-f <service>/Dockerfile .` |
