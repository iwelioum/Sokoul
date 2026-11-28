# Sokoul — Refonte des Réglages

## Direction artistique et brief de réalisation

Faire entrer les Réglages dans l’univers des panneaux audio du lecteur Sokoul, avec le niveau de finition d’une interface Apple TV. À l’ouverture, le titre et le profil installent la hiérarchie. Le regard va ensuite au seul élément éclairé, la ligne sous le focus de la télécommande. Au doigt, la pression disparaît dès le relâchement ou le début du défilement.

Reprendre de Formuler MYTVOnline 4 le rangement par profil et par appareil ainsi que le regroupement des sources. Prendre les panneaux audio de Sokoul comme référence de matière, de lumière, de typographie et de comportement. Faire valider les maquettes et les interactions Figma par le propriétaire avant le premier changement de code.

## 1. Composition et langage visuel

| Couche | Traitement à prototyper |
|---|---|
| Fond | Noir graphite, autour de `#090909`. Un reflet argenté large part du haut à droite. Le noir reste dominant derrière la navigation et au bas du cadre. |
| Navigation | Colonne ouverte sur le fond, avatar et nom en tête, deux familles espacées. La catégorie ouverte garde une surface graphite légèrement plus claire et un filet argent discret. |
| Panneau | Une grande surface de verre fumé, dessinée par un filet argenté d’un pixel de maquette et un reflet décentré sur la tranche supérieure. Sous le titre, la matière s’assombrit pour donner aux libellés un support stable. Les groupes sont rythmés par l’espace et des séparations fines. |
| Typographie | Conserver la famille utilisée par le lecteur. Donner au titre « Réglages » assez d’ampleur pour établir la hiérarchie dès l’ouverture. Employer une graisse moyenne et une chasse légèrement resserrée. Aligner les valeurs sur un axe commun et réserver les petites capitales aux deux familles. |
| Contrôles | Réutiliser les icônes du produit. L’icône de droite annonce le geste quand il y a ambiguïté. Chevron pour ouvrir une page, coche pour une valeur active, interrupteur pour une bascule immédiate. |
| Palette et états | Graphite, gris argent et blanc nacré `#F8F5ED`. Réserver la surface la plus claire au focus. Les cartes de service utilisent une pastille pleine ou creuse et un état textuel. Le rouge sert aux erreurs ou aux actions destructives quand il est déjà prévu dans les jetons Sokoul. |

Donner au focus la finition d’une tranche de verre éclairée. Dans le panneau, la ligne sous la télécommande prend un blanc nacré légèrement dégradé, avec un texte graphite et une ombre courte. Sa taille et sa position restent stables. Le menu de choix reprend le reflet du panneau sur une surface plus dense. Dans « Sources de contenu », chaque carte garde le même ordre de lecture, avec une icône sobre, le nom du service et son état. L’aperçu des sous-titres reprend le cadrage du lecteur, avec une surface plus généreuse pour juger directement la taille et le fond du texte.

**Composition de référence à 1 920 × 1 080.** Tester des marges latérales de 72 à 88 px, une colonne de 350 à 420 px, une gouttière de 24 à 32 px et des lignes de 60 à 72 px. Essayer un titre de panneau autour de 44 à 52 px et des libellés autour de 24 à 28 px. Ce sont des points de départ Figma en pixels de frame. L’implémentation utilise les contraintes et les unités du produit et doit tenir avec des libellés longs et une échelle de texte plus élevée.

**Trois moments à soigner.** Le contour blanc apparaît dès le mouvement du D-pad. Une sous-page glisse de quelques pixels dans le panneau en gardant la colonne et l’en-tête en place. L’aperçu des sous-titres réagit à la modification de la taille, du fond ou du contour lorsque ces paramètres existent. Pour le prototype, essayer 140–180 ms pour une sous-page et 80–120 ms pour l’enfoncement. Le focus et la validation prennent effet immédiatement. En mode mouvement réduit, le rendu peut changer instantanément.

Sur Formuler, reproduire le verre avec des surfaces statiques et des gradients précomposés si le flou réel nuit à la fluidité. Tester de longues séries de déplacements et mesurer le coût avant de retenir un effet graphique.

## 2. États visuels et commandes

