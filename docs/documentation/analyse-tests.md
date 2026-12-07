# Stratégie de tests et analyse des résultats (§4 du sujet)

Tout se lance avec `mvn test` (122 tests ; plus 2 mesures de performance ignorées par défaut, à lancer avec `-Dperf=true` : Master-Worker et comparaison jetons / ZooKeeper). Le test d'intégration Kafka a besoin de Docker ; sans Docker, il est ignoré. La CI GitHub Actions lance tout à chaque pull request.

## 1. Ce qui est testé, par catégorie du sujet

| § du sujet | Tests | Ce qu'ils vérifient |
|---|---|---|
| **4.1 Unitaires (JUnit 5 + Mockito)** | `TokenProtocolMockitoTest` (13), `TokenPhilosopherLoopMockitoTest` (3), `ProtocolControllerWebMvcTest` (7), `TokenProtocolTest` (13), `TokenProtocolGenerationTest` (5) | Demandes horodatées (horloge de Lamport, retransmission), gestion des jetons (cession, priorité, doublons), attribution et libération (DONE publié et reçu par Kafka **avant** la cession), erreurs (messages invalides refusés sans effet, codes HTTP 400 et 409, génération ancienne ignorée). Le réseau et Kafka sont simulés par Mockito. |
| **4.2 Intégration** | `TokenProtocolIntegrationTest` | 3 vrais philosophes Spring Boot, chacun sur son port, qui se parlent en HTTP, avec un vrai Kafka lancé par **Testcontainers**. Commandes START, STOP et RESET par Kafka ; format JSON exact des événements (CONTRACT.md §2.1) ; diffusion des demandes ; transfert des jetons ; cycle et horloge de chaque philosophe ; exclusion mutuelle **en temps réel** ; chaque jeton présent exactement une fois au repos ; RESET. Résultat : 182 à 223 repas en 15 s, partagés à égalité (60, 61, 61). |
| **4.3 Concurrence** | `TokenProtocolConcurrencyTest` (N = 2, 3, 5, 7, 10), `ForkControllerTest` (2 tests de charge), `SupervisorPhilosopherLoopTest`, `ZooKeeperForkClientTest` | Vrais threads : chaque philosophe a le sien, les messages sont livrés par 8 threads, dans le désordre, en double, parfois perdus. Aucune fourchette n'est jamais utilisée par deux philosophes, chacun mange au moins 10 fois en 3 s, et au repos chaque jeton existe exactement une fois (ni perdu, ni dupliqué). Superviseur : 5 × 50 000 demandes simultanées, 0 violation avec verrou, au moins une sans verrou (§3.1). |
| **4.4 Résilience** | `HttpProtocolPeersResilienceTest` (6), `TokenProtocolCrashTest`, `TokenProtocolSimulationTest` (pertes et doublons), `MasterWorkerTest` (Worker tombé), `ZooKeeperForkClientTest` (session expirée) | Pair arrêté puis redémarré (le jeton finit par arriver), pair plus lent que le délai de 2 s (les autres ne sont pas ralentis), refus temporaire 409 (réessai), refus définitif 400 (pas de réessai), RESET (les envois en attente sont abandonnés), demandes accumulées derrière un pair lent (seule la plus récente reste). Philosophe qui tombe en tenant un jeton : le jeton est perdu, son voisin attend pour toujours, les autres continuent (limite connue, écrite sous forme de test). |
| **Superviseur (§2, §3)** | voir `docs/documentation/failles-superviseur.md` | Interblocage du superviseur naïf, course « vérifier puis réserver » sans verrou, et sa correction. |

## 2. Relecture du protocole à jetons (CONTRACT.md §5)

Chaque point de la liste §5.9 du contrat est couvert par au moins un test :

