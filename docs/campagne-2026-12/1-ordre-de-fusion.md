# 1. Fusions : ce qui est fait, ce qui manque, PR par PR

Trois questions différentes, à ne plus confondre :

- **Fusionner** demande que le changement soit relu, testé et sans conflit, et que son auteur le dise prêt.
- **Qualifier sur matériel réel** demande un essai sur une Lunii. Cela ne bloque la fusion que des changements dont la preuve manquante est justement celle-là : ceux qui changent ce qui est écrit sur la carte, ou la façon de la reconnaître.
- **Publier** demande tout ce qui est dans `master`, qualifié ensemble.

`master` peut donc contenir du code non essayé sur une Lunii. **`master` n'est pas une version**, et aucune n'en a été tirée.

## Fusionnées dans `master` le 27 décembre 2026

Une par une, dans cet ordre, avec un commit de fusion, CI de `master` verte avant de passer à la suivante. Les commits de @lgnap sont intacts, à son nom.

| PR | Auteur | Sujet | Commit de fusion | Essai sur Lunii, avant de publier |
|---|---|---|---|---|
| #62 | lgnap | Dependabot pour les actions | `712e294` | aucun |
| #57 | lgnap | Requêtes à GitHub bornées | `4d826e4` | aucun |
| #55 | lgnap | Origine exacte | `25b489f` | aucun |
| #66 | lgnap | Couverture, CONTRIBUTING | `7b0ba2a` | aucun |
| #77 | mainteneur | Tests FAT32 en CI | `1ced3b1` | aucun |
| #82 | mainteneur | Tests de l'éditeur | `75f5037` | aucun |
| #72 | mainteneur | Page sans réseau | `a5ec6ff` | aucun |
| #70 | mainteneur | Conversions | `6d06a22` | 3.7 : écouter, et regarder les images |
| #71 | mainteneur | Bibliothèque rapide et sûre | `0f853fa` | aucun |
| #85 | mainteneur | Noms des packs officiels | `49aa5d0` | aucun |
| #69 | mainteneur | Démarrage fiable | `df95a23` | aucun |
| #73 | mainteneur | Annonces et versions de ce fork | `2d0515c` | aucun. Avant de publier : remplacer `ANNOUNCE.md` |
| #78 | mainteneur | Bibliothèque sans souris | `45a044e` | 3.1 et 3.4, avec les boutons |
| #83 | mainteneur | Corrections de l'éditeur | `5d6ff52` | 3.8 : le bouton maison d'un menu |
| #84 | mainteneur | Éditeur sans souris | `7986c46` | 3.8 |
| #86 | mainteneur | Node 24 | `8ca6ddf` | aucun |

`master` est alors à `8ca6ddf92d7735b1f99ff33d1f622e90aa84fcfe`. Le même code, testé localement avant les fusions : 393 tests Java sans échec, dont 39 ignorés, et 157 tests JavaScript.

« Essai sur Lunii » renvoie aux lignes du [document 2](2-qualification-lunii.md) : utiles avant de publier, elles ne bloquaient pas la fusion, car aucune de ces PR ne modifie le module `driver`, qui lit et écrit la carte. #70, #83 et #84 changent ce que contient un pack avant son envoi, sans changer de format : c'est à écouter avant de publier.

Six branches du mainteneur ont reçu un commit de fusion de `master` avant d'être fusionnées : #69, #71, #78 et #86 pour un conflit, #73 parce qu'elle aurait cassé un test de #57 sans conflit signalé, #84 parce que GitHub ne savait pas la fusionner seul. Les résolutions viennent du candidat.

## Pas fusionnées

### Il manque une preuve sur matériel réel

Ces PR changent l'écriture sur la carte, sa réparation ou sa détection. Leurs tests et leur CI passent, et elles sont sans conflit avec `master`. Il ne manque que l'essai.

| PR | Pour la fusionner | En plus, pour publier |
|---|---|---|
| #74 Écriture sûre | Étape 0, lignes 2.1 à 2.3 et 2.5 à 2.7 sur la clé, puis 3.1, 3.3 et 3.6 sur **un** appareil | Étape 3 complète sur les deux appareils |
| #75 Vérification de l'appareil | #74 fusionnée. Étape 1 sans fausse alerte sur **un** appareil, et 2.1 (déplacer un reste) | Étape 1 sur les deux appareils |
| #76 Détection sans USB | #75 fusionnée. Étape 1 avec `-Dstudio.detection=partition` sur **un** appareil | Étape 6, Mac Apple Silicon, pour le promettre |
| #81 Copies et restauration | #75 fusionnée. Lignes 2.8 à 2.10 sur la clé, puis étape 4 sur **un** appareil | Étape 4 sur les deux appareils |
| #61 Version du firmware (lgnap) | Les octets du `.md` en firmware 3.3 (étape 1, une commande, lecture seule). Il faut `33 2E 33 00` à partir du troisième. Ce n'est pas un brouillon | Étape 1 sur les deux appareils |

