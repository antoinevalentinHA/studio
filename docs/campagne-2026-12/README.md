# Campagne de décembre 2026 : point de reprise

Ce dossier suffit pour reprendre le travail, sans autre source que ce dépôt. État au 27 décembre 2026. La campagne est close : il reste à **qualifier, fusionner, publier**, dans l'ordre que l'on voudra pour les deux premiers, jamais la publication avant la qualification.

## Le candidat

| | |
|---|---|
| **Commit à qualifier** | `f8f2a800cc216496632f33658c3567b2d5c4325d` |
| Arbre Git (`git rev-parse <commit>^{tree}`) | `66e5ce1ad2fbfd1f17c844c8d5e8986df9242dc0` |
| Branche | `claude/upbeat-bohr-bp01dc`, celle de la PR #80 |
| Base | `master` à `08aa6c03d459c96c40cf0d5bf6d3d1c3beda7d40` |
| Version affichée | `0.4.3-fork.2`, **la même que la préversion déjà publiée** : seul le commit les distingue |
| Archives | workflow *Packages*, exécution [52082500120](https://github.com/antoinevalentinHA/studio/actions/runs/52082500120), jusque vers le 27 mars 2027 |

**Contenu, vérifié commit par commit** (la tête de chaque PR est un ancêtre du candidat) :

- neuf PR de @lgnap : #54, #55, #57, #58, #60, #62, #63, #66, #67 ;
- les dix-huit PR #69 à #86, **y compris #82 à #86** ;
- la correction du texte de la question posée par #60, faite sur la branche `claude/pr60-dialog-text`. La branche de lgnap n'a pas été touchée.

**Hors du candidat** : #59 et #61, qui attendent chacune une condition (voir [1](1-ordre-de-fusion.md)), et ce dossier.

Tout commit ajouté à la branche de #80 crée un autre candidat, à qualifier de nouveau. En cas de doute, c'est le SHA ci-dessus qui compte, pas la branche.

### Ce qui a été vérifié sur ce candidat

<!-- contrôles -->
| Contrôle | Résultat |
|---|---|
| Distribution | réussi |
| Driver tests on FAT32 (windows-latest) | réussi |
| Tests (ubuntu-latest) | réussi |
| Tests (windows-latest) | réussi |
| Web UI tests | réussi |
| linux-x64 | réussi |
| macos-arm64 | **non exécuté**, faute de machine chez GitHub |
| macos-x64 | réussi |
| windows-x64 | réussi |

Empreintes SHA-256 des fichiers à télécharger, telles que GitHub les donne :

| Fichier | SHA-256 |
|---|---|
| `studio-linux-x64` | `e1080214bfb5b88509d6d676ae8bd697d4753257fac2206ddb716dd2c517e328` |
| `studio-macos-x64` | `26d30184ff051d5bca9cd4dbf712f408963d7a90d3f89323e2fc0e771fc8d67a` |
| `studio-windows-x64` | `755cadb995aff88c9636626c47be4f647debf308270dd0d6bad4e21fe490dd64` |
<!-- fin -->

**Archive Apple Silicon.** GitHub a refusé trois fois ce travail, le 27 décembre 2026, faute de machine libre ; il n'a alors pas démarré (« not acquired by Runner »). Le même travail a réussi sur le commit précédent, `ae14c24`, qui ne diffère du candidat que par deux lignes de `docs/FORK.md` : le code de l'application est le même. Si le tableau ne donne pas `macos-arm64` comme réussi :

- pour obtenir le résultat, ouvrir l'[exécution](https://github.com/antoinevalentinHA/studio/actions/runs/52082500120) et choisir *Re-run failed jobs* ;
- en attendant, l'archive `studio-macos-arm64` de l'[exécution 52082398573](https://github.com/antoinevalentinHA/studio/actions/runs/52082398573) peut servir à l'étape 6, en notant le commit `ae14c24`. Empreinte : `12a18afd89f967c21471ea144e7639ecab2796ae9cbf4af3fb7efd8dbca43d5f`.

- Localement, sur Linux, à deux lignes de crédits près dans `docs/FORK.md` : 488 tests Java sans échec, dont 39 ignorés (propres à Windows, FAT32 et semblables), et 211 tests JavaScript.
- Juste avant la correction du texte de #60 : dans un navigateur, avec le vrai driver et un volume monté à la place de la carte, un transfert refusé puis réussi, et une liste de packs abîmée puis rétablie à l'identique.

**Rien n'a été essayé sur une vraie Lunii.**

## Les documents

| | |
|---|---|
| [1. Ordre de fusion](1-ordre-de-fusion.md) | Quoi fusionner, comment, et ce que devient chaque PR ensuite |
| [2. Qualification](2-qualification-lunii.md) | Le protocole sur appareil réel, à suivre avant toute publication |
| [3. Publication](3-publication-et-communaute.md) | Étapes, reconnaissance des personnes, textes de version en brouillon |
| [4. Limites et suites](4-limites-et-suites.md) | Ce qui n'est pas prouvé, pas corrigé, ou remis à plus tard |

Les brouillons de messages adressés à des personnes ne sont pas ici : ce dépôt est public, et les y mettre reviendrait à les envoyer. Le mainteneur les a dans son espace claude.ai, en privé, sous le titre « STUdio – brouillons de réponses ».

## Reprendre

1. Lire ce fichier, puis le document de l'étape en cours.
2. Vérifier que rien n'a bougé :

   ```sh
   git fetch origin
   git rev-parse origin/master origin/claude/upbeat-bohr-bp01dc
   ```

   Les deux valeurs attendues sont dans le tableau du candidat. Vérifier aussi si lgnap a poussé sur ses PR (têtes dans le document 1).
3. Construire et tester le candidat : `mvn -B package` (télécharge Node 24), et dans `web-ui/javascript`, `CI=true yarn test`. Détails dans `CONTRIBUTING.md` et `TESTING.md` du candidat.

### Règles posées par le mainteneur, toujours valables

- Ne rien fusionner, publier ni commenter sans son accord.
- Le serveur n'écoute que cet ordinateur. Origine exacte pour le navigateur (#55).
- Pas de Dependabot pour Maven ni npm.
- Aucune description, dans le dépôt, de la façon de lire les packs officiels V3.
- Un dossier `.content` déjà présent n'est jamais complété ni vidé automatiquement.
- La liste des packs n'est jamais remplacée par une copie non atomique.
