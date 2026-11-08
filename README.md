# Le Dîner des Philosophes - Microservices

Système distribué basé sur le problème des philosophes avec Spring Boot, Kafka et ZooKeeper.
Rq : Pour éditer le README, il faut : Faire un clic droit sur README.md > Sélectionner Open With > Choisir Text Editor

## 1. Structure du projet

* `philosopher-service/` : Microservice des philosophes.
* `supervisor-service/` : Microservice du superviseur.
* `docker-compose.yml` : Fichier de déploiement de l'infrastructure locale.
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

## 4. Démarrage de l'infrastructure locale

Avant toute chose, il faut lancer Docker Desktop. 

Ensuite pour ouvrir le termianl à la source, il faut : 

- Clic droit sur le projet racine philosophes-parent dans le Package Explorer.

- Clique sur Show In > Terminal


```bash
docker compose up -d
```

Pour vérifier que Kafka et ZooKeeper tournent correctement :

```bash
docker compose ps
```

Pour éteindre l'infrastructure :

```bash
docker compose down
```
---

## 5. Compilation et tests
Pour compiler l'intégralité des modules et exécuter les tests :

```bash
mvn clean verify
``

## 6. Lancer le front

Clique droit sur MonitorServiceApplication.java > Run as > Java application 

Accessible à cette adresse : 
http://localhost:8080/


## Déploiement Kubernetes (Local)
1. Compiler les images : 
   - `docker build -t monitor-service:latest -f monitor-service/Dockerfile .`
   - `docker build -t philosopher-service:latest -f philosopher-service/Dockerfile .`
2. Lancer l'infrastructure : `kubectl apply -f k8s/diner-deployment.yaml`
3. Accéder au dashboard : `kubectl port-forward svc/monitor-service 8080:8080`