**#79, archives avec Java**, n'a pas besoin d'essai pour elle-même. Elle contient les commits de #76, sans laquelle une archive Apple Silicon ne verrait aucun appareil : elle attend donc #76. Pour publier : l'archive `macos-arm64` du commit à publier doit avoir été construite.

### L'auteur ne les a pas déclarées prêtes

Ces six PR de lgnap sont des **brouillons**. C'est à lgnap de les déclarer prêtes : ni leur état ni leurs branches n'ont été modifiés. La relecture n'a rien trouvé qui bloque les cinq premières.

| PR | Pour la fusionner, après que lgnap l'a déclarée prête | Conflit avec `master` | Essai sur Lunii, avant de publier |
|---|---|---|---|
| #54 Ordre des packs | rien d'autre | aucun, 166 tests JavaScript passent avec elle | 3.4. lgnap l'a essayée sur un appareil |
| #58 HTML nettoyé | résoudre le conflit | `PackDiagramWidget.js`, `yarn.lock` | aucun |
| #63 Page qui résiste aux erreurs | résoudre le conflit | `PackDiagramWidget.js` | aucun |
| #60 Plusieurs versions | résoudre le conflit, puis fusionner la correction du texte, sur `claude/pr60-dialog-text` | `PackLibrary.js` | 3.6 |
| #67 Zip d'un dossier de pack | résoudre le conflit, puis reprendre de #80 la correction qui garde l'ancien pack jusqu'à l'arrivée du nouveau | `LibraryService.java`, `TESTING.md` | 3.1, avec un tel pack |
| #59 Formats de fichiers | la modification demandée le 10 novembre | `README.md` : garder celui de `master` | aucun |

Les conflits de #58, #60, #63 et #67 viennent des PR fusionnées le 27 décembre. **Ils sont déjà résolus et testés dans #80** : les résolutions sont listées dans sa description, et lgnap n'a pas à les refaire.

### #80, le candidat d'intégration

**Ne pas la fusionner maintenant.** Elle contient les cinq brouillons de lgnap et les PR qui attendent un essai : la fusionner les ferait toutes entrer d'un coup.

Elle est conservée telle quelle, à `f8f2a800cc216496632f33658c3567b2d5c4325d`. Vérifié avec Git : la fusionner dans `master` après les fusions ci-dessus ne donne aucun conflit, et exactement l'arbre du candidat, `66e5ce1ad2fbfd1f17c844c8d5e8986df9242dc0`, à ce dossier près. Une qualification faite sur le candidat reste donc valable pour ce que deviendra `master`.

GitHub y affiche pourtant un conflit : son outil échoue quand deux branches ont plusieurs ancêtres communs, ce que Git sait traiter. **Ne pas utiliser *Resolve conflicts* sur sa page**, ce qui changerait le candidat. Le jour venu, fusionner sur une autre branche et ouvrir une PR depuis celle-ci :

```sh
git fetch origin && git switch -c integration-finale origin/master
git merge --no-ff f8f2a800cc216496632f33658c3567b2d5c4325d
git diff --stat f8f2a800cc216496632f33658c3567b2d5c4325d   # rien, sauf docs/campagne-2026-12
```

Si `master` a reçu autre chose entre-temps, la dernière commande le montrera.

Pour la fusionner : que tout ce qu'elle contient encore soit fusionnable, d'après les deux tableaux ci-dessus. Si une partie seulement l'est, fusionner les PR une par une et garder #80 pour ses documents (README, `docs/FORK.md`, `docs/PROJECT.md`), à fusionner en dernier.

## Pour publier une version

Aucune de ces conditions ne bloque une fusion.

1. Tout ce qui est annoncé est dans `master`.
2. Étapes 0 à 4 du document 2 conformes sur les deux appareils, sur le code publié. Si l'arbre de `master` diffère de celui du candidat, ailleurs que dans `docs/`, refaire au moins les lignes touchées par la différence.
3. Les cinq archives du workflow *Packages* (#79) construites sur le commit publié.
4. `ANNOUNCE.md` remplacé : avec #73, l'application affiche celui de ce dépôt.
5. Un numéro de version distinct de `0.4.3-fork.2`.

Tant que #74, #75, #76, #79 et #81 ne sont pas fusionnées, le code qui écrit sur la carte est celui que `master` avait avant le 27 décembre.

## Règles pour la suite

- Toujours **Create a merge commit** : jamais *Squash* ni *Rebase*, qui changeraient les commits des contributeurs.
- Une PR à la fois, et attendre la CI de `master`.
- Ordre des PR restantes : #74, #75, puis #76 et #81, puis #79.
- #54 et #75 cassent deux tests **sans conflit signalé**. La correction est dans #80.
- Après les fusions, relire les issues #44, #46 et #68 avant de les fermer. #45 demande une décision.
- `CONTRIBUTING.md` renvoie à `FORMATS.md`, qui n'arrive qu'avec #59 : ce lien est mort jusque-là.
- Les PR #69 à #86 ont été préparées avec l'aide d'une IA, comme leurs commits l'indiquent.
