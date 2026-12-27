# 3. Publier et présenter le projet

*Proposition, et textes en brouillon. Rien n'est décidé, publié ni envoyé.*

## Point de départ

**Faits**
- Le projet d'origine a 851 étoiles et n'a pas publié depuis la 0.4.2. C'est là que se trouvent les utilisateurs.
- Ce fork a 0 étoile. Sa dernière préversion a été téléchargée 12 fois.
- `ANNOUNCE.md` contient encore l'annonce de la 0.4.2, et l'adresse du site sur la page GitHub est celle du projet d'origine.
- La bibliothèque mhios n'est plus en ligne. Lunii.QT est l'outil actif pour gérer un appareil.

**Hypothèse** : beaucoup d'utilisateurs de STUdio ignorent que ce fork existe et restent bloqués sur Java, les Mac récents ou le port occupé.

## Le message

> **STUdio, pour créer ses histoires et les mettre sur sa Lunii. Sans rien installer d'autre, et en prenant soin de la carte.**

Trois promesses, dans cet ordre, chacune vérifiable :
1. **Ça démarre** : une archive par système, Java compris.
2. **Ça prévient** : un transfert qui échoue dit pourquoi, et la liste des packs se rétablit.
3. **Ça reste ouvert** : même licence, mêmes formats, compatible avec les outils qui existent.

**À ne pas dire** : « sans risque », « compatible toutes versions », « successeur officiel ». Les appareils essayés sont deux, en firmware 3.3.

## Étapes

| Étape | Condition pour passer à la suivante |
|---|---|
| **1. Fusionner** (document 1), en partie fait | CI verte sur `master`. Chaque PR suit ses propres conditions |
| **2. Qualifier** (document 2) | étapes 0 à 4 conformes, sur le code à publier |
| **3. Préversion** `0.5.0-rc.1`, sans annonce large | trois à cinq volontaires, dont un Mac Apple Silicon et si possible un firmware 2.x |
| **4. Version** `0.5.0` | deux semaines sans perte de données signalée |
| **5. Annoncer** | |

Pourquoi `0.5.0` : la façon d'installer, l'éditeur et l'écriture sur l'appareil changent. Un numéro distinct du projet d'origine évite aussi la confusion.

À la publication, vérifier que chaque archive jointe vient du workflow *Packages* du commit étiqueté, et joindre ses empreintes SHA-256.

## Reconnaître les personnes

À faire avant toute annonce.

| Qui | Quoi | Où le dire |
|---|---|---|
| **marian-m12l** | A créé STUdio et l'essentiel de la rétro-ingénierie | première phrase de toute annonce |
| **lgnap** | 10 PR fusionnées, 7 ouvertes : les tests des formats sur lesquels tout repose, la sécurité de la page, les versions multiples, l'ordre des packs essayé sur un appareil, le guide de contribution | nommé dans les notes de version, avec la liste de ses apports |
| **o-daneel** | Lunii.QT et la documentation du firmware V3 | notes de version, « Voir aussi » |
| **kairoh** | L'idée des adresses relatives, reprise par lgnap | `docs/FORK.md`, déjà fait |
| **appenzellois** | Le guide illustré du wiki | README, déjà fait |
| **jersou, kaelhem, sebbelese** | studio-pack-generator, Moiki, mhios | « Voir aussi » |
| Les autres auteurs du projet d'origine | Leurs commits | `docs/FORK.md`, déjà fait |

Fusionner les PR de lgnap avec un commit de fusion garde ses commits à son nom. Une partie est signée « Claude Tuxedo » : lui demander sous quel nom il ou elle souhaite apparaître.

**L'usage d'une IA** : la recommandation est de le dire simplement. Les commits le montrent déjà, et l'apprendre après coup abîmerait la confiance. Une phrase suffit, elle est dans le brouillon.

## Où, dans quel ordre