| État | Apparence | Comportement |
|---|---|---|
| Catégorie active | Surface graphite relevée et filet argent | Persiste quand le focus quitte la colonne. |
| Focus D-pad ou clavier | Dans le détail, fond nacré et texte graphite. Dans la colonne, contour blanc. | Une seule cible. Reprendre la silhouette de `PanelOption` et conserver la géométrie de la ligne pendant le déplacement du focus. |
| Survol souris | Variation discrète du fond | La sortie de la zone le retire. Le stylet suit la politique de survol déjà supportée sur le produit. |
| Pression tactile | Enfoncement léger type `PressSurface` | Uniquement pendant l’appui. Relâchement, annulation ou défilement effacent le retour visuel. |
| Valeur choisie | Coche dans le choix ou position de l’interrupteur | La valeur garde son état pendant que le contour blanc passe sur une autre option. |
| Arrivée depuis la recherche | Focus sur TV et clavier, repère local temporaire au doigt | Le résultat ouvre le bon panneau et amène la ligne à l’écran avant de lui donner le focus. |

- **Choix.** Afficher la valeur sur la ligne. `OK`, clic ou toucher ouvre un `GlassMenu` ancré à la ligne, repositionné si le bord de l’écran gêne. Le focus initial est sur la valeur enregistrée. Valider applique une seule modification et referme la liste. Retour ou Échap ferme la liste et restaure le focus de la ligne. Sur tablette portrait, adopter une feuille basse si la liste ne tient pas près de son ancre.
- **Interrupteurs.** Toute la ligne constitue la cible. La position du curseur et les sémantiques d’accessibilité portent l’état. L’intitulé et la valeur restent lisibles quand la ligne est focalisée.
- **Ordre des préférences.** Réutiliser `HomeRowsScreen` comme référence pour deux listes de priorité et l’ordre des langues audio. Au D-pad, proposer des actions Monter et Descendre accessibles sur la ligne. Après un déplacement, le focus suit l’élément. Au toucher, les mêmes actions restent disponibles. Une poignée de glisser-déposer peut compléter ces commandes si le prototype le justifie. Recharger la page pour vérifier la persistance du nouvel ordre.
- **Actions avec conséquence importante.** Pour effacer l’historique ou réinitialiser l’affichage, indiquer précisément les données concernées dans la confirmation. Donner le focus initial à Annuler. Montrer le résultat de l’action et ramener l’utilisateur à son point de départ.

## 3. Architecture des contenus

| Famille | Page | Contenu et présentation |
|---|---|---|
| Pour ce profil | Profil | Avatar, nom, Changer de profil, choix au démarrage, contrôle parental ou profil enfant. |
| Pour ce profil | Lecture | Démarrage et épisode suivant, qualité et taille maximales, format d’image, Stabilité de la lecture. Décrire le réglage de mémoire tampon uniquement lorsque son effet mérite une aide. |
| Pour ce profil | Langues et sous-titres | Langues audio ordonnées, langue des sous-titres, apparence et aperçu en direct. Reprendre le rendu des sous-titres du lecteur. |
| Pour ce profil | Affichage | Rangées de l’accueil, entrées du menu, couleur d’accent, bandes-annonces automatiques, économiseur d’écran et réinitialisation de l’affichage. |
| Pour cet appareil | Sources de contenu | Cartes Chaînes TV, Real-Debrid, Sous-titres, Serveur Sokoul, Clés expertes. Afficher l’état réel, puis ouvrir la configuration existante dans le panneau. Recherche avancée ouvre les services et deux listes pour les priorités des sources et des hébergeurs. |
| Pour cet appareil | TV en direct | Zapping, favoris en tête, aperçu en direct, format du flux, décalage du guide TV et abonnement. L’engrenage de la page TV ouvre directement cette destination. La carte Chaînes TV et la ligne Abonnement partagent le même écran de configuration. |
| Pour cet appareil | Langue de l’interface | Choix de la langue de Sokoul, avec la valeur courante visible. |
| Pour cet appareil | Outils et maintenance | Débrider un lien, vider le cache, oublier les échecs, effacer l’historique, à propos et crédits. |

