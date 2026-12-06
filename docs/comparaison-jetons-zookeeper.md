# Jetons (§3.3) ou verrous ZooKeeper (§3.4) : comparaison

Les deux solutions garantissent l'exclusion mutuelle sur les fourchettes, sans interblocage. Elles le font de façon opposée : les jetons répartissent la décision entre les philosophes ; ZooKeeper la confie à un service de coordination extérieur.

## Principe

| | Jetons (`PHILOSOPHER_MODE=token`) | ZooKeeper (`PHILOSOPHER_MODE=zookeeper`) |
|---|---|---|
| Qui décide | Les philosophes entre eux : un jeton par fourchette circule ; la demande la plus ancienne `(ts, philoId)` l'obtient | ZooKeeper : un verrou `InterProcessMutex` (Curator) par fourchette, nœud `/diner/forks/i` |
| Exclusion mutuelle | Un seul jeton par fourchette ; il n'est cédé que si son détenteur ne mange pas ; `epoch` contre les doublons | Un seul nœud éphémère séquentiel « le plus petit » par verrou |
| Pas d'interblocage | Demandes totalement ordonnées (Lamport) : la plus petite obtient toujours ses deux jetons | Les deux fourchettes sont prises dans un ordre fixe, la plus petite d'abord : pas d'attente circulaire |
| Équité | Une demande est dépassée au plus N−1 fois (CONTRACT.md §5.7) | Chaque verrou est équitable (file d'attente dans l'ordre d'arrivée), mais pas l'ensemble : un philosophe peut tenir sa première fourchette et attendre la seconde pendant que d'autres mangent |
| Code | `TokenProtocol` : environ 350 lignes, avec horloge, cession, générations, anti-fantôme | `ZooKeeperForkClient` : environ 100 lignes ; la difficulté est dans ZooKeeper |

## Messages par repas

| | Jetons | ZooKeeper |
|---|---|---|
| Formule | 2(N−1) + 2 : demande diffusée (N−1), jusqu'à 2 jetons reçus, fin annoncée (N−1) | Par fourchette : création du nœud, lecture des enfants (et une surveillance s'il faut attendre), suppression. Environ 6 à 8 requêtes, **quel que soit N** |
| N = 3 (mesuré) | **6,1** messages HTTP par repas (test d'intégration : 223 repas) | — |
| N = 5 (mesuré) | **10,6** | ~6 à 8 (théorie) |
| N = 10 (mesuré) | **20,8** | ~6 à 8 (théorie) |
| Évolution avec N | Linéaire : chaque demande va à tout le monde | Constante par philosophe, mais tout passe par le même service |

## Pannes : la vraie différence

| Panne | Jetons | ZooKeeper |
|---|---|---|
| Un philosophe tombe **en tenant une fourchette** | **Le jeton est perdu** : ses voisins attendent pour toujours. Le régénérer demanderait un consensus (limite connue, CONTRACT.md §5.6) | Sa session expire (20 s), ZooKeeper supprime ses nœuds éphémères : **la fourchette est libérée toute seule**. Test : `ZooKeeperForkClientTest#philosopheTombeEnTenantUneFourchette_saSessionExpireEtLaFourchetteSeLibere` |
| Un philosophe **lent** (pause de la JVM, machine saturée) | Rien ne se passe : il garde ses jetons, les autres attendent un peu | Si la pause dépasse la session, ZooKeeper croit qu'il est mort et **donne sa fourchette à un autre, alors qu'il mange encore**. Observé une fois sous Docker (charge de 20, session de 10 s). La parade complète est un jeton de clôture (*fencing token*) vérifié par la ressource |
| Le coordinateur tombe | Il n'y en a pas | Plus personne ne peut prendre de fourchette. En production, ZooKeeper tourne en ensemble de 3 ou 5 serveurs (majorité) pour éviter ce point unique |
| Message perdu ou en double | Géré par le protocole : retransmission, `epoch`, `lastDone` | Géré par ZooKeeper (TCP, sessions) |

## Mesures dans les mêmes conditions

`ComparaisonJetonsZooKeeperPerfTest` (lancer avec `-Dperf=true`) : réflexion de 100 à 400 ms, repas de 100 à 300 ms, 20 s par mesure, sans Docker. Jetons : le vrai `TokenProtocol`, réseau en mémoire avec 1 ms de latence par message. ZooKeeper : la vraie boucle et `ZooKeeperForkClient`, un vrai serveur ZooKeeper dans la JVM.

| Solution | N | Repas / min | Attente moyenne | Attente max | Repas par philosophe | Messages / repas | Violations |
|---|---|---|---|---|---|---|---|
| Jetons | 5 | 471 | 180 ms | 860 ms | 30 à 33 | 10,6 | 0 |
| ZooKeeper | 5 | 516 | 124 ms | 473 ms | 34 à 35 | — | 0 |
| Jetons | 10 | 1011 | 147 ms | 771 ms | 32 à 36 | 20,8 | 0 |
| ZooKeeper | 10 | 999 | 139 ms | 752 ms | 29 à 37 | — | 0 |

Ce qu'on en tire :
- **Débit et attente proches.** ZooKeeper est un peu meilleur à N = 5 ; à N = 10, les deux se valent.
- **Messages : la formule se vérifie.** 10,6 messages par repas à N = 5 et 20,8 à N = 10, pour 2(N−1) + 2 = 10 et 20 en théorie (le surplus vient des retransmissions). Les jetons coûtent de plus en plus cher quand la table grandit ; ZooKeeper coûte toujours à peu près le même nombre de requêtes, mais elles vont toutes au même serveur.
- **Équité.** À N = 10, l'écart entre philosophes est plus grand avec ZooKeeper (29 à 37 repas) qu'avec les jetons (32 à 36). C'est ce que prévoit la théorie : chaque verrou ZooKeeper est équitable, mais pas l'ensemble des deux fourchettes, alors que les jetons servent la demande la plus ancienne.
- Limite de la mesure : un seul tirage de 20 s par ligne ; les écarts de quelques pourcents ne sont pas significatifs.

### Sous Docker (5 philosophes)

| | Jetons | ZooKeeper |
|---|---|---|
| Repas | 87 | 113 en 90 s |
| Attente maximale | 9,0 s | 3,4 s |
| Violations | **0** | 0 en fonctionnement normal ; 1 pendant une saturation de la machine (session perdue, voir plus haut) |

Ces chiffres-là ne sont **pas comparables** entre eux : la mesure des jetons a été faite sur une machine saturée (charge de 34, la fenêtre prévue de 2 minutes a duré 7 minutes). Seules les violations comptent ici : 0 dans les deux cas, en fonctionnement normal.

## Conclusion

- **Les jetons** n'ont besoin d'aucun service extérieur et respectent l'esprit du §3.3 (aucun superviseur central), mais toute la difficulté est dans notre code : ordre des demandes, doublons, retransmissions, RESET. Et la panne d'un détenteur de jeton n'a pas de solution simple.
- **ZooKeeper** rend le code du philosophe très court et règle la panne d'un philosophe grâce aux nœuds éphémères. En échange, il ajoute un composant à déployer, à surveiller et à répliquer, et il confond « lent » et « mort » : c'est la limite classique des verrous à bail.
- Pour un vrai système, on prendrait un outil éprouvé comme ZooKeeper, avec des jetons de clôture. Concevoir son propre protocole reste le meilleur moyen de comprendre ce que l'outil fait pour nous.
