STUdio – Story Teller Unleashed
===============================

[Instructions in English](README.md)

Créez vos propres histoires interactives, et transférez-les entre votre ordinateur et votre Fabrique à
Histoires Lunii\*.

* **Un éditeur** : dessinez une histoire sous forme de diagramme, avec ses images, ses sons et ses choix.
* **Une bibliothèque** de vos packs sur votre ordinateur, convertis au besoin dans le format de votre
  appareil.
* **Des transferts soigneux** : un transfert qui échoue dit pourquoi et retire ce qu'il avait écrit, et
  les restes d'incidents plus anciens peuvent être retirés de la carte sans être perdus.

STUdio fonctionne sur votre ordinateur, dans votre navigateur, sous Linux, macOS et Windows. Vos
histoires y restent, et il fonctionne hors ligne. Avec une connexion, il demande à GitHub les nouvelles du
projet et s'il existe une version plus récente, et à Lunii les noms et les images des packs officiels,
environ une fois par semaine.

> [!WARNING]
> STUdio repose sur de la rétro-ingénierie. Il est fourni **sans aucune garantie** et **peut rendre
> votre appareil inutilisable**. Gardez une copie de vos packs. Ce fork a été utilisé sur deux appareils
> réels, tous deux en firmware 3.3 ; il n'a jamais été essayé sur de plus anciens. Voir [ce qui est vérifié](FIELD-VALIDATION.md) (en
> anglais).