**Sources de contenu.** Donner aux cartes une place dans la hiérarchie, avec un service, un état textuel et une action claire. Maquetter notamment « Connecté », « À configurer », « Vérification… » et une erreur récupérable. Afficher ces états selon les capacités des services existants. Réutiliser les états et les feuilles d’`OnboardingModel`, ainsi que les formulaires existants, dont ceux de `SetupScreen` quand ils sont partagés avec le démarrage. Les écrans de saisie se présentent dans le panneau ou dans une étape dédiée en portrait.

**Libellés FR/EN.** Employer « Adresse du serveur Sokoul », « Décalage du guide TV », « Services de recherche », « Ordre des hébergeurs ». Indexer les anciens termes ou noms internes comme alias lorsque cela aide à retrouver une ligne. Dans « Clés expertes », identifier les services par leur nom quand il est nécessaire pour saisir la bonne clé. Vérifier la portée réelle de chaque réglage avant de l’afficher sous une famille. Si un réglage présenté dans le brief est stocké pour l’appareil entier, documenter l’écart dans OpenSpec et rendre sa portée explicite avant de déplacer son stockage.

## 4. Navigation adaptative et recherche

- **TV et PC en paysage.** Deux panneaux, une seule pile de navigation. Un déplacement vertical dans la colonne déplace le focus sans ouvrir de page. OK ouvre la catégorie et entre dans son panneau. Flèche droite rejoint la zone de contenu. Flèche gauche, depuis le bord du panneau et hors contrôle capturant la touche, rejoint la catégorie active. Garder la dernière cible valide par page. En changeant de catégorie, prévoir une cible de repli déterministe.
- **Tablette paysage.** Garder deux panneaux quand la largeur permet d’afficher les libellés et les valeurs à une taille confortable. Utiliser les contraintes de fenêtre et l’échelle de texte avec `Form.tablet`. Le défilement d’un panneau n’emporte pas l’autre. La souris ou la télécommande restent utilisables après un geste tactile.
- **Tablette portrait.** Afficher la recherche et l’index des catégories, puis pousser le détail sur une seule colonne avec retour visible. Lors d’une rotation, préserver la page, la recherche ouverte et la position utile. Éviter de prendre le focus visuel du doigt pour le focus D-pad.
- **Retour.** Fermer l’élément au premier plan, puis dépiler un niveau. Sur une sous-page, afficher le fil d’Ariane correspondant, par exemple « Réglages › Langues et sous-titres › Langues audio ». En entrée depuis l’engrenage TV, sortir de la racine du parcours vers la page TV avec son contexte de sélection.
- **Recherche.** Construire l’index des réglages visibles à partir des mêmes définitions que les écrans, avec identifiant de page et de ligne, intitulés FR/EN et alias. Normaliser la casse et les accents, classer d’abord le libellé exact, puis les préfixes et les alias. Pour « buffer », trouver « Stabilité de la lecture ». Pour « XMLTV », trouver « Décalage du guide TV ». Afficher l’intitulé, le chemin et, si elle aide au repérage, la valeur courante non sensible. Après validation, ouvrir la destination même si la ligne se trouve plus bas dans une liste chargée à la demande. Retour restaure la requête, le défilement et le résultat d’origine. Prévoir le vide et l’absence de résultat.

## 5. Maquettes Figma à valider

Créer le fichier dans Figma après connexion au compte prévu pour le projet. Relever d’abord les jetons existants de `theme/Theme.kt`, notamment `Glass`, `Palette`, `Corners` et les variantes de `PanelType`. Construire les composants avec Auto Layout et exposer les propriétés et variantes utiles pour les lignes, interrupteurs, cartes, choix, navigation et ordre des éléments.

| Planche | Ce qu’elle doit montrer |
|---|---|
| Accueil des Réglages | TV 1 920 × 1 080, tablette paysage, tablette portrait. Inclure les huit catégories et un exemple de valeur longue. |
| Lecture | Focus sur Qualité maximale, liste fermée puis ouverte, différentiateur entre option focalisée et option cochée. |
| Langues et sous-titres | Aperçu, deux tailles visibles et parcours de modification de l’ordre audio. |
| Sources de contenu | Cartes et états, configuration d’un service existant, accès à Recherche avancée et déplacement d’un hébergeur. |
| TV en direct | Entrée depuis l’engrenage, exemple de décalage et accès à l’abonnement. |
| Recherche et tactile | Résultat par alias, saut vers une ligne, retour aux résultats, écran portrait après deux touchers et un défilement. |

