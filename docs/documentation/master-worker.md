# Master-Worker (§5) : mesures et accessibilité

## Mesures de performance

Calcul des degrés d'un graphe aléatoire (10 fois plus d'arêtes que de sommets), médiane de 5 exécutions
après 2 tours de chauffe. Master et Workers tournent dans la même JVM et se parlent en vrai HTTP sur
localhost, avec les mêmes routes que `philosopher-service` (`/tasks`, `/results`).
Machine : Intel Core i5-5257U, 2 cœurs physiques (4 logiques). Mesuré le 6 décembre 2026.

| Arêtes | Calcul local (ms) | 1 Worker (ms) | 2 Workers (ms) | 4 Workers (ms) | 8 Workers (ms) |
|---|---|---|---|---|---|
| 10 000 | 6 | 35 | 24 | 25 | 41 |
| 100 000 | 28 | 156 | 152 | 141 | 224 |
| 300 000 | 74 | 545 | 406 | 457 | 402 |

Pour refaire les mesures :

```bash
mvn -pl philosopher-service test -Dtest=MasterWorkerPerfTest -Dperf=true
```

**Ce que montrent ces chiffres.**

- Le calcul réparti est 5 à 7 fois plus lent que le calcul local. Compter les degrés ne coûte qu'une
  addition par arête : le temps part dans la sérialisation JSON et le transfert des arêtes, qui coûtent
  bien plus que le calcul lui-même.
- Passer de 1 à 2 Workers fait gagner 25 à 30 % sur les grands graphes : les Workers désérialisent leurs
  partitions en parallèle. Au-delà, le gain disparaît, car la machine n'a que 2 cœurs physiques.
- Le Master-Worker devient utile quand le calcul par arête est cher (par exemple compter les triangles),
  ou quand le graphe est déjà réparti sur les machines et n'a pas à être envoyé.

## Tolérance aux pannes

Si un Worker refuse la connexion ou ne rend pas son résultat en 2 s, le Master renvoie la tâche au Worker
suivant, jusqu'à 3 Workers différents. Si le premier Worker était seulement lent et répond quand même,
son résultat arrive en double : le `taskId` le fait ignorer, les degrés ne sont pas comptés deux fois.
Test : `MasterWorkerTest.workerTombe_laTacheEstRelanceeSurUnAutreWorker`.

## Accessibilité dans un graphe : parallélisation

**Implémentée** pour le graphe orienté : `ReachabilityService`, route `POST /graph/reachable`, tests dans `ReachabilityTest`.

Question : depuis un sommet `s`, quels sommets peut-on atteindre ?

### Graphe orienté : parcours en largeur par niveaux

Chaque Worker possède une partie des sommets, avec leurs arêtes sortantes (même découpage que pour
les degrés : une arête va au Worker de son sommet source).

1. Le Master tient l'ensemble `visités` et la `frontière`, au départ `{s}`.
2. À chaque tour, il envoie à chaque Worker les sommets de la frontière qui lui appartiennent.
3. Chaque Worker renvoie leurs voisins.
4. Le Master retire les sommets déjà visités ; ce qui reste forme la nouvelle frontière.
5. On s'arrête quand la frontière est vide : `visités` contient les sommets accessibles.

Il faut autant de tours que la plus grande distance depuis `s`. Chaque tour coûte un message par Worker.
Les tours sont synchrones : le Master attend tous les Workers avant le tour suivant.

Dans l'implémentation, chaque Worker reçoit sa partition une seule fois (`/graph/reach/load`), puis seulement
les sommets de la frontière à chaque tour (`/graph/reach/expand`) : les arêtes ne voyagent pas à chaque tour.

**Pannes.** Étendre une frontière est une fonction pure : mêmes sommets, mêmes voisins. On peut donc la
redemander sans risque de compter deux fois. Si un Worker ne répond pas (refus ou plus de 2 s), sa partition
est rechargée sur le Worker suivant ; si plus aucun ne répond, le Master l'étend lui-même. Le résultat reste
exact, seul le temps augmente. Vérifié par `ReachabilityTest` : même résultat qu'un parcours local avec 1, 2
et 4 Workers, avec un Worker qui tombe en plein calcul, et sans aucun Worker.

**Limites du parallélisme.** Le nombre de tours dépend de la forme du graphe (une longue chaîne de 1 000
sommets demande 1 000 tours, chacun avec un aller-retour réseau), pas de sa taille. Le calcul n'est rentable
que si le graphe est large et peu profond, et si chaque partition est assez grosse pour couvrir le coût des messages.

### Graphe non orienté : composantes connexes en un seul tour

Chaque Worker calcule les composantes de ses propres arêtes avec une structure union-find, puis renvoie
la liste des paires (sommet, représentant). Le Master fusionne ces forêts avec son propre union-find.
Les sommets accessibles depuis `s` sont ceux qui ont le même représentant que `s`. Un seul aller-retour
suffit, quelle que soit la taille du graphe.