Ceci est un fork indépendant de [marian-m12l/studio](https://github.com/marian-m12l/studio), peu actif
depuis quelque temps. [Ce qu'il change](docs/FORK.md) · [Où il va](docs/PROJECT.md) (en anglais)

Installer
---------

1. **Téléchargez** une archive depuis [les versions de ce fork](https://github.com/antoinevalentinHA/studio/releases).
   * Celle qui porte le nom de votre système (`windows-x64`, `macos-arm64`, `macos-x64`, `linux-x64`) se
     suffit à elle-même. `macos-arm64` est pour les Mac Apple Silicon.
   * Celle qui finit par `-dist` fonctionne partout et demande [Java 11 ou plus](https://adoptium.net/fr/).
     Jusqu'à `0.4.3-fork.2`, c'est la seule proposée.
2. **Décompressez-la**.
3. **Lancez** `studio-windows.bat`, `studio-macos.sh` ou `studio-linux.sh`. Pas en administrateur.

Votre navigateur s'ouvre sur STUdio. Sinon, allez sur <http://localhost:8080>. Pour arrêter STUdio,
fermez la fenêtre du script.

Vos packs sont dans le dossier `.studio/library` de votre dossier personnel. Pour mettre à jour,
décompressez la nouvelle version ailleurs : ils ne bougent pas.

À chaque modification de la liste des packs d'un appareil, STUdio en garde une copie dans
`.studio/backup/index`. Si la liste est un jour endommagée, la page le signale et propose de rétablir la
dernière.

### En cas de problème

| Ce qui se passe | Que faire |
|---|---|
| macOS refuse d'ouvrir le script | L'archive n'est pas signée. Autorisez-la dans *Réglages Système → Confidentialité et sécurité*, ou lancez `xattr -dr com.apple.quarantine <dossier>` dans un terminal |
| STUdio indique que son port est occupé | Un autre programme l'utilise. Choisissez-en un autre, comme ci-dessous |
| Le volume de l'appareil apparaît sur l'ordinateur, mais pas dans STUdio | Essayez `-Dstudio.detection=partition`, comme ci-dessous |
| Rien n'apparaît sous Windows avec un ancien appareil (firmware 1.x) | Il lui faut un pilote *libusb*. Le plus simple est d'installer le logiciel officiel Luniistore\*. Ne lancez pas les deux en même temps |
| « … éléments à vérifier sur l'appareil » | Le plus souvent, les restes d'un transfert interrompu. Cliquez pour les voir. Ce que vous retirez de la carte va dans `.studio/recovered` |
| « La liste des packs de l'appareil est endommagée » | N'ajoutez et ne supprimez rien. Cliquez, puis *Rétablir la liste des packs* : seuls les packs dont les fichiers sont encore sur la carte y reviennent |
| Autre chose | [Signalez-le](https://github.com/antoinevalentinHA/studio/issues). Le lien d'un message d'erreur remplit une bonne partie du rapport |

Les options passent par `STUDIO_OPTS` :

```sh
STUDIO_OPTS="-Dstudio.port=9090" ./studio-linux.sh           # Linux, macOS
```
```bat
set STUDIO_OPTS=-Dstudio.port=9090
studio-windows.bat
```

| Option | Effet |
|---|---|
| `-Dstudio.port=9090` | Port de la page web. 8080 par défaut |
| `-Dstudio.open=false` | Ne pas ouvrir le navigateur |
| `-Dstudio.db.refresh=false` | Ne pas rafraîchir les noms des packs officiels |
| `-Dstudio.detection=partition` | Trouver l'appareil par le volume qu'il monte plutôt que par l'USB. Automatique là où l'USB n'est pas disponible. Pas pour le firmware 1.x |

Utiliser
--------

### Bibliothèque et appareil

Un zip contenant le dossier d'un pack copié depuis une carte (`ni`, `ri`, `si` et les dossiers voisins) peut
être ajouté à la bibliothèque comme n'importe quel fichier.

Votre bibliothèque est toujours affichée. Quand un appareil est branché, ses packs apparaissent à gauche.

* **Envoyer un pack** : *Envoyer vers l'appareil*, ou faites-le glisser vers la gauche. Il est d'abord
  converti si nécessaire.
* **Copier un pack depuis l'appareil**, **changer l'ordre**, **supprimer** : les boutons sous chaque pack,
  ou le glisser-déposer.

Un pack peut exister dans trois formats, affichés ensemble :

| Format | Utilisé par |
|---|---|
| Archive (`.zip`) | L'éditeur. C'est celui à conserver et à partager |
| FS | Les appareils à partir du firmware 2, vus comme un disque amovible |
| Brut (`.pack`) | Les anciens appareils, firmware 1.x |

Quand la bibliothèque contient à la fois un fichier lisible par l'appareil et un autre qui pourrait être
converti, STUdio vérifie si l'un provient de l'autre. S'il ne peut pas le savoir, il vous demande lequel
envoyer.

### Éditeur

Un pack, c'est un titre, une description, une image et un diagramme :

* un **nœud de scène** affiche une image, joue un son, ou les deux ;
* un **nœud d'action** mène d'une scène à la suivante, ou propose un choix entre plusieurs.

Faites-les glisser depuis la gauche, ou cliquez dessus. Pour en relier deux, tirez un lien d'un port à
l'autre, ou activez un port puis l'autre au clavier.

L'éditeur s'ouvre sur un exemple qui montre comment faire. Le
[wiki du projet d'origine](https://github.com/marian-m12l/studio/wiki/Documentation) contient un guide illustré, par
[@appenzellois](https://github.com/appenzellois).

| | Acceptés | Conseillé |
|---|---|---|
| Images | PNG, JPEG, BMP 24 bits | 320×240. L'écran de l'appareil rend mal les couleurs |
| Sons | MP3, OGG/Vorbis, WAVE (16 bits signés, mono, 32000 Hz) | 44100 Hz pour les MP3 et OGG |

Ce que lit un appareil est plus restreint, et les fichiers sont convertis au passage : images 4 bits et MP3
mono 44100 Hz pour le format FS, où une image d'une autre taille est ajustée à l'écran ; BMP 24 bits et WAVE
pour le format brut, où les fichiers BMP et WAVE sont copiés **sans vérification** : ils doivent donc déjà
être conformes.

Développer
----------

```sh
git clone https://github.com/antoinevalentinHA/studio.git
cd studio
mvn clean install        # Java 11+, Maven 3 ; télécharge son propre Node
```

L'archive est dans `web-ui/target/`. `.github/scripts/bundle-java.sh` y ajoute un Java pour votre système.
Chaque exécution du workflow
[Packages](https://github.com/antoinevalentinHA/studio/actions/workflows/package.yml) conserve quelque temps
les archives de tous les systèmes.

En anglais :

* [CONTRIBUTING.md](CONTRIBUTING.md) : à quoi ressemble une modification ici.
* [TESTING.md](TESTING.md) : lancer les tests, ce qu'ils couvrent, ce qu'ils ne couvrent pas.
* [FIELD-VALIDATION.md](FIELD-VALIDATION.md) : ce qui a été fait sur de vrais appareils. À lire avant
  d'écrire sur le vôtre avec une version que vous avez modifiée.
* [docs/PROJECT.md](docs/PROJECT.md) : l'état du projet, ses choix et la suite.

Voir aussi
----------

* [Moiki](https://moiki.fr/), un outil en ligne pour écrire des histoires interactives, qui exporte vers
  STUdio (par [@kaelhem](https://github.com/kaelhem))
* [mhios](https://github.com/sebbelese/mhios) était une bibliothèque ouverte d'histoires interactives, par
  [@sebbelese](https://github.com/sebbelese). Son site n'est plus en ligne ; son code l'est

Licence
-------

**Mozilla Public License 2.0**, voir [LICENSE](LICENSE). La bibliothèque `vorbis-java` et la classe
`VorbisEncoder` sont sous licence de la Xiph.org Foundation ([LICENSE.vorbis-java](LICENSE.vorbis-java)). Le
package `com.jhlabs.image` est sous licence Apache 2.0, par Jerry Huxtable
([LICENSE.jhlabs](LICENSE.jhlabs)).

STUdio a été créé par [@marian-m12l](https://github.com/marian-m12l), dont le travail de rétro-ingénierie
est à la base de tout ceci. [Les autres personnes qui l'ont fait](docs/FORK.md#who-made-this) (en anglais).
Ce travail se limite à ce que demande l'interopérabilité, et ne distribue aucun
contenu protégé.

\* Lunii est une marque déposée de Lunii SAS. Ce travail n'est en aucun cas affilié à Lunii SAS.