1. **marian-m12l d'abord**, par un message personnel, avant toute annonce. Ne rien publier dans le projet d'origine sans son accord.
2. **Dans l'application** : `ANNOUNCE.md` s'affiche au démarrage chez les utilisateurs du fork.
3. **Notes de version** sur GitHub.
4. **Les mainteneurs voisins** (Lunii.QT, studio-pack-generator, Moiki) : signaler que les formats restent compatibles, proposer un lien réciproque.
5. **Forums et groupes de parents**, seulement après la version stable. Lire d'abord les règles de chaque lieu.

Pas de message dans les issues du projet d'origine, même pour aider : répété, cela ressemblerait à de la publicité. Une réponse à qui demande explicitement, oui.

## Accueillir ceux qui arrivent

- Épingler une issue « Essayer la préversion » qui renvoie au protocole.
- Étiquettes `bon début`, `besoin d'un appareil`, `traduction`. Tout le monde n'a pas de Lunii, et beaucoup de tâches n'en demandent pas.
- Une première réponse sous une semaine, même pour dire « vu ».
- Sur la page GitHub : corriger l'adresse du site, préciser la description.

## Risques

| Risque | Réponse |
|---|---|
| Un utilisateur perd des packs | Avertissement en tête du README, sauvegarde décrite, restauration intégrée. Retirer la version si deux signalements concordent |
| Marque Lunii | Garder « non affilié ». Jamais de contenu officiel, ni de procédure pour lire un pack officiel |
| Archives non signées, bloquées par macOS ou Windows | Le README l'explique. Une signature demande un certificat payant |
| Le service des noms officiels change | Les noms déjà connus restent. `-Dstudio.db.refresh=false` coupe la demande |
| Une seule personne maintient | Partager le droit de fusion |

## Brouillons

### `ANNOUNCE.md`, à remplacer le jour de la version

> ### STUdio 0.5.0
>
> Cette version est faite pour démarrer partout, et pour prendre soin de votre carte : Java est inclus, un transfert interrompu se rattrape, et la liste de vos packs est sauvegardée et peut être rétablie. L'éditeur s'utilise aussi au clavier.
>
> Essayée sur deux Lunii en firmware 3.3. Si vous avez un autre modèle, gardez une copie de votre carte, et racontez-nous.
>
> Merci à **marian-m12l**, qui a créé STUdio, et à **lgnap**, dont le travail est partout dans cette version.

*(« Essayée sur deux Lunii » n'est à écrire que si le relevé du document 2 le confirme. Le fichier est affiché en anglais et en français : la version anglaise est à écrire en même temps.)*

### Notes de version

> **STUdio 0.5.0**
>
> STUdio a été créé par marian-m12l. Cette version du fork doit beaucoup à lgnap.
>
> **Installer** – Une archive par système, Java compris. Démarre aussi sur Mac Apple Silicon.
>
> **Votre appareil** – Un transfert qui échoue nettoie derrière lui et dit pourquoi. Ce qui traîne sur la carte peut être déplacé sur l'ordinateur. La liste des packs est sauvegardée à chaque changement, et se rétablit depuis la page.
>
> **Vos histoires** – Plusieurs versions d'une même histoire *(lgnap)*. Ajout d'un pack copié depuis une carte *(lgnap)*. Ordre des packs au-delà de l'écran *(lgnap)*. Éditeur utilisable au clavier, et plusieurs pertes à l'enregistrement corrigées.
>
> **Sécurité** – La page ne répond plus aux autres pages ouvertes sur l'ordinateur, et tout texte reçu est nettoyé *(lgnap)*. Outils de construction à jour.
>
> **Essayé sur** *(à remplir d'après le relevé)*. **Jamais essayé sur** les firmwares 1.x et 2.x.
>
> Une partie du code a été écrite avec l'aide d'une IA, sous la responsabilité du mainteneur, et relue. Les commits le précisent.

## Ce qui revient au mainteneur

- La décision de publier, et sa date.
- Les contacts avec les personnes citées.
- Le partage éventuel des droits.
- Le certificat de signature, s'il en faut un.
