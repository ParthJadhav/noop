# Prototype : Plus et navigation globale

Fichier : [`index.html`](index.html). Il est autonome (HTML, CSS et JS natifs, sans réseau ni CDN). Il s'ouvre directement dans un navigateur, en viewport 360 à 430 px. Sur grand écran, un panneau « hors application » apparaît à côté du téléphone.

Sources : `docs/design/ANDROID_REDESIGN_BOARD.md` §3 (en particulier §3.3 et §3.4), `docs/design/prototypes/README.md` (contrat) et `android/app/.../ui/AppRoot.kt` (`Destination`, `drawerGroups`, `GlassBottomBar`, `MoreScreen`). Aucun code Android n'est modifié.

## Écrans couverts

| Écran | Rôle dans la maquette |
|---|---|
| Barre racine | Accueil · Tendances · Sommeil · Plus, toujours visible, flottante (capsule). |
| Plus (`more`) | Page réorganisée en 4 sections explicites, toutes dépliées. Avatar en haut à gauche, accès Paramètres, filtre. |
| Accueil, Tendances, Sommeil | **Racines factices** : seuls les points d'entrée vers d'autres écrans sont réels. Aucune donnée de santé, uniquement des emplacements. |
| Écran enfant générique | Un écran par route de Plus, avec X en haut à gauche, origine et cible de retour. Le contenu réel est couvert par d'autres prototypes. |
| Feuille « Actions rapides » | Ouverte par le « + » d'Accueil (4 lignes de `quickActions`). |

## Parcours cliquables

1. **Plus → enfant → retour.** Plus → Séances → X : retour à Plus, avec défilement conservé.
2. **Avatar → Paramètres → Centre de tests.** Retour pas à pas : Centre de tests → Paramètres → origine (Accueil ou Plus).
3. **Onglets.** Un onglet remet la pile à `[today, onglet]`. Back sur une racine autre qu'Accueil ramène à Accueil. Back sur Accueil affiche un message : l'app se fermerait.
4. **Liens internes réels**, câblés comme dans `AppRoot.kt` : Santé → signe vital, Carnet de labo, Dossier fusionné ; Stress → Respiration ; Appareils → Sources de données ; Journal → Hub d'analyses ; FC en direct → Appareils ; Sommeil → Journal.
5. **Bascule « Actuel / Cible »** (panneau latéral). Elle rend visible le défaut du board §3.4.4 :
   - **Actuel** : `navigateTopLevel` (`popUpTo(start)`) est utilisé pour des enfants. Le X ramène alors à Accueil au lieu de l'origine, et un avertissement s'affiche sur l'écran.
   - **Cible** : tout enfant est un push (`navigateChild`, à implémenter).
6. **Filtre** de Plus (titre FR, titre EN du code ou route) avec état vide et bouton « Effacer le filtre ». Un en-tête de section replie ou déplie sa liste.

## Navigation globale

- **État actif.** Comme `GlassBottomBar` : Accueil, Tendances et Sommeil s'allument sur leur racine. **Plus reste allumé sur tout écran qui n'est pas l'une de ces trois racines**, donc aussi sur Paramètres ouvert depuis l'avatar d'Accueil. C'est le comportement du code, repris tel quel. À valider : est-ce voulu pour un écran ouvert depuis Accueil ?
- **Profil.** L'avatar en haut à gauche d'Accueil et de Plus ouvre `settings`. Plus a aussi un bouton engrenage et la ligne « Paramètres » (même route).
- **Pile.** Le panneau latéral affiche la pile en direct, avec « Back système » et « Réinitialiser ».
- **Libellés.** Les libellés FR sont des propositions. Les chaînes du code sont en anglais (`R.string.nav_*`), la traduction est à valider.

## Plus : inventaire et correspondance avec `Destination`

26 entrées existent dans `drawerGroups`. Le prototype en montre 27 : celle en plus est **Hydratation**, que le board §3.3 place dans « Corps et activité » alors qu'elle n'est aujourd'hui atteinte que par la carte d'Accueil.
Tous les boutons de ligne appellent `navigateTopLevel(route)` aujourd'hui (`MoreScreen(onNavigate)`). La cible les rend enfants (push).

### Corps et activité (ex-« Body », 9 entrées existantes + Hydratation)

| Libellé proposé | Route | `Destination` | Remarque |
|---|---|---|---|
| Séances | `workouts` | `Workouts` | |
| Santé | `health` | `Health` | |
| Signes vitaux | `vital_signs` | `VitalSigns` | Mène à `vital_detail/{key}` (`VitalSignsDetail`), non listé dans Plus. |
| Stress | `stress` | `Stress` | X existant (local). |
| Respiration | `breathe` | `Breathe` | |
| FC en direct | `live` | `Live` | |
| Intervalles | `intervals` | `Intervals` | |
| Rythme | `rhythm` | `Rhythm` | Badge « Expérimental » : l'écran se protège par un consentement, désactivé par défaut. |
| Hydratation | `hydration` | `Hydration` | **Ajout du board**, absent de `drawerGroups`. Badge « Suivi optionnel ». À valider. |
| Carnet de labo | `lab_book` | `LabBook` | |

