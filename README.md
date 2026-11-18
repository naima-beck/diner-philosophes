# Le Dîner des Philosophes - Microservices

Système distribué basé sur le problème des philosophes avec Spring Boot, Kafka et ZooKeeper.
Rq : Pour éditer le README, il faut : Faire un clic droit sur README.md > Sélectionner Open With > Choisir Text Editor

## 1. Structure du projet

* `monitor-service/` : Moniteur (consomme Kafka) + dashboard web.
* `philosopher-service/` : Microservice des philosophes (dont le protocole à jetons, voir `LISEZMOI-PROTOCOLE.md`).
* `supervisor-service/` : Microservice du superviseur.
* `docker-compose.yml` : Lancement local de tout le système.
* `k8s/` : Déploiement Kubernetes.
* `CONTRACT.md` : Contrat d'interface entre les services (Kafka, HTTP, protocole).
* `.github/workflows/` : Pipeline d'intégration continue GitHub Actions.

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

## 4. Démarrage avec Docker Compose

Avant toute chose, il faut lancer Docker Desktop.

Pour ouvrir le terminal à la racine du projet (Eclipse) :

- Clic droit sur le projet racine philosophes-parent dans le Package Explorer.
- Clique sur Show In > Terminal

Tout lancer (Kafka, ZooKeeper, moniteur, superviseur, 5 philosophes) :

```bash
docker compose up -d --build
```

Vérifier que tout tourne, puis suivre les logs (chaque ligne commence par `[nom-du-service]`) :

```bash
docker compose ps
docker compose logs -f monitor-service
```

Vérifier qu'il n'y a jamais deux philosophes sur la même fourchette :

```bash
docker compose logs monitor-service | grep VIOLATION_EXCLUSION_MUTUELLE   # aucune ligne = OK
```

Tout éteindre :

```bash
docker compose down
```

---

## 5. Compilation et tests

Pour compiler l'intégralité des modules et exécuter les tests :

```bash
mvn clean verify
```

---

## 6. Lancer le front depuis l'IDE

Démarrer seulement Kafka et ZooKeeper : `docker compose up -d kafka`

Puis clic droit sur `MonitorServiceApplication.java` > Run As > Java Application.

Dashboard : http://localhost:8080/ — santé : http://localhost:8080/actuator/health

---

## 7. Déploiement Kubernetes (local)

1. Construire les images (depuis la racine) :
   ```bash
   docker build -t monitor-service:latest     -f monitor-service/Dockerfile .
   docker build -t philosopher-service:latest -f philosopher-service/Dockerfile .
   docker build -t supervisor-service:latest  -f supervisor-service/Dockerfile .
   ```
2. Déployer : `kubectl apply -f k8s/diner-deployment.yaml`
3. Attendre : `kubectl get pods -w` (tous `Running` et `1/1`)
4. Accéder au dashboard : `kubectl port-forward svc/monitor-service 8080:8080`
5. Tout supprimer : `kubectl delete -f k8s/diner-deployment.yaml`

Avec Docker Desktop (Kubernetes activé), les images locales sont visibles directement (`imagePullPolicy: Never`). Avec kind : `kind load docker-image <image>:latest` avant l'étape 2.

---

## 8. Intégration continue

À chaque PR vers `main`, GitHub Actions :

1. compile et lance tous les tests (`mvn verify`) ;
2. construit les 3 images Docker ;
3. les déploie dans un cluster Kubernetes jetable (kind) et vérifie que tous les pods démarrent ;
4. sur `main` seulement : publie les images sur `ghcr.io` (GitHub Packages).