| Point du contrat §5.9 | Test |
|---|---|
| Demande reçue deux fois ou en retard : rien ne change ; jeton avec un `epoch` déjà vu : ignoré | `TokenProtocolTest#demandeRecueDeuxFoisNeChangeRien`, `#demandeEnRetardApresLeReleaseEstIgnoree`, `TokenProtocolMockitoTest#jetonEnDouble_ignore` |
| Détenteur qui pense : cède à la plus petite demande ; qui mange : cède à la fin | `TokenProtocolMockitoTest#philosopheQuiPense_cedeSonJetonAuDemandeur`, `#pendantLeRepas_neCedeRien_puisDoneAvantDeCederAuDemandeur` |
| Égalité de `ts` : le plus petit `philoId` gagne | `TokenProtocolTest#egaliteDeTimestampLePlusPetitPhiloIdGagne` |
| Scénario à 3 philosophes du §5.8 | `TokenProtocolTest#exempleTroisPhilosophesSansInterblocage` |
| Jamais deux EATING avec la même fourchette | `TokenProtocolSimulationTest`, `TokenProtocolConcurrencyTest`, `TokenProtocolIntegrationTest` |
| Pair lent ou indisponible : retransmission, sans bloquer les autres | `HttpProtocolPeersResilienceTest` |

**Un défaut trouvé pendant cette relecture, et corrigé :** à la fin d'un repas, le philosophe publiait DONE puis cédait ses jetons tout de suite. Comme DONE et le EATING du voisin passent par deux partitions Kafka différentes, le moniteur pouvait lire le EATING du voisin avant le DONE, et compter une **fausse** violation. Le protocole était correct, l'observation ne l'était pas. Désormais, DONE est reçu par Kafka avant la cession, et le test Mockito vérifie cet ordre.

## 3. Ce que les tests vérifient, et ce qu'ils ne prouvent pas

| Propriété | Vérifiée par les tests ? | Pourquoi ce n'est pas une preuve |
|---|---|---|
| Exclusion mutuelle | Oui : à chaque pas de la simulation (200 graines × 3 000 pas, N = 2 à 7), à chaque repas dans les tests concurrents, en temps réel dans l'intégration | Un test explore **certains** entrelacements, jamais tous. 0 violation sur des millions de pas ne dit rien des entrelacements non visités |
| Pas d'interblocage | Oui : tous les tests exigent que chacun mange, avec un délai maximal | Un interblocage très rare peut ne pas apparaître dans le temps du test |
| Pas de famine, équité | En partie : chacun mange au moins 10 fois ; écart max/min inférieur à 3 ; 60, 61 et 61 repas en intégration | La borne « dépassée au plus N−1 fois » (CONTRACT.md §5.7) n'est pas mesurée exactement |
| Unicité des jetons | Oui, au repos (intégration) et à chaque pas (simulation) | Même limite que l'exclusion |
| Tolérance à la panne d'un détenteur de jeton | **Non, et le test le montre** (`TokenProtocolCrashTest`) : c'est une limite connue du protocole, le jeton est perdu | Il faudrait un mécanisme de régénération, donc un consensus |

**Ce qui demanderait une vérification formelle :** l'exclusion mutuelle, l'absence d'interblocage et la borne d'équité **pour tous les ordres de messages possibles**. Il faudrait modéliser le protocole, par exemple en TLA+, et le faire vérifier par un model checker (TLC) sur de petites tables (N = 3 ou 4, quelques demandes). La simulation aléatoire en est une version faible : elle tire des ordres au hasard au lieu de tous les parcourir.

## 4. Limites de la stratégie de test

- **Le test de concurrence peut rater une faute.** En cassant volontairement le protocole (céder un jeton en plein repas), il échoue pour N = 3, 5 et 7, mais **pas pour N = 2** : avec deux philosophes, le jeton cédé repart vers celui qui le réclame déjà, sans chevauchement observable. Un test qui passe ne prouve donc pas l'absence de la faute.
- **Le réseau est simulé** dans les tests unitaires et de concurrence. Seul le test d'intégration utilise du vrai HTTP et un vrai Kafka, avec 3 philosophes dans la même JVM : pas de vraie latence réseau, pas de panne de machine.
- **Pas de test d'intégration avec panne réelle** (philosophe tué en plein repas, Kafka arrêté) : ces pannes sont testées composant par composant (résilience), pas sur le système entier.
- **Les mesures sous Docker** (0 violation, nombre de repas) sont des observations sur une machine chargée, pas des tests automatiques ; elles dépendent du moment.
- **Les horodatages** de l'intégration sont à la milliseconde : deux événements dans la même milliseconde ne sont pas ordonnés, on accepte donc l'égalité.