### Comprendre (ex-« Insights », 6)

| Libellé proposé | Route | `Destination` |
|---|---|---|
| Hub d'analyses (EN : « What Moves You ») | `insights_hub` | `InsightsHub` |
| Intelligence | `intelligence` | `Intelligence` |
| Coach | `coach` | `Coach` |
| Journal et analyses (EN : « Insights ») | `insights` | `Insights` |
| Explorer | `explore` | `Explore` |
| Comparer | `compare` | `Compare` |

### Données et appareils (ex-« Data », 5)

| Libellé proposé | Route | `Destination` |
|---|---|---|
| Appareils | `devices` | `Devices` |
| Sources de données | `data_sources` | `DataSources` |
| Sauvegarde | `backup_sync` | `BackupSync` |
| Dossier fusionné (EN : « Your Data, Fused ») | `fused_record` | `FusedRecord` |
| Apple Santé | `apple_health` | `AppleHealth` |

### Réglages et aide (ex-« App », 6)

| Libellé proposé | Route | `Destination` | Remarque |
|---|---|---|---|
| Paramètres | `settings` | `Settings` | Aussi via l'avatar. |
| Alarmes | `smart_alarm` | `SmartAlarm` | |
| Notifications | `notifications` | `Notifications` | |
| Automatisations | `automations` | `Automations` | |
| Support | `support` | `Support` | Aussi accessible depuis Accueil dans le code actuel (`onSupport`). |
| Centre de tests | `test_centre` | `TestCentre` | Badge « Diagnostic ». Atteint aussi depuis Paramètres. |

### Routes `Destination` hors de Plus

| Route | `Destination` | Où la maquette la montre |
|---|---|---|
| `today`, `trends`, `sleep`, `more` | `Today`, `Trends`, `Sleep`, `More` | Barre racine. |
| `coupled_view` | `CoupledView` | Carte d'Accueil « Vue couplée » (optionnelle, désactivée par défaut). Absente de `drawerGroups`. |
| `vital_detail/{key}` | `VitalSignsDetail` | Exemple `vital_detail/rhr`, depuis Santé, Signes vitaux ou une carte d'Accueil. |
| `hydration` | `Hydration` | Aussi carte d'Accueil. |

Les 33 valeurs de `Destination` se retrouvent ainsi : 4 racines, 26 dans `drawerGroups`, plus `coupled_view`, `vital_detail/{key}` et `hydration`.

## Boutons et effet dans le code Android

| Contrôle | Maquette | Équivalent Android |
|---|---|---|
| Onglet | Remet la pile à `[today, onglet]` | `navigateTopLevel(dest.route)`, seulement si la route diffère de l'actuelle |
| Avatar (Accueil, Plus) | Ouvre `settings` | `onOpenSettings` → `navigateTopLevel("settings")` (Accueil). Sur Plus : ajout du board. |
| Batterie (Accueil) | Ouvre `devices` | `onOpenDevices` → `navigateTopLevel` |
| « + » (Accueil) | Feuille d'actions rapides | `showQuickActions` (`ModalBottomSheet`) |
| Ligne de Plus | Ouvre l'enfant | `onNavigate(dest.route)` → `navigateTopLevel` ; cible : `navigateChild` |
| X ou Back système | Dépile | `nav.popBackStack()` |
| Filtre de Plus | Filtre les lignes | Ajout du prototype, non prévu au board : à valider |
| Sections repliables | Repli ou dépli, état en mémoire | `MoreSectionPrefs` existe ; cible du board : tout déplié par défaut |

## États montrés

Navigation active ou inactive, section dépliée ou repliée, filtre sans résultat, avertissement de retour incohérent (mode « Actuel »), message de sortie de l'app. Le prototype ne représente ni valeur, ni zéro, ni absence, ni calibration, ni état périmé de données santé : il n'affiche aucune donnée.

## Décisions

- Les sections sont toutes dépliées au départ, comme le demande le board §3.3. Le repli reste possible.
- Les lignes n'ont qu'un titre, sans description. Aucune capacité n'est affirmée sans preuve dans le code ou le board.
- Les cibles tactiles font 48 px minimum (lignes de Plus : 56 px).
- Couleur et icône ne portent pas seules un état : l'onglet actif a un poids de police, les badges ont un mot.

## Inconnues

- Liens vers les prototypes voisins (`../today/`, `../sleep/`, `../trends/`, `../settings/`, `../devices/`, `../health/`, `../stress/`, `../workouts/`) : les noms de dossier sont des hypothèses, non vérifiées (le dossier `prototypes/` ne contenait que son README).
- Effet réel de `saveState` et `restoreState` sur la pile en revenant sur un onglet : non simulé, à valider sur appareil.
- Ordre et regroupement définitifs de Plus, placement d'Hydratation, comportement du bouton Back sur Accueil : à valider.
- Les icônes sont génériques ; l'app utilise `Icons.Filled.*` (cf. `Destination.icon`).
