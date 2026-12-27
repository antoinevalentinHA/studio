# 2. Protocole de qualification sur une vraie Lunii

**Candidat à qualifier : `f8f2a800cc216496632f33658c3567b2d5c4325d`.** Rien de ce qui suit n'a encore été exécuté.

## Ce que ce protocole doit établir

**Pour débloquer des fusions, le protocole entier n'est pas nécessaire.** Un seul appareil et une clé USB suffisent :

| À faire | Débloque |
|---|---|
| Étape 1, les 8 octets du `.md` : une commande, lecture seule | #61, en 5 minutes |
| Étapes 0 et 1, lignes 2.1 à 2.3, 2.5 à 2.7, 3.1, 3.3, 3.6 | #74, puis #75 |
| Étape 1 avec `-Dstudio.detection=partition` | #76, puis #79 |
| Lignes 2.8 à 2.10, puis étape 4 | #81 |

Le reste sert à publier.

Une version peut perdre le statut de préversion si les étapes 0 à 4 passent sur vos deux appareils. Les étapes 5 et 6 élargissent ce que l'on peut promettre.

| Étape | Question | Risque pour l'appareil | Durée estimée |
|---|---|---|---|
| 0 | La carte est-elle sauvegardée ? | aucun | 30 min par appareil, surtout de la copie |
| 1 | L'appareil est-il bien lu ? | aucun, lecture seule | 10 min |
| 2 | Les interruptions se rattrapent-elles ? | **aucun : sur une clé USB** | 45 min |
| 3 | Les opérations courantes sont-elles justes ? | faible | 45 min |
| 4 | La restauration fonctionne-t-elle sur l'appareil ? | faible | 20 min |
| 5 | Une vraie interruption sur l'appareil | **réel** | 30 min, facultatif |
| 6 | Mac, Linux, autres firmwares | selon l'étape | selon le matériel |

Les durées sont des estimations, à corriger après la première session.

## Règles

- L'application officielle est fermée. STUdio est le seul programme qui touche la carte.
- Port USB fiable : la corruption de la cinquième session venait d'un port défaillant.
- Une seule opération à la fois, puis relire l'appareil.
- Éjecter avant de débrancher, sauf là où le protocole demande le contraire.
- Garder le texte de la fenêtre du script pour chaque étape : c'est lui qui fait foi, pas la page.
- Ne jamais publier un fichier `.md`, un numéro de série ou un pack.

**Arrêter tout de suite** si : un pack manque après une opération ; le nombre de packs ne bouge pas exactement comme prévu ; Windows signale un volume à réparer ; le fichier `.md` fait 0 octet ; l'appareil ne démarre plus. Ne rien réparer avant d'avoir noté l'état.

## Préparation

