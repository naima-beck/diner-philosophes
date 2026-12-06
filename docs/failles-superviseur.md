# Superviseur : failles et tests qui les montrent (§2, §3.1, §3.2)

Lancer : `mvn -pl supervisor-service,philosopher-service test`.

| Faille | Version concernée | Ce qui se passe | Test qui le montre | Correction |
|---|---|---|---|---|
| **Interblocage** | §2, superviseur naïf (`supervisor`) | Chaque philosophe prend sa fourchette de droite, puis attend celle de gauche, qui est la droite de son voisin. Les 5 attendent pour toujours. | `SupervisorPhilosopherLoopTest#modeNaif_interblocageQuandChacunTientSaFourchetteDeDroite` ; capture `docs/captures/interblocage-superviseur-naif.png` | Demander les deux fourchettes d'un coup (`supervisor-lock`), ou les prendre dans un ordre fixe (`zookeeper`) |
| **Aucun contrôle de cohérence** | §2 | Le superviseur accorde une fourchette sans savoir si le philosophe pourra manger : il garde une fourchette inutile pendant qu'il attend l'autre. | Même test : après l'interblocage, les 5 fourchettes sont prises et personne ne mange | Tout ou rien (`/forks/acquire-both`) |
| **Course « vérifier puis réserver »** | §3.1, sans verrou (`SUPERVISOR_LOCK=false`) | Deux threads du serveur web lisent « libre » pour la même fourchette avant que l'un d'eux ne la réserve : elle est accordée à deux philosophes. | `ForkControllerTest#sansVerrou_deuxPhilosophesObtiennentLaMemeFourchette` (5 threads × 50 000 demandes) | Section critique `synchronized` (§3.2) |
| (contrôle) | §3.2, avec verrou | Même charge, jamais deux voisins avec la même fourchette, toutes rendues à la fin. | `ForkControllerTest#acquireBoth_concurrence_jamaisDeuxVoisinsEnMemeTemps` ; `SupervisorPhilosopherLoopTest#modeVerrou_pasDInterblocageNiDeViolation` | — |
| **Superviseur = point unique de défaillance** | §2, §3 | S'il tombe, plus personne ne mange ; s'il redémarre, il oublie qui tient quoi. | Non testé automatiquement (limite) | Protocole à jetons (§3.3) ou ZooKeeper répliqué (§3.4) |

## Limites

- Un test de concurrence peut montrer une course, jamais prouver qu'il n'y en a pas : 0 violation sur 250 000 demandes n'est pas une preuve. Une preuve demanderait une vérification formelle (par exemple un modèle TLA+ de la section critique).
- La course du §3.1 se voit facilement dans un test (millions d'appels en mémoire), presque jamais en vrai sous Docker : les requêtes HTTP sont trop espacées. C'est exactement ce qui la rend dangereuse.
