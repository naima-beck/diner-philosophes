# Dashboard du Dîner des Philosophes (frontend)

Interface de supervision du `monitor-service`. HTML, JavaScript natif (modules ES) et Tailwind via CDN : aucune étape de build.

## Lancer

Aucun outil à installer. Les modules ES ne fonctionnent pas en double-cliquant sur `index.html` (`file://`) : la page doit être servie en HTTP.

- **Avec le projet** : copier le contenu de ce dossier dans `monitor-service/src/main/resources/static/`, lancer le `monitor-service` (`mvn spring-boot:run`) et ouvrir `http://localhost:8080`.
- **Sans backend (maquette seule)** : extension « Live Server » de VS Code, ou `python3 -m http.server 5173` dans ce dossier puis `http://localhost:5173`.

## Structure

```
frontend/
├── index.html                  coquille vide : <div id="app"> + un script
├── assets/                     images (avatars, assiettes, fourchette, bulles)
└── src/
    ├── app.js                  point d'entrée : appelle bootstrap()
    ├── bootstrap/              SEUL endroit qui branche les couches entre elles
    │   ├── bootstrap.js          source -> validation -> reducers -> store -> UI
    │   └── createDataLayer.js    choisit mock ou réel selon les flags ENV
    ├── config/
    │   └── env.js                flags d'environnement (+ surcharge par l'URL)
    ├── core/                   logique pure, sans DOM ni réseau
    │   ├── constants.js          événements, états, états de connexion
    │   ├── stateConfig.js        libellé / couleur / image par état
    │   ├── reducers.js           (état, message) -> nouvel état
    │   └── store.js              store observable minimal
    ├── data/                   tout ce qui vient du monde réel
    │   ├── contract.js           types partagés avec le backend (documentation)
    │   ├── validation.js         contrôle des messages selon CONTRACT.md
    │   └── live/
    │       ├── sseSource.js      flux SSE du monitor-service
    │       └── httpCommands.js   POST /api/command/*
    ├── mocks/                  TOUT ce qui est factice (supprimable)
    │   ├── index.js              faux backend : même interface que data/live
    │   ├── mockSimulator.js      simulation des philosophes (exclusion mutuelle respectée)
    │   └── mockData.js           données de départ
    └── ui/                     affichage uniquement
        ├── mountUi.js            assemble les composants
        ├── layout/appLayout.js   grille et emplacements (slots)
        ├── utils/                dom.js, renderOnChange.js
        └── components/
            ├── table/            table ronde : géométrie, philosophe, assiette, fourchette, bulle
            ├── history/          journal d'événements
            ├── stats/            statistiques
            ├── controls/         boutons Démarrer / Suspendre / Réinitialiser
            └── status/           pastille de connexion
```

## Règles de dépendances

| Dossier | Peut importer | Ne doit jamais importer |
|---|---|---|
| `core/` | rien | `data`, `mocks`, `ui` |
| `data/` | `core` | `mocks`, `ui` |
| `mocks/` | `core` | `data`, `ui` |
| `ui/` | `core` | `data`, `mocks` |
| `bootstrap/` | tout | |

Conséquences : on peut supprimer `mocks/` sans casser le mode réel et changer un composant sans toucher au réseau.

## Flags d'environnement

Valeurs par défaut dans `src/config/env.js`. Pour tester **sans modifier le fichier** (donc sans gêner les autres), surcharge dans l'URL :

```
http://localhost:8080/?DATA_SOURCE=sse&COMMAND_TARGET=http&DEBUG_LOG=true
```

| Flag | Valeurs | Défaut | Rôle |
|---|---|---|---|
| `DATA_SOURCE` | `mock` / `sse` | `mock` | Origine des événements |
| `COMMAND_TARGET` | `mock` / `http` | `mock` | Cible des boutons |
| `MOCK_AUTOSTART` | `true` / `false` | `true` | La simulation démarre seule |
| `MOCK_TICK_MS` | entier ≥ 200 | `4000` | Cadence de la simulation |
| `VALIDATE_EVENTS` | `true` / `false` | `true` | Rejette les messages non conformes (warning en console) |
| `DEBUG_LOG` | `true` / `false` | `false` | Journalise chaque message en console |

`STREAM_URL`, `COMMAND_BASE_URL` et `MAX_HISTORY` se modifient dans `env.js`.

## Ajouter une brique

- **Nouveau composant** : créer `ui/components/<nom>/<nom>.js` qui exporte `mountX(slot)` retournant `{ render(state) }`, ajouter un slot dans `layout/appLayout.js`, l'ajouter dans `mountUi.js`.
- **Nouvelle source de données** : créer un module dans `data/` qui expose `{ start({onSnapshot, onEvent, onStatus}), stop() }`, puis la brancher dans `bootstrap/createDataLayer.js` avec un nouveau flag.
- **Nouveau type d'événement** : `core/constants.js`, `core/reducers.js`, `data/validation.js`, puis `CONTRACT.md`.