- [ ] Télécharger l'archive du système dans l'exécution [52082500120](https://github.com/antoinevalentinHA/studio/actions/runs/52082500120) du workflow *Packages*, en bas de page, *Artifacts* : `studio-windows-x64`, `studio-linux-x64`, `studio-macos-x64` ou `studio-macos-arm64`. Il faut être connecté à GitHub.
- [ ] Vérifier que cette page indique bien le commit `f8f2a80`. L'application affiche `0.4.3-fork.2`, comme la préversion publiée : elle ne permet pas de les distinguer. Ranger les deux dans des dossiers aux noms différents.
- [ ] Comparer l'empreinte du fichier téléchargé, `Get-FileHash <fichier>.zip`, à celle du [point de reprise](README.md), puis la noter. C'est elle qui relie le relevé au candidat. Certains navigateurs, dont Safari, décompressent d'office : désactiver cette option.
- [ ] Ne pas utiliser une compilation locale : les sessions 4 et 5 avaient cette limite.

> Les archives expirent vers le 27 mars 2027. Passé cette date, relancer l'exécution depuis sa page, ou lancer *Packages* à la main sur `master` après la fusion.

- [ ] Trois packs créés par vous : un petit (une histoire), un avec menu, un gros (au moins 200 Mo) pour avoir le temps d'interrompre.
- [ ] Une clé USB de 8 à 32 Go sans rien d'important, formatée en FAT32.

## Étape 0 – Sauvegarder la carte

STUdio fermé, appareil branché. Remplacez `D:` par la bonne lettre.

```powershell
robocopy D:\ C:\lunii-sauvegarde\A /E /COPY:DAT /R:1 /W:1 /XD "System Volume Information"
Get-ChildItem D:\ -Recurse -Force -File | Where-Object FullName -notmatch 'System Volume' |
  Get-FileHash | ForEach-Object { $_.Hash + ' ' + $_.Path.Substring(3) } | Sort-Object > C:\lunii-sauvegarde\A-carte.txt
Get-ChildItem C:\lunii-sauvegarde\A -Recurse -Force -File |
  Get-FileHash | ForEach-Object { $_.Hash + ' ' + $_.Path.Substring(22) } | Sort-Object > C:\lunii-sauvegarde\A-copie.txt
Compare-Object (Get-Content C:\lunii-sauvegarde\A-carte.txt) (Get-Content C:\lunii-sauvegarde\A-copie.txt)
```

- [ ] La dernière commande n'affiche rien. Sinon, s'arrêter : la carte ou le port n'est pas fiable.
- [ ] `Get-Volume D` indique `Healthy`.

## Étape 1 – Lecture seule

```powershell
[BitConverter]::ToString([IO.File]::ReadAllBytes('D:\.md')[0..7])
```

- [ ] **Noter ces 8 octets pour chaque appareil** : c'est ce qu'attend la PR 61 de lgnap. En firmware 3.3, on espère `07-00-33-2E-33-00-…`. Ils ne contiennent ni série ni clé. Ne relevez rien au-delà.
- [ ] Lancer STUdio, brancher : l'appareil apparaît, avec le bon numéro de série, `3.3`, le bon nombre de packs et le bon ordre.
- [ ] Aucun bouton d'alerte, ou seulement pour des éléments que vous savez expliquer. *Session 5 : un dossier `FOUND.000` peut exister, il est sans effet.*
- [ ] Débrancher, rebrancher, trois fois. L'appareil réapparaît à chaque fois.
- [ ] Relancer STUdio appareil déjà branché.
- [ ] Refaire avec `-Dstudio.detection=partition`.
- [ ] Reprendre les empreintes de l'étape 0 : **la carte n'a pas changé d'un octet.**

## Étape 2 – Interruptions, sur une clé USB

La clé joue le rôle de la carte : même système de fichiers, vrai contrôleur, vrai débranchement. Elle ne risque rien. Elle ne dit rien du comportement de l'appareil lui-même.

Copiez à la racine de la clé `.md`, `.pi` et `.content` de votre sauvegarde, puis **débranchez la Lunii** et lancez STUdio avec `-Dstudio.detection=partition`.

> Ce mode reconnaît la clé parce qu'elle ressemble à une carte. Videz-la à la fin : elle serait encore prise pour un appareil.

| # | Geste | Attendu |
|---|---|---|
| 2.1 | Arracher la clé au milieu du gros transfert, rebrancher | Les packs d'avant sont tous listés. Un bouton signale un reste. *Déplacer sur cet ordinateur* le retire. L'envoi réussit ensuite |
| 2.2 | Fermer la fenêtre du script pendant un transfert, relancer | Même résultat |
| 2.3 | Arracher la clé juste après « Pack ajouté », sans éjecter | Le pack est listé et complet, ou bien il est signalé. **Jamais listé sans signalement alors qu'il manque un fichier** |
| 2.4 | Arracher la clé pendant un changement d'ordre, dix fois | La liste est l'ancienne ou la nouvelle, ou bien elle est signalée abîmée et *Rétablir la liste des packs* la remet |
| 2.5 | Clé presque pleine, envoyer le gros pack | Refus avant toute écriture, avec la raison |
| 2.6 | Pendant un envoi, brancher la vraie Lunii | L'envoi finit sur la clé ou s'arrête. **La Lunii n'est pas modifiée** |
| 2.7 | Copier un pack vers l'ordinateur et arracher la clé | Aucun pack incomplet dans la bibliothèque |

Après chaque ligne : `chkdsk E:` sans `/f`, et noter ce qu'il dit.

Puis abîmer la liste exprès, STUdio fermé, **en vérifiant deux fois que `E:` est la clé** :

| # | Commande | Attendu |
|---|---|---|
| 2.8 | `[IO.File]::WriteAllBytes('E:\.pi', (New-Object byte[] 48))` | « La liste des packs est endommagée ». Rétablie à l'identique, dans l'ordre |
| 2.9 | `[IO.File]::WriteAllBytes('E:\.pi', (New-Object byte[] 0))` | « … sa liste de packs est vide ». Même suite |
| 2.10 | `Remove-Item E:\.pi -Force` | Voir ci-dessous |

2.10 : en détection par partition, une carte sans `.pi` peut ne pas être reconnue du tout. Notez ce qui se passe. Avec l'USB, elle doit l'être, et la restauration proposée.

**Ne passez à l'étape 3 que si toutes les lignes essayées sont conformes.**

## Étape 3 – Opérations courantes, sur l'appareil

Appareil A, puis B. Après chaque ligne : éjecter, débrancher, **écouter les packs concernés et un ancien pack**, rebrancher, vérifier le nombre.

| # | Opération | Nombre de packs |
|---|---|---|
| 3.1 | Envoyer le petit pack | +1 |
| 3.2 | Envoyer le pack à menu : parcourir tous les choix, le bouton maison, la pause | +1 |
| 3.3 | Envoyer le gros pack. **Chronométrer.** | +1 |
| 3.4 | Changer l'ordre avec les boutons, puis à la souris, jusqu'à un pack hors de l'écran | 0 |
| 3.5 | Copier un pack vers l'ordinateur, le supprimer de l'appareil, le renvoyer | −1 puis +1 |
| 3.6 | Envoyer un pack déjà présent | 0, refus expliqué |
| 3.7 | Envoyer un pack dont une image n'est pas en 320×240 | +1, image avec bandes noires |
| 3.8 | Dans l'éditeur, ouvrir le pack à menu, l'enregistrer sans rien changer, l'envoyer | +1, joue comme avant |

- **3.3** : STUdio attend maintenant que la carte ait réellement reçu les fichiers. Comparez avec `0.4.3-fork.2` sur le même pack. Au-delà de deux fois plus lent, signalez-le : c'est un compromis à revoir.
- **3.8** : la PR 83 change ce que fait le bouton maison d'un menu atteint depuis une scène. C'est le point à écouter avec attention.

## Étape 4 – Restauration, sur l'appareil

- [ ] Vérifier que `.studio\backup\index` contient un dossier par appareil, avec les listes de l'étape 3.
- [ ] STUdio fermé, refaire 2.8 sur l'appareil A.
- [ ] Rétablir la liste. Éjecter. **Écouter au moins trois packs, dont un officiel.**
- [ ] Reprendre les empreintes : seul `.pi` a pu changer par rapport à la fin de l'étape 3.

- [ ] Quand une mise à jour officielle du firmware se présentera : la faire, puis vérifier que les copies de la liste servent toujours (même dossier, 2.8 à nouveau).

Si la restauration échoue : fermer STUdio et recopier le `.pi` de votre sauvegarde la plus récente.

## Étape 5 – Interruption réelle (facultatif)

Uniquement si l'étape 2 est parfaite, sauvegarde faite, sur un seul appareil que l'on accepte de réinitialiser. Une fois 2.1 et une fois 2.4, en débranchant le câble de la Lunii.

Ce que cela apportera : la réaction **du firmware** à une carte interrompue, que rien d'autre ne montre. Ce que cela n'apportera pas : une preuve. Une ou deux interruptions réussies ne garantissent pas la suivante.

## Étape 6 – Autres machines

| Matériel | À faire | Ce que cela débloque |
|---|---|---|
| **Mac Apple Silicon** | étapes 1, 3.1, 3.4, 4 avec `macos-arm64` | la promesse la plus attendue. Aujourd'hui vérifiée avec une image disque seulement |
| Mac Intel | étapes 1, 3.1 | |
| Linux | étapes 1, 3.1, 3.4 | |
| **Firmware 2.x** | étapes 0 à 4 en entier | tout : jamais essayé par ce fork |
| Firmware 1.x | étapes 1 et 3.1, uniquement sur un appareil que l'on accepte de perdre | jamais essayé par ce fork |

Les deux appareils disponibles étant en 3.3, les deux dernières lignes demandent un volontaire.

## Relevé

À remplir pour chaque étape, puis à reporter dans `FIELD-VALIDATION.md` (sixième session) :

| Champ | |
|---|---|
| Date, empreinte de l'archive et commit | |
| Système et version | |
| Appareil (A ou B), firmware | |
| Étape et ligne | |
| Nombre de packs avant / après | |
| Attendu ? | oui / non |
| Ce qui a été observé, mot pour mot | |
| Journal conservé | oui / non |

**Décision**

- Étapes 0 à 4 conformes sur A et B → version candidate.
- Une ligne non conforme de l'étape 2 ou 4 → pas de version ; ouvrir une issue avec le relevé et le journal, sans numéro de série.
- Étape 6 non faite → la version peut sortir, en disant ce qui n'a pas été essayé.
