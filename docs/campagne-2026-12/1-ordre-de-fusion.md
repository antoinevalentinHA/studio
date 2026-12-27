# 1. Ordre de fusion et devenir de chaque PR

## La procédure retenue

Toujours **Create a merge commit**. Jamais *Squash* ni *Rebase* : les commits garderaient un autre identifiant, leurs auteurs seraient moins visibles et GitHub ne reconnaîtrait pas les PR déjà contenues dans #80.

1. Fusionner une par une, dans cet ordre, sept PR de @lgnap : **#62, #57, #55, #66, #58, #54, #67**. Aucun conflit.
2. Fusionner **#80**. Aucun conflit. Elle apporte #63 et #60, puis toutes les autres.
3. Vérifier que `master` est bien le code qualifié :

   ```sh
   git fetch origin && git rev-parse origin/master^{tree}
   ```

   Résultat attendu : `66e5ce1ad2fbfd1f17c844c8d5e8986df9242dc0`. Cette suite a été répétée localement, et donne exactement cet arbre. Il sera différent si autre chose a été fusionné entre-temps, y compris ce dossier.

**Pourquoi pas #63 et #60 une par une ?** Elles sont en conflit entre elles et avec #58. Les résoudre séparément remet #80 en conflit (`PackDiagramWidget.js`), même avec les mêmes choix. Dans #80, les conflits sont déjà résolus et testés, et les commits de lgnap y sont intacts.

**Plus simple encore** : fusionner #80 seule donne le même arbre. L'étape 1 a un mérite : chaque contribution de lgnap apparaît à son nom dans l'historique de `master`.

### Si une branche bouge avant la fusion

- **lgnap pousse sur une de ses neuf PR** : #80 contient l'ancienne version. L'intégrer dans `claude/upbeat-bohr-bp01dc`, retester, et qualifier le nouveau commit.
- **Une des PR est refusée** : ne pas fusionner #80, qui l'apporterait. Refaire l'intégration sans elle.

## Ce que devient chaque PR après la fusion de #80

GitHub marque une PR comme *Merged* quand son dernier commit est dans `master`. C'est automatique pour les 27 PR contenues dans #80, à condition que la tête soit celle du tableau.

| PR | Auteur | Sujet | Tête | Après la fusion de #80 |
|---|---|---|---|---|
| #54 | lgnap | Ordre des packs au-delà de l'écran | `8d6298d` | fusionnée |
| #55 | lgnap | Origine exacte | `57b3f60` | fusionnée. Relire l'issue #46, qu'elle traite |
| #57 | lgnap | Requêtes à GitHub bornées | `a8c69ab` | fusionnée |
| #58 | lgnap | HTML nettoyé | `0e48585` | fusionnée |
| **#59** | lgnap | Formats de fichiers | `a2f8beb` | **reste ouverte** |
| #60 | lgnap | Plusieurs versions d'une histoire | `675b968` | fusionnée, avec la correction du texte |
| **#61** | lgnap | Version du firmware | `c30ee84` | **reste ouverte** |
| #62 | lgnap | Dependabot pour les actions | `dd54b16` | fusionnée |
| #63 | lgnap | Page qui résiste aux erreurs | `6a9a7c4` | fusionnée |
| #66 | lgnap | Couverture, CONTRIBUTING | `274b17d` | fusionnée |
| #67 | lgnap | Zip d'un dossier de pack | `d49b066` | fusionnée |
| #69 | mainteneur | Démarrage fiable | `46e357d` | fusionnée |
| #70 | mainteneur | Conversions | `a3045ab` | fusionnée |
| #71 | mainteneur | Bibliothèque rapide et sûre | `45e0299` | fusionnée |
| #72 | mainteneur | Page sans réseau | `1cd3ac0` | fusionnée |
| #73 | mainteneur | Annonces et versions de ce fork | `1e2aeb5` | fusionnée |
| #74 | mainteneur | Écriture sûre sur l'appareil | `e117b0f` | fusionnée |
| #75 | mainteneur | Vérification de l'appareil | `69f5535` | fusionnée |
| #76 | mainteneur | Détection sans USB | `31050c1` | fusionnée |
| #77 | mainteneur | Tests FAT32 en CI | `19edee3` | fusionnée |
| #78 | mainteneur | Bibliothèque sans souris | `a65803b` | fusionnée |
| #79 | mainteneur | Archives avec Java | `3de8cff` | fusionnée |
| #80 | mainteneur | Ensemble et documentation | `f8f2a80` | c'est elle que l'on fusionne |
| #81 | mainteneur | Copies et restauration de la liste | `883be21` | fusionnée |
| #82 | mainteneur | Tests de l'éditeur | `b62a593` | fusionnée |
| #83 | mainteneur | Corrections de l'éditeur | `4e3b505` | fusionnée |
| #84 | mainteneur | Éditeur sans souris | `44d8c3b` | fusionnée |
| #85 | mainteneur | Noms des packs officiels | `8bf5b93` | fusionnée |
| #86 | mainteneur | Node 24 | `09f3963` | fusionnée. Relire l'issue #44, qu'elle traite |

#87 contient ce dossier et rien d'autre. Elle se fusionne quand on veut, de préférence après #80 et la vérification de l'arbre.

Les PR #69 à #86 ont été préparées avec l'aide d'une IA, comme leurs commits l'indiquent.

**À faire à la main ensuite**, car GitHub ne le fait pas : vérifier que les 27 PR sont bien marquées fusionnées, relire les issues #44, #46 et #68 avant de les fermer, laisser #45 ouverte (elle demande une décision), et supprimer les branches `claude/…`, dont `claude/integration-lgnap-9` et `claude/pr60-dialog-text`, qui n'ont pas de PR.

## Les deux PR qui attendent

Essayées ensemble par-dessus l'intégration, avant ses deux dernières retouches de texte : 490 tests Java passent.

| PR | Condition | Conflit à prévoir après #80 |
|---|---|---|
| **#61** | Les octets du `.md` d'un appareil en firmware 3.3 (document 2, étape 1). Il faut `33 2E 33 00` à partir du troisième | `StoryTellerService.java` : garder le bloc de `master`, avec la ligne `firmware` de #61 |
| **#59** | La modification demandée dans la relecture du 10 novembre | `README.md` : garder celui de `master` |

Après #80, `CONTRIBUTING.md` renvoie à `FORMATS.md`, qui n'arrive qu'avec #59 : ce lien est mort jusque-là.

## Si l'on veut fusionner les PR #69 à #86 séparément

Déconseillé : ni l'arbre final ni l'absence de conflit ne sont garantis, et le résultat est à requalifier. Dépendances à respecter :

- #74 → #75 → #76 et #81 ;
- #69 et #76 → #79 ;
- #71 → #85 ;
- #82 → #83 → #84 → #86, et #78 → #84.

Les résolutions de conflits avec les PR de lgnap sont listées dans la description de #80. Deux cassent des tests **sans conflit signalé** : #57 avec #73, et #54 avec #75.
