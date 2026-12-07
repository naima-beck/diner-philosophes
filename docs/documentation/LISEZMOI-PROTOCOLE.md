# Protocole à jetons : code à ajouter (CONTRACT.md §5)

Tout est dans le paquet `philosopher-service/src/main/java/com/projet/philosopher/token/` (sous-dossiers `message/` et `network/`). Aucun fichier existant d'Axelle n'est modifié.

## Où mettre quoi
- Copier le dossier `philosopher-service/src/` dans le dépôt (main + test).
- Remplacer `philosopher-service/pom.xml` : seul ajout = `spring-boot-starter-actuator` (`/actuator/health`, CONTRACT §7).
- Remplacer `CONTRACT.md` par celui de ce zip (v1.1 + règle anti-fantôme). À passer en pull request (relue par les 3).

## Le flag (comme `monitor.fake-philosophers.enabled`)
- `env.js` ne concerne que le dashboard (mock / sse). Pour le Java, le même principe est un flag Spring.
- `PHILOSOPHER_MODE=token` (valeur par défaut, ou `philosopher.mode=token`) charge tout le protocole. Avec un autre mode (`free`, `supervisor`…), rien du protocole n'est chargé, la version d'Axelle reste intacte.
- Côté moniteur : mettre `MONITOR_FAKE_PHILOSOPHERS_ENABLED=false` quand les vrais philosophes tournent.
- Variables lues : `PHILO_ID`, `PHILO_COUNT`, `PEERS_URL_TEMPLATE` (défaut `http://philosopher-{index}:8081`). En local sur une machine : `http://localhost:{port}` (`{port}` = 8081 + index) avec `SERVER_PORT=8081..8085`.
- Durées (optionnelles) : `philosopher.think.min-ms/max-ms`, `philosopher.eat.min-ms/max-ms`.

## Les classes
| Classe | Rôle |
|---|---|
| `TokenProtocol` | Le cœur (Java pur, sans Spring) : horloge, jetons, demandes connues, règle de cession |
| `ProtocolPeers`, `ProtocolEvents` | Interfaces : envoi aux pairs, publication des événements |
| `HttpProtocolPeers` | Envoi HTTP : deux files par pair, 3 tentatives puis toutes les 5 s, annulées au RESET |
| `KafkaProtocolEvents` | Publie HUNGRY / EATING / DONE (clé = philoId), dans l'ordre, sans bloquer le cœur |
| `ProtocolController` | `/protocol/request`, `/token`, `/release` (202), `/state`, 400 si invalide |
| `TokenProtocolConfig` | Crée les beans si le flag est actif, retransmission de la demande toutes les 2 s |
| `TokenPhilosopherLoop`, `PhilosopherCommandListener` | Boucle penser / faim / manger et START / STOP / RESET |

Si Axelle a déjà la boucle de la section 1, elle peut l'appeler : `becomeHungry()`, `awaitEating(ms)`, `finishMeal()`.

## Ce qui a été vérifié
- `TokenProtocol` compile et ses 16 tests passent (JUnit 5 : 13 unitaires dont les deux exemples du §5.8, et 3 simulations aléatoires avec ordre de livraison quelconque, doublons et pertes de demandes/release, 800 exécutions).
- La simulation a trouvé un vrai défaut dans ma première version : deux demandes « fantômes » (release perdue) pouvaient se renvoyer un jeton sans fin. Corrigé (règle anti-fantôme, `onToken`) et ajouté au contrat.
- **Pas vérifié :** les classes Spring (HTTP, Kafka, config, boucle). Elles passent un contrôle de types sur des stubs, mais je n'ai pas pu lancer Maven (pas d'accès à Maven Central). À faire : `mvn clean verify`, puis lancer 5 philosophes avec `docker compose`.

## Limites connues
- `RESET` : à envoyer quand le système est au repos (STOP puis RESET). Les messages encore en vol d'avant le RESET ne sont pas filtrés (champ `gen` prévu au §5.10, pas implémenté).
- Si un philosophe qui détient un jeton tombe pour de bon, ce jeton est perdu (voir §5.6).
- Pas de Dockerfile `philosopher-service` (le manifeste Kubernetes attend `/app.jar`).
