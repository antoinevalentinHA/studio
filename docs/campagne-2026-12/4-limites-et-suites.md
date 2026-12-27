# 4. Limites restantes et chantiers différés

## Ce qui n'est pas prouvé

| Sujet | Ce que l'on sait | Ce qui manque |
|---|---|---|
| Tout le candidat | Tests, CI, volume monté à la place de la carte | **Une vraie Lunii** (document 2) |
| Coupure de courant, carte arrachée | Les erreurs ordinaires sont traitées, la liste peut être rétablie | Aucune garantie possible : FAT32 n'a pas de journal, et rien ne prouve que la carte a tout écrit |
| Firmwares 1.x et 2.x | Prévus par le code d'origine | Jamais essayés par ce fork |
| Mac Apple Silicon | L'archive démarre et voit une image disque en CI | Un vrai Mac avec un vrai appareil |
| Fichiers tenus par un antivirus sous Windows | Refus simulés dans les tests | Un vrai antivirus |
| Lecteur d'écran | Tout est utilisable au clavier | Aucun essai |
| Service des noms officiels de Lunii | L'ancien catalogue reste si la demande échoue | Personne n'a vérifié que le service répond encore |
| Durée d'un transfert | STUdio attend maintenant que la carte ait reçu les fichiers | La mesure, à l'étape 3.3 du protocole |

Les PR #69 à #86 ont été relues deux fois par des agents indépendants, qui sont des IA. **Aucune n'a été relue par une personne** autre que, le cas échéant, le mainteneur.

## Défauts connus, laissés tels quels

- **Remplacer un pack par une version plus ancienne** (#60) : la question propose « Remplacer », mais le driver refuse un pack déjà présent sur un appareil récent. Rien n'est perdu. Contournement : retirer d'abord le pack de l'appareil. Sur un appareil ancien, l'envoi ajouterait un doublon.
- **Zip d'un dossier de pack** (#67) : un zip fait par macOS (avec `__MACOSX/`) ou aux chemins en `\` n'est pas reconnu.
- **Deux STUdio à la fois sur des ports différents** ne se protègent pas l'un de l'autre. N'en lancer qu'un.
- **Une copie valide d'une carte à la racine d'une clé** est prise pour un appareil, en détection par partition.
- **Un pack ou un nœud sans nom** s'ouvre sous « Pack title » ou « Stage title », et s'enregistre ainsi.
- **Dans l'éditeur**, après un clic sur un bouton d'un nœud, *Suppr* ne fait rien : cliquer d'abord ailleurs sur le nœud. L'étiquette lue pour un port n'est à jour qu'une fois le port redessiné.
- **Le serveur ne vérifie pas l'en-tête `Host`**. Le faire casserait un mandataire local avec authentification, usage documenté.
- **Archives non signées** : macOS et Windows avertissent à l'ouverture.
- **101 avis de sécurité** restent dans les outils de construction JavaScript, dont 6 critiques, contre 290 et 20 avant #86 (`yarn audit`, décembre 2026).
- **`ANNOUNCE.md`** contient encore l'annonce de la 0.4.2 d'origine, et c'est elle que l'application affiche. À remplacer le jour de la version.

## Chantiers différés

Aucun n'est commencé. Dans l'ordre d'utilité :

1. **Un vrai remplacement de pack sur l'appareil**, sûr en cas d'interruption. Il rendrait #60 complète.
2. **La bibliothèque de diagrammes, puis React.** La version utilisée exige React 16. Les tests de #82 protègent le comportement de l'éditeur pendant ce passage.
3. **L'outil de construction** : `react-scripts` n'est plus maintenu. C'est aussi la voie pour réduire les avis de sécurité.
4. **Vert.x 3**, plus maintenu.
5. **Un verrou entre deux STUdio**, quel que soit le port.
6. **D'autres langues**, relues par des personnes dont c'est la langue.
7. **Des archives signées**, si quelqu'un finance les certificats.

## Décisions qui attendent le mainteneur

- Qualifier avant ou après avoir fusionné. Le code est le même dans les deux cas, si l'arbre est celui du document 1.
- Le sort de #59 et de #61.
- L'issue #45 : accepter ou non une adresse d'écoute réglable.
- Le numéro de la prochaine version. Le document 3 propose `0.5.0`.