Prototyper trois parcours complets. Sur TV, changer une valeur et revenir à la même ligne. Sur tablette, rechercher un réglage puis poursuivre après rotation. Dans Sources, ouvrir un service à configurer et réordonner un hébergeur. Pour la revue visuelle, joindre la capture du panneau audio Sokoul et placer les frames « Lecture » et « GlassMenu ouvert » côte à côte. Comparer la matière, les angles, le traitement du focus, la densité des choix et la lisibilité à distance. Organiser une ronde de corrections avec le propriétaire, puis valider les frames, les états et les transitions avant le code.

## 6. Séquence de réalisation après validation Figma

1. **OpenSpec.** Créer le changement `openspec/changes/settings-redesign/` avec ses métadonnées, `proposal.md`, `design.md` et `tasks.md`. Consigner les décisions de navigation, de portée, de focus, de recherche et de réutilisation. Ajouter les deltas `settings-navigation`, `settings-search` et `touch-input` avec exigences et scénarios. Associer une vérification à chaque tâche. Exécuter `openspec validate settings-redesign --strict`.
2. **Correctif tactile indépendant.** Dans `ui/Focus.kt`, vérifier l’audit de `tvFocusable`. Exclure les événements `PointerType.Touch` de `Enter` et `Move` pour le survol. Effacer l’état transitoire au relâchement, à l’annulation et à la perte du focus, en distinguant explicitement un survol souris valide. Ne jamais faire d’un toucher un événement `lastWasMouse`. Tester `LocalHoverOnly`, la navigation distante et la souris dans la même session. Le test principal vérifie zéro résidu de focus tactile après le relâchement. Une sélection fonctionnelle peut continuer d’exister.
3. **Socle de navigation.** Remplacer les positions fixes de `library/SettingsScreen.kt` par un modèle de familles, catégories, pages et sous-pages. Garder des identifiants stables pour les destinations, les lignes et la restauration du focus. Intégrer `HomeRowsScreen`, `AudioLanguagesScreen` et `InterfaceLanguageScreen` au panneau. Gérer Retour sur `KEYCODE_BACK`, Échap et contrôle tactile.
4. **Composants partagés.** Partir de `PanelOption`, `GlassMenu`, `PressSurface`, `RowToggle` et `MoveButton`. Remplacer `ChoiceRow` dans les Réglages par le composant à liste. Mutualiser le réordonnancement et les interrupteurs. Supprimer les variantes `RowFill` et les positions `SettingsColumnX` du parcours refondu en vérifiant leurs autres usages.
5. **Migration des réglages.** Déplacer le contenu par petits lots. Conserver les clés, les valeurs déjà enregistrées, les ordres personnalisés et les comportements existants. Consolider l’aperçu TV et les états des services derrière une destination et une source d’état par fonction. Vérifier les entrées depuis `App.kt`, l’onboarding et `TvSettingsPanel` ou `ProviderAccountPanel`. Mettre à jour `L(...)` et `Strings.kt` au fur et à mesure.
6. **Recherche et intégration.** Générer l’index depuis le modèle. Faire ouvrir chaque résultat à la ligne et conserver son contexte au retour. Vérifier les routes imbriquées, la disponibilité conditionnelle des réglages, les changements de profil et la rotation pendant un parcours.

## 7. Recette et critères de livraison

