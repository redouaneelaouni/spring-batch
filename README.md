# Import quotidien des commandes — Spring Batch 5 / Boot 3 / Java 21

## Lancement
```bash
docker compose up -d                                   # PostgreSQL 16 (orders/orders)
mvn -q package -DskipTests
java -jar target/orders-batch-1.0.0.jar inputFile=file:src/main/resources/input/commandes.csv
```
- Tables `BATCH_*` créées par Spring Batch (`spring.batch.jdbc.initialize-schema=always`), tables métier par `schema.sql`.
- `inputFile` est un **paramètre identifiant** : même fichier + mêmes paramètres = même `JobInstance`.
- Nouvelle exécution quotidienne : ajouter un paramètre, ex. `run.date=2026-11-14`.
- Tests : `mvn verify` (Docker requis pour l'IT : Testcontainers).

## Reprise après échec
Relancer **exactement la même commande**. Si l'exécution précédente est `FAILED`, Spring Batch reprend au dernier chunk
commité (état du reader dans `BATCH_STEP_EXECUTION_CONTEXT`). Si elle est `COMPLETED`, relancer lève
`JobInstanceAlreadyCompleteException` (comportement voulu). Démonstration automatisée : `restart_after_failure_does_not_duplicate_data`.

## Choix de conception
| Sujet | Choix | Justification |
|---|---|---|
| Lecture | tout en `String` (`OrderInput`) + numéro de ligne | une date invalide devient un rejet **métier** avec motif, pas une exception technique opaque |
| Filtré vs rejeté | filtré = `return null` (filterCount) ; rejeté = `RejectedOrderException` (skip + ligne dans `order_rejections`) | un CANCELLED est une décision métier, pas une anomalie |
| Skip | `RejectedOrderException` et `FlatFileParseException`, limite 10 | erreurs *déterministes* liées à la donnée : relire ne les corrigera pas |
| Lecture illisible | skip → `PARSE_ERROR` avec ligne brute | le fichier continue |
| Écriture | **non skippable** | une erreur d'écriture est technique (base, contrainte) : on échoue, le chunk est annulé, on reprend. Skipper = perdre des données sans le voir |
| Doublons | contrôle en processor (`order_id` déjà commité) → rejet `DUPLICATE_ORDER_ID` + `UNIQUE` + `ON CONFLICT DO NOTHING` | 3 niveaux : motif lisible, intégrité, idempotence si deux runs se chevauchent |
| Rejets | écrits par un `SkipListener` dans la transaction du chunk | chunk annulé ⇒ rejets annulés, pas de duplication à la reprise |
| Bilan | `JobExecutionListener` (logs) ; montant cumulé dans l'`ExecutionContext` | l'ExecutionContext est commité avec chaque chunk, donc exact après reprise |

Limite connue : deux doublons *dans le même chunk* non encore commités ne sont pas vus par le contrôle SQL ;
`ON CONFLICT DO NOTHING` évite la double insertion mais le second n'apparaît pas dans les rejets. Pour des fichiers
volumineux : pré-contrôle des doublons en staging (voir plus bas).

## Chiffres attendus (jeu fourni)
11 lignes → 5 insérées (1001, 1002, 1006, 1008, 1010), 4 rejetées (1003 montant négatif, 1005 date invalide,
doublon 1001 ligne 8, 1007 montant nul), 2 filtrées (1004, 1009), total 1 274,85 €.
Ici `skipCount` = 4 (aucune erreur de parsing, donc pas de skip en lecture) ; ce n'est pas toujours égal au nombre de rejets métier.

## Questions de restitution
1. **Job / Step / JobRepository** : le Job est le traitement complet, composé de Steps (unités de travail avec leur transaction).
   Le JobRepository persiste l'état (instances, exécutions, contextes, compteurs) : c'est lui qui rend la reprise possible.
2. **Erreur pendant l'écriture d'un chunk** : la transaction du chunk est annulée (aucune ligne du chunk n'est commitée, rejets compris).
   Sans tolérance, le step échoue et la reprise repart du début de ce chunk. En mode fault-tolerant avec skip sur le writer,
   le chunk est rejoué item par item pour isoler le fautif.
3. **Skip vs retry** : retry = réessayer la même opération car l'erreur est *transitoire* (deadlock, timeout réseau). Skip = abandonner l'item
   car l'erreur est *propre à la donnée* (format, règle métier). Les deux se combinent, avec limites.
4. **Idempotence** : contrainte UNIQUE sur `order_id` + `ON CONFLICT DO NOTHING`, reprise au chunk commité (état du reader), et contrôle de
   doublon avec motif. Un run complet rejoué donne 0 insertion.
5. **1 million de lignes** : chunk plus grand (500–1 000) ; writer batché ; préchargement des `order_id` existants ou chargement en table de staging
   (COPY) + contrôle SQL ensembliste ; partitionnement du fichier par plages de lignes (`Partitioner` + steps workers) ou fichiers découpés ;
   index/contraintes adaptés ; monitoring et `skipLimit` en pourcentage. Compromis du partitionnement : on perd l'ordre global, les doublons
   inter-partitions se règlent par la contrainte UNIQUE, et la tolérance aux pannes se gère par partition (chaque partition reprend seule).