| Vérification | Résultat attendu |
|---|---|
| Tactile Android / Compose | Toucher A, toucher B, défiler, toucher C. Une seule pression visible pendant le geste et aucune ligne laissée blanche après relâchement. La souris reprend son survol et le D-pad retrouve une cible. Placer le test dans le niveau Compose de `app/src/test` si configuré, sinon dans le harnais instrumenté existant. |
| Navigation et choix | Le focus suit la pile et le retour. Les listes ouvrent sur la valeur courante. Échap ou Retour annule une navigation sans changer de valeur. La ligne d’origine récupère le focus. |
| Données existantes | L’ordre des langues et des sources, les réglages par profil et les identifiants déjà configurés sont récupérés après mise à jour. Une remise à zéro affecte le périmètre annoncé. |
| Recherche et ordre | Les alias fonctionnent en FR et EN. L’index reflète les réglages accessibles. Un résultat imbriqué atteint sa ligne. Un élément réordonné reste focalisé et sa nouvelle position persiste. |
| Rendus de référence | Comparer les écrans de `:app:renderScreens` aux maquettes. Contrôler l’alignement des valeurs, le relief du verre, la lisibilité et le focus avec un libellé long. Vérifier que le reflet reste discret sur une TV et que le focus conserve son contraste en pièce lumineuse. Reprendre la grille de `PRODUCT.md` et `docs/design/cartography.md`. |
| Appareils | Galaxy Tab S7 FE en portrait et paysage, Google TV à la télécommande, puis Formuler lorsqu’il est disponible pour juger le focus, les répétitions D-pad et la fluidité réelle. Capturer les états clés et restaurer la rotation après les tests. |

```powershell
./gradlew.bat :app:test
./gradlew.bat :app:renderScreens -PrenderMode=settings -PrenderOutput=$env:TEMP\sokoul-renders
```

Pour les essais matériels, reprendre `tools/build-tv.ps1` et les captures `adb exec-out screencap`. Utiliser `cmd window fixed-to-user-rotation` et `wm user-rotation` selon la version de la tablette, puis rétablir son réglage de départ. Consigner dans le bilan de livraison les appareils effectivement testés et les écarts visuels restant à revoir.

## 8. Configuration de l’agent et choix des skills

Depuis la racine du dépôt Sokoul, installer le skill de découverte de Vercel pour le client utilisé par le projet. Dans l’exemple, l’agent est Claude Code. Pour Codex, passer `-a codex`. [Find Skills](https://www.skills.sh/vercel-labs/skills/find-skills) · [Documentation de la CLI](https://github.com/vercel-labs/skills/blob/main/docs/commands.md)

```powershell
npx skills add vercel-labs/skills --skill find-skills -a claude-code
npx skills add figma/mcp-server-guide --list
npx skills add figma/mcp-server-guide --skill figma-use figma-generate-design -a claude-code
npx skills find "Android TV Compose D-pad focus"
npx skills find "Compose window size adaptive layout"
```

| Étape | Skills et références | Travail attendu de l’agent |
|---|---|---|
| Direction artistique et maquette | Figma `figma-use` et `figma-generate-design`, avec `figma-create-new-file` si nécessaire | Examiner le panneau audio Sokoul. Identifier ses composants, sa palette et ses états de focus. Construire les frames éditables et une planche d’états. Vérifier la connexion Figma MCP et les droits sur le fichier. |
| Composants et variables | Figma `figma-generate-library` si le projet a besoin d’une bibliothèque de composants | Définir les variables de couleur, de rayon et de relief, puis les variantes de pression, de focus et de choix. Réutiliser la bibliothèque Sokoul si elle contient déjà ces composants. |
| Intégration après validation | `figma-implement-design` pour lire le contexte de design et comparer le rendu. Références Android officielles pour la navigation Compose. | Traduire les composants avec `PanelOption`, `GlassMenu` et les jetons Kotlin du projet. Vérifier Android TV, l’usage tactile et la reprise du focus après Retour. |

[Skills Figma officiels](https://help.figma.com/hc/en-us/articles/39166810751895-Figma-skills-for-MCP) · [Figma Implement Design](https://www.skills.sh/openai/skills/figma-implement-design) · [Focus dans Compose](https://developer.android.com/develop/ui/compose/touch-input/focus)

Pour chaque skill supplémentaire trouvé, lire le `SKILL.md` et les prérequis. Documenter le dépôt, le nom du skill et la tâche précise qu’il aide à accomplir. Pour les résultats Android génériques, vérifier qu’ils couvrent Jetpack Compose, le D-pad ou les classes de taille de fenêtre selon le besoin. Les instructions du dépôt et les composants Sokoul guident l’implémentation. La recherche de skills se fait pendant la préparation, puis le chantier suit les maquettes validées et le changement OpenSpec.
