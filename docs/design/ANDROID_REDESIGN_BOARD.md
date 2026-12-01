# NOOP Android — Board de refonte (référence développeurs)

> Statut : spécification écran par écran rédigée le 2026-12-01, puis complétée par l'état de livraison en §9.1.1. Les sections 2 à 8 décrivent la cible visuelle et fonctionnelle; l'implémentation et les validations récentes sont résumées en §9.1.1 et §11.
> Périmètre : **Android uniquement**. Apple/desktop reportés.
> Langue : français. Les textes d'interface proposés sont des libellés FR à passer par `tr(...)` / ressources `R.string.*`.
> Maquettes cliquables : [catalogue des prototypes Android](prototypes/index.html), avec un README par groupe et les limites de correspondance au code.

## Légende des étiquettes

| Étiquette | Sens |
|---|---|
| **[Existant]** | Constaté dans le code (symbole cité). |
| **À implémenter** | Décision de design prise pendant la rédaction. L'état actuel du code est consigné en §9.1.1; les anciennes étiquettes des sections 2 à 8 ne constituent pas un suivi à jour. |
| **À valider** | Hypothèse ou choix produit non confirmé. Ne pas livrer comme capacité réelle avant validation. |
| **[RÉF MANQUANTE]** | Aucune capture WHOOP disponible (détail activité/séance, détail récupération). On conçoit depuis le code, sans bloquer. |

Règle d'écriture : un texte FR affiché à l'utilisateur ne doit jamais affirmer plus que ce que le code sait prouver.

---

## 1. Objectif et non-objectifs

### 1.1 Objectif

Rendre l'usage quotidien lisible **en quelques secondes** :

1. **Au réveil** : (a) vérifier que la nuit est synchronisée et à quelle heure ; (b) lire sommeil / récupération / effort ; (c) ouvrir le sommeil complet.
2. **Dans la journée** : FC sur 24 h glissantes, activité du jour, moniteur santé, stress, tendances.
3. **Le soir** : choisir l'objectif (« Atteindre mon besoin » ou « Améliorer mon sommeil »), voir coucher/réveil recommandés, activer/couper l'alarme de la sangle, régler un programme hebdomadaire.
4. **Avatar (haut gauche) → Paramètres**, qui deviennent simples (liste de catégories, pas une page de 2 792 lignes).

Corriger : organisation, lisibilité, cohérence. Conserver la direction visuelle actuelle (dark graphite, tokens `Palette`). Se comporter comme une app **Material 3 native Android** (Back système, cibles 48 dp, grande police, TalkBack).

### 1.2 Non-objectifs

- Pas de refonte des tabs sans preuve : on garde **Today · Trends · Sleep · More** (`GlassBottomBar`, `drawerGroups` dans `AppRoot.kt`).
- Pas de clone des écrans WHOOP (§2.5, §10). Pas de reprise de leur wordmark, de leur nom de fonctionnalités marquées, ni de leur algorithme.
- Pas de compte ni serveur NOOP. L'app Android déclare déjà `INTERNET` pour vérifier/télécharger une release GitHub à la demande et pour le Coach IA facultatif configuré par l'utilisateur. Le suivi de santé et les fonctions essentielles restent locaux/offline ; aucun contexte santé ne part vers le Coach sans action explicite et consentement.
- Pas de changement de calculs (Rest, Charge, Effort, besoin de sommeil) **dans cette refonte UI**, sauf extractions explicitement listées en §9 (un fournisseur unique de besoin de sommeil).
- Pas d'affirmation santé non validée, pas de « nuit synchronisée » déduit de `lastSyncAt` seul.
- Pas d'iOS/macOS/Windows.
- Pas de modification des fichiers locaux en cours : `AppRoot.kt`, `HealthScreen.kt`, `StressScreen.kt` (bouton X) sont **préservés et étendus** (§3.4).

### 1.3 Faits de départ vérifiés dans le code

| Fait | Source |
|---|---|
| 4 tabs : Today / Trends / Sleep / More | `AppRoot.kt` → `GlassBottomBar`, `BarTab` |
| More = 26 destinations actuelles en 4 groupes (Insights 6, Body 9, Data 5, App 6) ; cible = 27 avec Hydratation ; Data et App **repliés par défaut** aujourd'hui | `drawerGroups`, `DrawerGroup.defaultExpanded`, `MoreSectionPrefs` |
| Avatar → Settings ; batterie → Devices ; `+` → actions rapides | `LiquidTodayHeader` (`TodayScreen.kt`), `QuickActionDisc`, `LiquidBatteryRing`, `quickActions` dans `AppRoot.kt` |
| `SettingsScreen.kt` ≈ 2 792 lignes : sections Photo, Profil, Unités, Apparence, Icône, Strap, Avancé (Expérimental 5/MG, Diagnostics, Export debug planifié, Santé & bien-être), Test Centre, Charge, Backup & restore, About | `SettingsSection`, `SettingsDisclosure` |
| Import `.noopbak` **sans confirmation** dans Settings (`importLauncher`) et DataSources ; `BackupSyncScreen` en a une (dialogue avant restauration) | `SettingsScreen.kt`, `DataSourcesScreen.kt`, `BackupSyncScreen.kt` |
| « Diffuser HR » a 2 sens : (1) téléphone rediffuse la FC en capteur BLE 0x180D (DataSources « Broadcast heart rate », marche sur toute WHOOP) ; (2) diffusion par le **firmware de la sangle**, 5/MG seulement, expérimental (Settings > Avancé `broadcastHr`, `vm.ble.setBroadcastHr`) | `DataSourcesScreen.kt`, `SettingsScreen.kt`, `MainActivity.kt` (commentaire « Distinct from the WHOOP strap's own broadcast HR ») |
| Retours locaux non commités : `StressScreen(onClose)` et `VitalDetailScreen(onClose)` avec `IconButton` X (`Icons.Filled.Close`), câblés `nav.popBackStack()` | `git diff` : `AppRoot.kt`, `StressScreen.kt`, `HealthScreen.kt` |
| `navigateTopLevel` fait `popUpTo(start){saveState}` + `launchSingleTop` + `restoreState` : utilisé **aussi** pour des destinations non-tab (Settings, Devices, Breathe, Sleep depuis Today…) | `AppRoot.kt` |

---

## 2. Principes, direction visuelle, tokens

### 2.1 Principes (testables en revue)

1. **Une question, une réponse en tête d'écran.** Chaque écran principal commence par la réponse à sa question (Accueil : « ma nuit est-elle arrivée et comment je vais ? »).
2. **Valeur réelle ≠ zéro ≠ absent ≠ en calibration ≠ chargement ≠ périmé.** Six états visuellement et textuellement distincts (§8).
3. **Fraîcheur et provenance toujours visibles** quand elles sont connues (« NOOP · calculé sur ce téléphone », « Importé · Apple Santé »).
4. **Parent/enfant.** Un écran enfant a un X en haut à gauche = Back système (§3.4).
5. **Un seul propriétaire par fonction** (sauvegarde, alarme, appareil) ; ailleurs, un raccourci qui renvoie au propriétaire (§3.3).
6. **Action sensible = confirmation explicite** (§7.3).
7. **Honnêteté matérielle** : l'alarme sangle est testée sur WHOOP 4.0 ; sur 5/MG elle est expérimentale et non confirmée (§6.4).
8. **Densité respirante** : 1 idée forte par carte, gros chiffres, légendes secondaires.

### 2.2 Direction visuelle cible

La direction approuvée s'inspire fortement des captures WHOOP fournies, tout en gardant l'identité, les mots, les données et les calculs de NOOP. La source normative des tokens est [`../../DESIGN.md`](../../DESIGN.md). Les prototypes HTML restent une étape de revue; l'application Android les transpose en composants Compose natifs et garde la navigation Today · Trends · Sleep · More.

Fond graphite, grandes valeurs, cartes charbon sans filets bleu marine, anneaux Score bien visibles, labels de métriques en capitales espacées, et couleurs sémantiques constantes. Les cartes WHOOP sont une référence de hiérarchie et de contraste, pas une source de marque ou de calcul.

### 2.3 Rôles de couleur (cible design, à mapper dans `Palette`)

| Rôle | Token recommandé | Cible sombre | Usage |
|---|---|---|---|
| Fond d'écran | `surfaceBase` | `#171B20` | Canvas principal; légère variation graphite admise. |
| Surface élevée | `surfaceRaised` | `#292D32` | Carte principale, sans filet décoratif. |
| Contrôle / rangée | `surfaceInset` | `#3A3F45` | Bouton secondaire, état sélectionné, ligne interactive. |
| Séparateur | `hairline` / `hairlineStrong` | `#343A40` / `#454B51` | Séparation nécessaire seulement, jamais contour de chaque carte. |
| Texte principal | `textPrimary` | `#F7F8F9` | Titres, chiffres. |
| Texte secondaire | `textSecondary` | `#B8BDC2` | Corps et libellés secondaires. |
| Texte tertiaire | `textTertiary` | `#9BA1A7` | Axes et provenance non critique. |
| Sommeil | `restColor` | `#89A9C0` | Score et courbes de sommeil/repos. |
| Récupération / Charge | `recoveryColor` | `#42E51C` pour score élevé | Couleur sémantique du score; conserver les seuils réellement définis dans le moteur et afficher le mot d'état. |
| Effort / Strain | `effortColor` | `#2789E8` | Score d'effort, activité et fréquence cardiaque. |
| Stress | `stressColor` | `#70A9DF` | Niveau bas et courbe; ambre seulement quand le niveau le justifie. |
| Statuts | `statusPositive` / `statusWarning` / `statusCritical` | `#42E51C` / `#F2A33A` / `#E5382F` | Toujours avec mot ou icône. |
| Stades de sommeil | `sleepAwake/Light/Deep/REM` | `#C8C8C8 / #A39BE8 / #EE8FEE / #A05CE0` | Hypnogramme et durées, ordre stable. |

Les valeurs sont estimées visuellement depuis les captures et sont des cibles de présentation. Les seuils et calculs de récupération restent déterminés par le moteur NOOP. Le thème clair et le mode Classic restent gérés par `Palette` et `ChartStylePrefs`; aucun hex n'est à coder dans un composable.
### 2.4 Typographie, forme, espacement (cible Android)

| Élément | Valeur existante | Usage |
|---|---|---|
| Titre d'écran | `NoopType.title1` 28 sp Bold | Titre du jour / écran. |
| Titre de carte | `NoopType.title2` 22 sp SemiBold, ou `Overline` (`NoopType.overline`, tracking `overlineTracking` 1.4) | `Overline` MAJUSCULES pour les titres de cartes (« SOMMEIL DE CE SOIR »). |
| Corps | `NoopType.body` 15 sp | Descriptions. |
| Légende | `NoopType.caption` 12 sp / `footnote` 11 sp | Provenance, axes. |
| Gros chiffres | `NoopType.number(sp, weight)`, `bodyNumber`, `captionNumber` (`tnum`) | Scores, heures. Chiffres tabulaires obligatoires. |
| Rayon carte | `Metrics.cardRadius` 24 dp | Surfaces plus proches des références, sans liseré décoratif. |
| Padding carte | `Metrics.cardPadding` 20 dp | Garder une seule idée forte et ses mesures ensemble. |
| Écart cartes / sections | `Metrics.gap` 16, `Metrics.screenRowSpacing` 16, `Metrics.sectionGap` 24 dp | Densité régulière, lisible au réveil. |
| Marge d'écran | `Metrics.screenPadding` 16 dp | Cible phone jusqu'à 430 dp; large texte passe en une colonne. |

**Règle de taille de police** : 11 sp (`footnote`) est un plancher d'existant ; **À implémenter** : ne jamais l'utiliser pour du texte porteur d'une action ou d'un état (état de sync, erreurs) → minimum `caption` 12 sp, `body` 15 sp pour l'état de sync.

### 2.5 Contraste, Material 3, accessibilité

Ratios **indicatifs** (calculés à la main sur `DarkTokens`, **À valider** avec un outil de contraste avant livraison) :

| Paire | Ratio approx. | Verdict |
|---|---|---|
| `textPrimary` sur `surfaceBase` | > 15:1 | OK |
| `textSecondary` sur `surfaceRaised` | ≈ 8:1 | OK |
| `textTertiary` `#8A94A4` sur `surfaceRaised` `#25292C` | ≈ 4,7:1 | Limite AA texte normal ; réservé aux légendes non critiques. |
| `accent` sur `surfaceBase` | ≈ 6,5:1 | OK |
| `statusWarning` sur `surfaceRaised` | ≈ 6:1 | OK |
| Texte blanc sur anneau/dégradé | non mesuré | **À valider** |

Règles :

- **Couleur jamais seule** : tout état coloré (rouge/jaune/vert, ambre stress) porte aussi un mot (« Faible », « Dans la plage ») ou une icône.
- **Cibles tactiles ≥ 48 × 48 dp** (Material). Existant : boutons d'en-tête de 34 dp (`LiquidTodayHeader`) → **À implémenter** : zone tactile 48 dp, rendu visuel 34 dp (padding invisible via `minimumInteractiveComponentSize()` ou `Modifier.size(48.dp)` + contenu centré).
- **TalkBack** : une carte tappable = un seul `contentDescription` combiné (le code le fait déjà sur plusieurs cartes) ; les graphes exposent un résumé (`daytimeLineDescription` existe pour le stress) + sélection au doigt annoncée avec l'heure.
- **Mouvement** : respecter `Settings.Global.ANIMATOR_DURATION_SCALE` ; pas d'info portée uniquement par une animation (la pastille pulsante `StatePill(pulsing)` doit avoir un mot).
- **Back système** toujours fonctionnel (§3.4).
- **Grande police (jusqu'à 200 %)** : pas de hauteur fixe sur du texte ; `maxLines` + `softWrap` ; les grilles 2 colonnes passent en 1 colonne (§4.0).

### 2.6 Ce qu'il ne faut PAS copier de WHOOP

- Wordmark, logo, avatar « W » flottant, nom de ses fonctions/abonnement, bannières d'abonnement.
- Layout pixel-à-pixel d'un écran WHOOP, ordre exact de ses cartes, ses libellés exacts (« Planificateur de sommeil », « Informations sur le comportement »…). On garde les **idées** (§10), avec le vocabulaire NOOP.
- Son algorithme et ses pourcentages 100/85/70 % : NOOP ne les connaît pas (§6).
- Score de « streak » (flamme), « Communauté » (hors périmètre : aucun serveur).
- Textes d'interprétation santé du type « indique une récupération maximale » : jamais sans source NOOP validée.

---

## 3. Nouvelle architecture d'information et carte des routes

### 3.1 Principe

- **4 tabs inchangés** : Accueil (`today`), Tendances (`trends`), Sommeil (`sleep`), Plus (`more`). Libellés FR **À valider** (aujourd'hui `R.string.nav_today` etc.).
- **Avatar** (haut gauche d'Accueil) → `settings` (home des paramètres).
- **Batterie** → `devices`. **`+`** → feuille d'actions rapides (`showQuickActions`).
- **Plus** devient une page de **4 sections toutes dépliées** (plus de sections repliées qui cachent des fonctions), contenant seulement des destinations **non** accessibles autrement. **À implémenter**.
- Tout écran ouvert depuis un autre est un **enfant** (push), jamais une « top-level » : le Back/X revient à l'écran d'origine.

### 3.2 Carte des routes (cible)

`Parent` = écran vers lequel X/Back revient. `Type` : T = tab racine, P = push enfant. Les routes existantes gardent leur identifiant (`Destination.route`).

| Route | Type | Parent (X/Back) | Statut | Notes |
|---|---|---|---|---|
| `today` | T | (quitter l'app) | Existant | Accueil. |
| `trends` | T | — | Existant | Tendances. |
| `sleep` | T | — | Existant | Sommeil. |
| `more` | T | — | Existant | Plus. |
| `settings` | P | écran d'origine (souvent `today`) | Existant, **à scinder** | Home = liste de catégories. |
| `settings/profile` | P | `settings` | À implémenter | Photo + profil + unités. |
| `settings/appearance` | P | `settings` | À implémenter | Thème, icône, style de graphes. |
| `settings/alarms` | — | alias vers `smart_alarm` | À implémenter | Ligne de liste qui ouvre `smart_alarm`. |
| `settings/data` | P | `settings` | À implémenter | Liste : Sauvegarde, Sources, Import, Export CSV. |
| `settings/health` | P | `settings` | À implémenter | « Santé & bien-être » (opt-ins). |
| `settings/advanced` | P | `settings` | À implémenter | Expérimental 5/MG, diagnostics, Test Centre, recalibrage Charge. |
| `settings/about` | P | `settings` | À implémenter | À propos, Soutien (`support`). |
| `devices` | P | origine | Existant | Propriétaire unique de la sangle. |
| `smart_alarm` | P | origine | Existant | « Alarmes ». Propriétaire des réglages d'alarme. |
| `sleep_planner` | P | `sleep` (ou `today`) | **À implémenter** | Planificateur de ce soir (§6). |
| `backup_sync` | P | `settings/data` | Existant | **Propriétaire unique** de l'import/restauration `.noopbak`. |
| `data_sources` | P | `settings/data` ou `more` | Existant | Imports de fichiers sources + partage FC. Plus de bloc `.noopbak`. |
| `stress` | P | origine | Existant (X local) | |
| `vital_detail/{key}` | P | origine | Existant (X local) | |
| `health` | P | origine (`today`/`more`) | Existant | « Santé » (moniteur, âge fitness…). |
| `workouts` | P | origine | Existant | « Séances ». |
| `workout_detail` (feuille) | P | `workouts` | Existant (`WorkoutDetailSheet`) | |
| `live` | P | origine | Existant | FC en direct. |
| `breathe`, `intervals`, `hydration`, `rhythm`, `lab_book`, `fused_record`, `apple_health`, `notifications`, `test_centre`, `support`, `coach`, `insights`, `insights_hub`, `intelligence`, `explore`, `compare`, `automations`, `coupled_view`, `vital_signs` | P | origine | Existants | Tous enfants. |

### 3.3 Contenu cible de « Plus » (4 sections, 27 entrées)

| Section | Entrées | Remarque |
|---|---|---|
| **Corps & activité** | Séances (`workouts`), Santé (`health`), Signes vitaux (`vital_signs`), Stress (`stress`), Respiration (`breathe`), FC en direct (`live`), Intervalles (`intervals`), Rythme (`rhythm`), Hydratation (`hydration`), Carnet de labo (`lab_book`) | Ex-« Body ». |
| **Comprendre** | Hub d'analyses (`insights_hub`), Intelligence, Coach, Journal/Insights, Explorer, Comparer | Ex-« Insights ». |
| **Données & appareils** | Appareils (`devices`), Sources de données (`data_sources`), Sauvegarde (`backup_sync`), Dossier fusionné (`fused_record`), Apple Santé (`apple_health`) | Ex-« Data ». |
| **Réglages & aide** | Paramètres (`settings`), Alarmes (`smart_alarm`), Notifications, Automatisations, Support, Centre de tests (`test_centre`) | Ex-« App ». |

Le menu actuel compte 26 entrées. La cible en compte 27, car **Hydratation** (`hydration`) est ajoutée à « Corps & activité » après vérification de son écran et de sa route.

`MoreSectionPrefs` (CSV `noop.more.expandedSections`) : **conservée** pour compat ; **À implémenter** : toutes les sections s'ouvrent par défaut ; le repli reste possible mais l'état initial n'est plus « replié » (`defaultExpandedHeaders()` renvoie les 4).

**Raccourcis / relations** (chaque fonction a un propriétaire, les autres écrans y renvoient) :

| Fonction | Propriétaire | Raccourcis autorisés |
|---|---|---|
| Alarme sangle + fenêtre téléphone + rappel coucher | `smart_alarm` | Planificateur (carte « Alarme »), Settings > Alarmes (ligne), Sommeil (carte « Ce soir »). |
| Sangle (appairage, batterie, oubli) | `devices` | Batterie d'Accueil, Settings > Appareil (ligne résumé). |
| Sync manuelle (« Synchroniser maintenant ») | `devices` (carte sync) | Accueil (bandeau état de nuit), `HealthScreen.SyncStatusSection` **est supprimé** de Santé au profit d'un lien. À implémenter. |
| Sauvegarde / restauration `.noopbak` | `backup_sync` | Settings > Données (ligne). Le bloc « Backup & restore » de `SettingsScreen` et celui de `DataSourcesScreen` sont remplacés par un lien. |
| Import de fichiers sources (CSV WHOOP, Apple, Xiaomi, nutrition…) | `data_sources` | Settings > Données (ligne). |
| Partage de la FC | écran unique « Partage de FC » dans `data_sources` | Settings > Avancé (ligne explicative). Voir §7.4 pour le renommage. |

### 3.4 Règle de navigation parent/enfant (préserver l'existant local)

1. Un écran **enfant** affiche `IconButton(Close)` en haut à gauche (pattern présent dans `StressScreen`, `HealthScreen` et `VitalDetailScreen`; à étendre aux autres écrans enfants).
2. **X = Back système = `nav.popBackStack()`** sur l'écran d'origine. Aucun `BackHandler` qui diverge. Seule exception existante : `FullDayChartScreen` (`BackHandler(onBack)` pour fermer la timeline profonde, état local de `TrendsExploreScreen`) → cohérent, conservé.
3. **Les tabs racines n'ont pas de X.** Back sur une racine autre que `today` : revient à `today` ; Back sur `today` : quitte l'app (**À valider** : comportement actuel de `popUpTo(start)`).
4. **Correction partielle** : `navigateChild(route) = navigate(route) { launchSingleTop = true }` est maintenant utilisé pour les entrées non-tab d'Accueil, Plus, Actions rapides et plusieurs liens internes; `navigateTopLevel` reste réservé à la barre et au tab Sommeil. Les écrans Santé, Stress et détail d'un signe vital ont un X relié à `popBackStack()`. **À terminer** : étendre le X aux autres enfants et vérifier sur appareil les parcours depuis chaque origine, y compris les deep-links.
5. Feuilles modales (`ModalBottomSheet`, `AlertDialog`) : Back les ferme sans quitter l'écran ; X facultatif dans l'en-tête de la feuille.
6. Écrans enfants **ouverts depuis une notification/deep-link** : Back remonte au parent logique de la carte des routes (§3.2) — `TaskStackBuilder`/`navDeepLink` **À valider** (non inspecté).

---

## 4. Wireframes verticaux et fiches par écran

### 4.0 Règles transverses (valables pour toutes les fiches)

| Sujet | Règle |
|---|---|
| Marges | 16 dp latérales sous 400 dp de large, 24 dp au-delà (**À valider**). |
| Grille 2 colonnes (ex. Santé / Stress) | À 360 dp **et** police ≤ 130 % : 2 colonnes de ~156 dp. Police > 130 % ou largeur < 340 dp : **1 colonne** (`BoxWithConstraints` / `LocalDensity.current.fontScale`). |
| Hauteur de contenu | Jamais de `height` fixe sur une carte contenant du texte ; `heightIn(min = …)`. |
| Cible tactile | ≥ 48 dp ; une ligne de liste ≥ 56 dp. |
| Titres | `Overline` MAJUSCULES pour cartes, `title1` pour le titre d'écran. |
| Barre de tabs | `GlassBottomBar` ; contenu scrollable avec `contentPadding.bottom` ≥ hauteur de barre + 16 dp (la barre flotte au-dessus du contenu). |
| Liste longue | `LazyColumn` (`LazyScreenScaffold`) avec `key` stable. |
| Texte | `maxLines` explicite + ellipsis pour titres ; **jamais d'ellipsis** sur un état de sync, une heure ou un avertissement alarme. |
| Libellés FR | Utiliser `tr()` ; les chaînes de ce document sont la **source de copie** à valider. |

États génériques par carte (détail §8) : **Chargement** (squelette `surfaceInset`, mot « Chargement… »), **Données**, **Périmé** (heure d'arrêt + mot « Périmé »), **Vide** (cause + action), **Calibration** (« N nuits restantes »), **Erreur** (cause + bouton Réessayer).

### 4.1 Accueil (`TodayScreen`)

**Objectif** : en 3 secondes, savoir (1) que la nuit est arrivée et quand, (2) les 3 scores, (3) où aller.

Wireframe (360 dp) :

```
┌──────────────────────────────────────┐
│ (AV)  ‹  Aujourd'hui  ›   [+]  [76%▭]│  Barre haute (§ A)
│        mar. 1 déc.                   │
├──────────────────────────────────────┤
│ ⟳ Synchronisée il y a 12 min        │  Bandeau État de nuit (§ B)
│ Données jusqu'à 07:42 · Nuit 22:50–06:48 détectée
│                       [Synchroniser] │
├──────────────────────────────────────┤
│   ◯ 86%        ◯ 94%        ◯ 0,1    │  3 anneaux (§ C)
│  SOMMEIL ›   RÉCUPÉRATION ›  EFFORT ›│
│  Voir le sommeil complet  ›          │
├──────────────────────────────────────┤
│ FRÉQUENCE CARDIAQUE · 24 h        ›  │  Carte FC 24 h (§ D, détail §5)
│ [24h][12h][6h][3h][1h]               │
│ ~~~~~ courbe, trous visibles ~~~~~   │
│ min 48 · moy 66 · max 142            │
├──────────────────────────────────────┤
│ ACTIVITÉ DU JOUR                  ›  │  (§ E)
│ 6 420 pas · 1 840 kcal · 1 séance    │
├────────────────┬─────────────────────┤
│ MONITEUR SANTÉ │ STRESS            › │  (§ F) 2 col → 1 col si police>130%
│ Dans la plage  │ Faible 0,6 · 13:20  │
├────────────────┴─────────────────────┤
│ TENDANCES · 7 j                   ›  │  (§ G) sparklines Sommeil/Récup/Effort
├──────────────────────────────────────┤
│ CE SOIR  coucher 22:40 · réveil 06:30│  (§ H) visible dès 17:00 (À valider)
│                    [Planifier ›]     │  ou si programme actif
├──────────────────────────────────────┤
│ VOS CARTES (YourCardsSection)        │  (§ I) existant, inchangé
│ Sources & provenance (repliable)     │  (§ J)
└──────────────────────────────────────┘
```

**Ordre des sections** : A Barre haute → B Bandeau État de nuit → C Anneaux → D FC 24 h → E Activité → F Santé+Stress → G Tendances → H Ce soir → I Vos cartes → J Sources. Les blocs existants non listés (`SynthesisHeroCard`, `ReadinessSection`, `RecoveryContributorsSection`, `IllnessBanner`, `WorkoutInProgressCard`, `LiveSessionEntryCard`, `ScoringGuideIntroCard`) passent **sous** J dans « Plus de détails » (**À valider**) ; seuls `WorkoutInProgressCard` et `IllnessBanner` restent **au-dessus** de B quand actifs (priorité : séance en cours, alerte santé).

**A. Barre haute** (`LiquidTodayHeader`) :
- Gauche : **avatar** `ProfileAvatar` (zone 48 dp, visuel 42 dp) vers `settings` (`onOpenSettings`). Description accessible : Profil et paramètres.
- Centre : pilule de date centrée, titre du jour en MAJUSCULES et date locale. Appui = `DatePickerDialog`; chevrons précédent/suivant de 48 dp; le suivant est désactivé aujourd’hui. Le balayage reste actif.
- Droite : batterie `LiquidBatteryRing` (zone 48 dp) vers `devices`. Le bouton `+` est dans l’en-tête Ma journée. Le soutien reste accessible depuis Plus.
- Texte sur « ciel » du jour : `Color.White` + ombre (existant) ; vérifier le contraste sur le décor (**À valider**).

**B. Bandeau État de nuit** (ligne compacte implémentée dans `TodayDataFreshnessCard`, avec détails dépliables). Le premier niveau montre l’état de liaison, l’heure du dernier transfert et l’action synchroniser/appareils. Les détails montrent séparément le dernier échantillon HR et la dernière nuit calculée sur le téléphone. Un transfert terminé ne prouve pas qu’une nuit a été enregistrée. Les horodatages suivent le fuseau courant du téléphone; la péremption et la provenance des nuits importées restent à implémenter.
1. **Dernière synchronisation terminée** : `LiveState.lastSyncAt` (persisté `KEY_LAST_SYNC_AT` dans `MainActivity.kt`). Mesure la **fin d'un offload**, rien de plus.
2. **Dernier échantillon** : horodatage d'un échantillon HR réellement présent (`repo.latestHrSampleTs`). Il ne prouve pas que toutes les données antérieures sont continues. La carte affiche aussi la fin de la dernière session calculée sur l'appareil; elle ne résout pas encore la fenêtre de nuit attendue et ne prétend pas identifier les sessions importées.

Libellés (texte FR, 15 sp `body` pour la ligne 1, 12 sp `caption` pour la ligne 2 ; jamais tronqués) :

| Cas | Pastille (`StatePill`) | Ligne 1 | Ligne 2 |
|---|---|---|---|
| Sync en cours (`live.backfilling`) | Accent, pulsante + mot | « Synchronisation en cours… » | « {n} paquets reçus » (`syncChunksThisSession`) |
| Sync finie, nuit détectée | Positif | « Synchronisée à 07:44 » ou « il y a 12 min » | « Nuit du 1 au 2 déc. · 22:50–06:48 · données jusqu'à 07:42 » |
| Sync finie, **aucune** nuit détectée | Warning | « Synchronisée à 07:44 » | « Aucune nuit détectée pour l'instant. Les données vont jusqu'à 02:10. » |
| Sync finie, données anciennes | Warning | « Synchronisée à 07:44 » | « Les données s'arrêtent à 21:03 (hier). » |
| Jamais de sync terminée | Neutre | « Pas encore de synchronisation terminée » | « Branchez la sangle et ouvrez NOOP à proximité. » |
| Sangle non connectée | Neutre | « Sangle non connectée » | « Dernière synchronisation : {date/heure} » ou « jamais » |
| Erreur (`lastSyncError`) | Critical | « Synchronisation échouée » | message d'erreur court + [Réessayer] |

**Interdit** : afficher « Nuit synchronisée », « À jour » ou une coche verte sur la seule base de `lastSyncAt != null`. L'état « nuit détectée » exige la session de sommeil elle-même. **À valider** : si seule une nuit **importée** (Apple/Health Connect) existe → « Nuit importée (Apple Santé) » avec provenance (§8).

État actuel : le bouton `TodayDataFreshnessCard` lance `viewModel.syncNow()` si `connected && bonded && !backfilling`, sinon ouvre Appareils; pendant le transfert il est désactivé. L'état de liaison, `backfilling` et `lastSyncError` ont une pastille, mais les règles « péremption », « nuit synchronisée » et « aucune nuit attendue ce matin » ne sont pas encore résolues par un état pur. Le chip `RecordingStatusChip` reste non affiché.

**C. Anneaux** (`ScoreHeroRow`, `HeroRingColumn`, `HeroScoreVessel`) :
- Trois anneaux égaux, ordre **Sommeil · Récupération · Effort**. Libellés MAJUSCULES + chevron « › » (`Overline`). Chiffre central `NoopType.number`, taille = diamètre × 0,30 (existant `Components.kt`).
- Couleurs : Sommeil `restColor` ; Récupération selon valeur (`recovery*`) ; Effort `effortColor`.
- Tap anneau Sommeil → tab `sleep` ; Récupération → `ChargeBreakdownSheet` (feuille, **[RÉF MANQUANTE] détail récupération**) ; Effort → `workouts` (ou feuille effort, **À valider**).
- Sous les anneaux : lien « Voir le sommeil complet › » → tab `sleep` (le parcours « lire puis ouvrir le sommeil complet »).
- À 360 dp : les 3 anneaux gardent une ligne (≈ 96 dp de diamètre chacun). Police > 130 % : libellés sur 2 lignes (« RÉCUPÉ- RATION » interdit : utiliser « RÉCUP. » **À valider** ou passer en pile verticale à > 160 %).
- États par anneau : voir §8 (Valeur / Zéro / Calibration / Absent / Périmé / Chargement). **L'effort 0,0 est un vrai zéro** (anneau vide avec « 0,0 »), pas un absent (« — »).

**D. Carte FC 24 h** (`HeartRateTrendCard`) : spécification complète §5.

**E. Activité du jour** : pas (`stepsForDay`), kcal, séances du jour (`TodayWorkoutsSection`). Tap → `workouts` (séances) ; ligne « pas » → `vital_detail/steps` (**À valider** la clé, voir `dashboardCardMetricKey`). Provenance des pas : `stepsEstimateCaption` (estimation vs capteur — conserver). Vide : « Aucune activité enregistrée aujourd'hui. » + [Ajouter une activité].

**F. Moniteur santé + Stress** (résumé en deux cartes implémenté après la synthèse; une colonne sous 320 dp utiles ou au-delà de 130 % de taille de police).
- Santé : « Dans votre plage habituelle · n/N » + « Repère, pas un diagnostic » (`VitalBands.kt` = repères personnels/population, §4.3.1) → `health`.
- Stress : valeur + bande (« Faible / Modéré / Élevé ») + heure du dernier échantillon → `stress` (X local déjà en place).
- Aucune formulation médicale : « autonomic proxy from your own baseline, never a diagnosis » (`SettingsScreen`) reste dans l'écran Stress.

**G. Tendances** : 3 mini-courbes 7 j (`SparkStatTile`) → tab `trends`.

**H. Carte « Ce soir »** : coucher/réveil recommandés (§6), pastille d'alarme (état exact §6.4), [Planifier] → `sleep_planner`. Vide si aucun besoin calculable : « Pas encore assez de nuits pour proposer un horaire. » **À valider** : horaire d'affichage 17:00.

**Fiche composants/tailles Accueil**

| Élément | Composant existant / à créer | Taille | Couleur |
|---|---|---|---|
| Bandeau Etat de nuit | `TodayDataFreshnessCard`, compact puis détails dépliables | environ 68 dp replié, hauteur automatique | fond `surfaceRaised`, actions en `accent` |
| Anneaux | `HeroRingColumn` | ≈ 96–104 dp | §2.3 |
| Liens « › » | `Overline` + `Icons.AutoMirrored.Filled.KeyboardArrowRight` | ≥ 48 dp de haut | `accent` |
| Carte FC | `HeartRateTrendCard` → `Hr24hChart` | graphe 160–180 dp | `accent` ou `zone*` |
| 2 cartes monitor | `NoopCard` | 2×156 dp ou 1 col | `surfaceRaised` |

### 4.2 Sommeil (`SleepScreen`)

Objectif : lire la nuit, puis descendre dans le détail complet ; préparer ce soir.

Ordre des sections :
1. **Navigation de nuit** (`NightNavHeader`) : ‹ date · coucher–réveil › (`clockLabelFor`). Heures **en fuseau appareil à l'instant de la donnée** (§4.2.1).
2. **Héros Sommeil** (`RestHero`/`Hero`, `SleepHeroVessel`) : score Rest, durée dormie, **source** (`restHeroSource`), mot (`sleepScoreWord`).
3. **Carte « Ce soir »** (nouvelle, **À implémenter**) : coucher/réveil recommandés, alarme, [Planifier] → `sleep_planner`.
4. **Heures du sommeil** (`SleepWindowRow`, `SleepTime`) : coucher et réveil formatés depuis les instants Unix dans le fuseau courant du téléphone; afficher sous eux « Heure locale du téléphone · {zone} · {offset au coucher → offset au réveil} ». La source réelle reste dans son badge séparé. La ligne ne prétend pas connaître le fuseau utilisé par une source importée.
5. **Stades** : hypnogramme (`HypnogramWithAxis`), répartition (`StageBreakdownRows`), mouvement (`MotionStrip`), stades vs habituel (`StagesVsTypical`).
6. **Besoin vs dormi** (`HoursVsNeededCard`) + **dette** (`SleepDebtLedgerCard`) + **régularité** (`SleepConsistencyCard`).
7. **Siestes** (`NapsCard`), **marquer le sommeil** (`SleepMarkCard`, `SleepUndoBanner`).
8. **Métriques** (`MetricGrid` → `SleepMetricDetailSheetContent`), **tendances** (`DurationTrend`).
9. **Vide** (`SleepEmptyState`).

Déjà conforme : `selectNight`, `mainSleepBlock`, `mainSleepGroup` (jamais les données d'une autre nuit : « Never another night's data (#160) »).

#### 4.2.1 Heures et fuseau (cas « Dubai » — non prouvé)

**Ne jamais forcer UTC+4** ni aucun fuseau. Règle : toute heure affichée = instant source (Unix s) formaté avec le **fuseau courant de l'appareil** (`ZoneId.systemDefault()`), et **à l'instant concerné** (règles DST de cet instant, pas l'offset de « maintenant »).

Constat code : `uiTzOffsetSec()` (`SleepScreen.kt`) lit `TimeZone.getDefault().getOffset(System.currentTimeMillis())`, c.-à-d. l'offset **de maintenant**, appliqué aux sélecteurs historiques (décalage possible au passage d'heure d'été). `clockTimeLabel`/`clockLabelFor` formatent des instants dans le fuseau courant de l'appareil. Une source importée ne stocke pas nécessairement son fuseau d'origine; ne pas le deviner. `localDayString` = jour local alors que `AnalyticsEngine.dayString` = **UTC** : risque de clé de jour différente la nuit.

Le décalage observé par l'utilisateur reste **non diagnostiqué** : il peut venir de la fenêtre de session ou de sa source, pas du formatage. L'écran affiche maintenant le fuseau courant du téléphone et l'offset réel à chaque borne, mais cela ne confirme ni les bornes de cette nuit ni le fuseau d'origine d'un import. Pour trancher le cas signalé, recueillir la ligne `SleepSession` (`startTs`, `startTsAdjusted`/`effectiveStartTs`, `endTs`, `origin`/source, `userEdited`) et les échantillons FC bruts autour du début/fin, avec le fuseau système du téléphone. Le dépôt ne fournit pas actuellement cet enregistrement propre à l'appareil; ne pas ajouter de décalage fixe ni attribuer la session à NOOP sans preuve.

Ligne d'affichage sous les heures : « Heure locale du téléphone · {zoneId} · {offset début → offset fin} » (`caption`, `textTertiary`). Les heures et offsets viennent des instants de début/fin et des règles du fuseau courant; cette ligne n'affirme pas que l'import a utilisé ce fuseau. La source reste dans le badge existant; si `userEdited`, conserver aussi l'indication de modification manuelle.

#### Fiche Sommeil (états, tailles)

| Zone | Valeur | Chargement | Vide | Calibration | Périmé | Erreur |
|---|---|---|---|---|---|---|
| Héros | Score + durée + source | squelette anneau, « Chargement… » | `SleepEmptyState` « Aucune nuit détectée. Portez la sangle cette nuit. » | « Calibration du sommeil : N nuits restantes » | « Dernière nuit : {date} » (jamais présentée comme la nuit courante) | « Impossible de lire cette nuit. [Réessayer] » |
| Hypnogramme | segments `parsePersistedSegments` | squelette | « Pas de détail des stades pour cette nuit (import). » | — | — | idem |

Tailles : hypnogramme `Metrics.stageStripHeight` 34 dp (+ axe) ; cibles ‹ › 48 dp ; 360 dp : une colonne ; police grande : `MetricGrid` en 1 colonne.

### 4.3 Tendances / Santé (`TrendsScreen`, `HealthScreen`)

**Tendances** (tab) — ordre :
1. Sélecteur de période `SegmentedPillControl` : `TrendsRange` (S / M / 3M / 6M / 1A / TOUT), sélection mémorisée.
2. Carte héro Récupération (`HeadlineVessel`, `ChangeChip`).
3. Cartes métriques (`MetricTrendCard`, `ChartCard`, `ChartWithAxes`) : Sommeil, Récupération, Effort, FC repos, VFC, etc.
4. Semaine en revue (`WeeklyDigestNav`, `WeekInReviewCard`).
5. Vide : `EmptyTrends`, `SparsePlaceholder`.
Règle : un graphe n'est **jamais** tracé sous 2 points ; sinon `SparsePlaceholder` + « Pas assez de données sur cette période » (`caption`). La légende dit la période réellement tracée si elle a été élargie (existant `caption(count, eff, selected)`).

**Santé** (`health`, enfant de `today` ou `more`) — ordre :
1. Moniteur santé : liste des indicateurs (`HealthContributorsSection`, `ContributorBar`).
2. Stress (lien `stress`).
3. **Fitness Age estimée NOOP** (`FitnessAgeSection`) et **Vitality** (`VitalitySection`) — §4.3.1. Jamais « âge de santé », « âge biologique » ni équivalent WHOOP.
4. Signes vitaux (`VitalSignsScreen` → `vital_detail/{key}` ; X local).
5. Enregistrements & sources (`RecordsAndSourcesSection`).
6. ~~Sync (`SyncStatusSection`)~~ → **supprimé de Santé**, remplacé par un lien « État de la synchronisation › » vers `devices` (corrige le faux positif « History synced » basé sur `lastSyncAt`).

#### 4.3.1 Fitness Age, Vitality, moniteur santé — libellés et limites (audit backend GPT-6 Luna)

Sources : `android/app/src/main/java/com/noop/analytics/FitnessAgeEngine.kt`, `VitalityEngine.kt`, `VitalBands.kt`, `docs/FITNESS_AGE.md`.

| Sujet | Ce que le backend établit | Libellé FR obligatoire | Interdit |
|---|---|---|---|
| **Fitness Age** | Modèle Nes/HUNT **non-exercice**, sur 7 j ; requiert **4 jours de FC de repos** | « **Fitness Age estimée NOOP** » + « Modèle Nes/HUNT, 7 derniers jours » | « âge de santé », « âge biologique », « équivalent WHOOP Age » |
| **VO₂max** | **Mesuré/importé** ≠ **estimé** NOOP ; l'estimation **nécessite le tour de taille** | Badge « Mesuré · {source} », « Importé · {source} » ou « Estimé NOOP » ; sans tour de taille : « Renseignez votre tour de taille pour estimer le VO₂max. » [Ouvrir le profil] | VO₂max estimé sans badge ; mélanger mesuré et estimé dans une même courbe sans les distinguer |
| **Vitality / Body Age** | Estimation **interne, non clinique** : 7 j, **≥ 3 facteurs**, Gompertz ; **non équivalente à WHOOP Age** | « **Vitality** (estimation NOOP, non clinique) » + « {n} facteurs sur 7 j » | « âge de santé », « Healthspan », comparaison à WHOOP |
| **Moniteur santé** | Résume les signes vitaux **importés et live** ; plages (`VitalBands`) = **repères personnels/population**, pas un diagnostic | « Dans votre plage habituelle » / « Hors de votre plage habituelle » + « Repère, pas un diagnostic » | « normal/anormal » médical, « bon état de santé », coche verte sans mot |

États : chargement = squelette ; valeur = « 34 ans · estimée NOOP » + jours utilisés (Fitness Age) / « {valeur} · {n} facteurs » (Vitality) ; absent = « Pas encore assez de FC de repos (n/4 jours). » / « Pas assez de facteurs (n/3). » ; prérequis = « Tour de taille requis pour le VO₂max estimé. » ; périmé = « Calculée il y a {n} jours ». Ce sont des **prérequis**, pas une « calibration ».

Avertissement de carte (`caption` 12 sp, `textSecondary`) : « Estimation interne de NOOP, calculée sur ce téléphone. Ce n'est pas un avis médical. »

Fiche : couleurs par indicateur = `metricCyan/Amber/Rose`, `statusPositive/Warning` + mot. Cibles 48 dp pour chaque ligne. 360 dp : 1 colonne.

### 4.4 Séances / activité (`WorkoutsScreen`)

Ordre : 1) en-tête + [Ajouter] (`AddWorkoutButton`) ; 2) plage + filtres (`RangeBar`, `FilterBar` : source, sport) ; 3) héros Effort (`EffortHero`, `HeroStat`) ; 4) résumé (`SummarySection`) ; 5) répartition par sport (`BreakdownSection`, `SportCard`) ; 6) zones (`ZonesSection`, `ZoneStat`, `zone1…5`) ; 7) liste des séances (`SessionsSection`, `SessionRow`, sélection multiple `SelectionToolbar`) ; 8) détail (`WorkoutDetailSheet`, `SessionEffortCard`).

**[RÉF MANQUANTE]** : aucune capture WHOOP d'une séance. Conception depuis le code : le détail s'ouvre en feuille (`ModalBottomSheet`), X en en-tête, résumé (durée, FC moy/max, effort, kcal, zones), provenance (`workoutSourceLabel` : « Strap / Apple Santé / Health Connect »), menu d'actions (`RowActionsMenu` : fusionner `MergeSportDialog`, supprimer **avec confirmation**).

États : vide `EmptyWorkouts` (« Aucune séance sur cette période. [Ajouter une activité] ») ; chargement (`loaded=false`) ; élargissement de plage affiché (`effectiveRange`).
Tailles : ligne de séance ≥ 56 dp ; colonnes `SessionHeaderRow` → en police > 130 %, passer en carte empilée (**À implémenter**).
Dialogue manuel `ManualWorkoutDialog` : champs 56 dp, bouton principal en pied.

### 4.5 Paramètres et Profil (`SettingsScreen`)

**Cible** : `settings` = écran-liste simple (1 niveau), chaque ligne montre un **résumé de valeur** et ouvre un enfant (X). **À implémenter** ; **extraction du fichier** en §9.

Liste (ordre) :

| # | Ligne | Résumé affiché | Destination |
|---|---|---|---|
| 0 | En-tête profil : avatar, prénom, « Données stockées sur ce téléphone » | — | `settings/profile` |
| 1 | Profil & unités | « 178 cm · 72 kg · métrique » | `settings/profile` |
| 2 | Apparence | « Sombre » / « Système » | `settings/appearance` |
| 3 | Sangle & appareils | « WHOOP 4.0 · 76 % · connectée » | `devices` |
| 4 | Alarmes & rappels | « Alarme sangle : activée 06:30 » | `smart_alarm` |
| 5 | Notifications | résumé | `notifications` |
| 6 | Données (sauvegarde, sources, import/export) | « Dernière sauvegarde : … » | `settings/data` |
| 7 | Santé & bien-être | « 2 actifs » | `settings/health` |
| 8 | Avancé | — | `settings/advanced` |
| 9 | À propos & soutien | version | `settings/about` |

- Chaque ligne : 56–64 dp, titre `body` 15 sp, résumé `caption` 12 sp `textSecondary`, chevron `textTertiary`.
- Aucune carte ne répète « Settings » ; aucun contrôle de **recalibrage Charge** hors `settings/advanced`.
- Les blurbs longs actuels (`blurb = tr("…")`) deviennent le texte d'aide **dans l'enfant**, pas dans la liste.
- Photo de profil : « Facultative. Stockée uniquement sur ce téléphone. Jamais envoyée. » (texte existant).
- Mode expérimental 5/MG : uniquement `settings/advanced` ; badge « Expérimental » `statusWarning`.

États : valeurs en chargement → résumé vide (jamais « 0 cm ») ; profil incomplet → « À compléter » `statusWarning` (car il alimente zones FC, calories, baselines : texte existant « These power your heart-rate zones… »).

### 4.6 Appareil et synchronisation (`DevicesScreen`, `BackupSyncScreen`, `DataSourcesScreen`)

**Appareils** (`devices`, propriétaire unique de la sangle) — ordre :
1. **Carte sangle active** (`DeviceCard`) : nom (`displayName`), pastille `StatePill` (connectée / hors ligne / appairage), batterie (`BatteryTube`), signal (`SignalBars`), « Vu pour la dernière fois » (`lastSeenLine`).
2. **Carte Synchronisation** (**À implémenter**, déplacée de `HealthScreen.SyncStatusSection`) : mêmes deux faits que le bandeau d'Accueil (§4.1 B) + bouton [Synchroniser maintenant] + `syncHelperText(live)`.
3. Autres appareils appairés, [Ajouter un appareil] (`AddDeviceButton` → `AddDeviceWizard`).
4. Actions par appareil : menu `DeviceActionsMenu` (renommer `RenameDialog`, choisir l'actif `PickActiveDialog`, oublier **`ConfirmDialog`**).
5. Capacités par appareil (`deviceProfile`, `CapabilityInfoRow`) ; pied `WhoopFirstFooter`.

**Sauvegarde** (`backup_sync`) : instantanés `.noopbak`, sauvegarde auto, sauvegarder maintenant, restaurer **avec dialogue de confirmation existant**. C'est le **seul** endroit où l'on restaure.

**Sources de données** (`data_sources`) : cartes par source (WHOOP CSV `WhoopCsvImporter`, Apple, Xiaomi, nutrition, musculation, wearable, activités), Health Connect (permissions `hcPermissionLauncher`), **Partage de FC** (§7.4). Le bloc `.noopbak` import/export de cet écran est remplacé par un lien « Sauvegarde et restauration › ».

États : batterie inconnue → « — » (pas 0 %) ; appairage → « Finalisation de l'appairage… » ; hors ligne → texte d'aide existant (`syncHelperText`) ; erreur → message + [Réessayer].
Tailles : boutons pleine largeur 48–56 dp ; menus `DropdownMenu` items ≥ 48 dp.

---

## 5. Graphes et cardio 24 h

### 5.1 Constat lors de la rédaction du board (`HeartRateTrendCard`, `OverviewHRChart`, `HrWindow`, 2026-12-01)

Les constats ci-dessous décrivent l'état antérieur à la refonte; ne pas les lire comme l'état actuel. Le tableau d'avancement §9.1.1 et la checklist `ANDROID_RELEASE_TODO.md` font foi pour le code livré.

| Constat | Détail |
|---|---|
| Fenêtre = « depuis minuit » | `start = selectedDay.atStartOfDay(zone)` ; `HrWindow.TODAY` (ordinal 0, défaut) = jour chargé depuis minuit logique ; `H24…H1` = fenêtres glissantes **découpées dans ce jour déjà chargé** → tôt le matin, « 24 h » ≈ « aujourd'hui ». |
| Axe par index | « LineChart spaces points by index (no time axis) » ; `fracIndexFor`/`xFor` interpolent entre buckets mais le tracé de base est espacé par **index**. |
| Trous reliés | Aucun test de trou : un offload manquant est relié par un segment droit. |
| Sélection | Pas de sélection avec timestamp ; seulement pinch/drag zoom (`hrZoom`) et marqueurs (`ChartMarkerPill`). |
| Chargement ≡ calibration | `buckets` initialisé à `emptyList()` ; tant que la requête n'a pas répondu, `winBuckets.size < 2` affiche **« Calibrating , no heart rate banked yet today… »** → un chargement s'affiche comme une calibration. |
| Données source | `viewModel.repo.hrBucketsUnion(activeStrapId, start, end, 300L)` : buckets de 5 min, `HrBucket(bucket, avgBpm)`. |

### 5.2 Spécification cible (**À implémenter**)

**Composant** : `HeartRateTrendCard` / `OverviewHRChart`, désormais appuyés par le modèle `HrSeries`. L'axe temporel, les fenêtres, la sélection datée et les coupures de courbe sont livrés. Les éléments visuels avancés ci-dessous restent des objectifs à valider ou à implémenter; consulter §9.1.1 pour les preuves à jour.

1. **Fenêtre glissante** : `[now − 24 h, now]` pour la vue par défaut « 24 h ». Déjà câblée avec des fenêtres 24 h · 12 h · 6 h · 3 h · 1 h · Jour. Pour l'instant `Jour` est la journée civile sélectionnée. Le jour passé (`selectedDay != today`) : journée civile complète, pas de pills.
2. **Axe X proportionnel au temps** : `x = (ts − windowStart) / (windowEnd − windowStart) × plotWidth`. Interdit : positionner par index.
3. **Heures locales** : graduations toutes les 6 h (24 h), 3 h (12 h), 1 h (6/3 h), 15 min (1 h), libellés « HH:mm » via `ZoneId.systemDefault()` à l'instant concerné ; marque « Minuit » et « Maintenant » (trait `accent`). Libellés d'axe 12 sp (`caption`), `textTertiary`.
4. **Trous visibles** : `HrSeries` repère les écarts strictement supérieurs à deux buckets de 300 s et `LineChart` interrompt la courbe. Aucun hachurage d'intervalle n'est encore dessiné. La sélection ignore maintenant un toucher dans le vide au lieu de montrer une mesure voisine; le libellé du trou reste à faire.
5. **Marqueur de fin** : si la dernière donnée est antérieure à `now − gapThreshold`, la bande entre `dataEnd` et « maintenant » est hachurée, avec la mention « Données jusqu'à {HH:mm} ».
6. **Sélection** : toucher/glisser = curseur vertical + lecture datée « {HH:mm} · {bpm} bpm », bucket le plus proche. Le vide entre deux segments n'affiche plus un BPM. Le rayon, l'état textuel « pas de données » et l'annonce TalkBack restent à faire. Pinch-zoom et reset existants sont conservés.
7. **Échelle Y** : min/max de la fenêtre arrondis à la dizaine, **bornes affichées** ; pas de zéro forcé (FC). Lignes de repère `hairline`.
8. **Couches** (existantes) : bande de sommeil (`effectiveStartTs`→`endTs`), marqueur Charge au réveil, glyphes de séance (`WorkoutGlyph`) au pic FC, point « Effort maintenant ». Chaque couche s'auto-masque hors fenêtre (`xForStrict` pour les points, `xFor` clampé pour les bandes).
9. **Résumé** : min · moy · max · dernier (les 4 valeurs de `HeartRateTrendCard`) calculés **sur les buckets visibles seulement**, avec la durée couverte (« 21 h 10 de données sur 24 h »).
10. **Rechargement** : les clés `live.lastSyncAt` + `live.syncChunksThisSession` (commentaire #605) sont conservées.

### 5.3 États du graphe (partiellement implémentés)

| État | Condition | Visuel | Texte FR |
|---|---|---|---|
| **Chargement** | requête non terminée (`chartLoading`) | état de chargement; le squelette détaillé reste à faire | « Chargement de la fréquence cardiaque… » |
| **Données** | ≥ 2 buckets dans la fenêtre | courbe | — |
| **Données partielles** | trous ou fin ancienne | courbe interrompue; pas encore hachurée | dernier échantillon daté |
| **Périmé** | dernière donnée > 2 h (**À valider**) | courbe + bande « maintenant » hachurée, pastille Warning | « Pas de données depuis 07:42. Synchronisez la sangle. » |
| **Aucune donnée** | requête finie, 0–1 bucket, fenêtre sans calibration | axe vide + icône | « Aucune fréquence cardiaque dans les dernières {h}. Essayez une fenêtre plus large. » (conserve les pills) |
| **Jour passé vide** | `selectedDay != today` | idem | « Pas de fréquence cardiaque ce jour-là. » |
| **Calibration** | **uniquement** si un état de calibration réel est connu (ex. `recoveryCalibrationNights`/`ScoreState.Calibrating`) et **sans** FC | message | « Calibration en cours : vos courbes apparaîtront après {N} nuits. » |
| **Erreur** | exception de lecture | texte + action « Réessayer »; icône à faire | « Impossible de lire la fréquence cardiaque. » |

**Règle** : le mot « calibration » ne s'affiche **jamais** pour une absence de données ou un chargement. Le texte de calibration de FC a été remplacé par chargement, absence, donnée unique ou erreur selon la réponse.

### 5.4 Tailles et accessibilité du graphe

- Hauteur 160–180 dp (`Metrics.compactChartHeight` 130 dp pour le mini, `chartHeight` 220 pour l'écran dédié). Largeur = pleine carte.
- Pills de fenêtre : `SegmentedPillControl`, hauteur 48 dp ; 6 pills > 328 dp à 360 dp → défilement horizontal ou `ExposedDropdown` « Fenêtre : 24 h » à police > 130 % (**À valider**).
- Tap sur la carte (hors graphe) → `FullDayChartScreen` (timeline profonde, enfant avec X/Back) ; le graphe, lui, gère la sélection.
- Description TalkBack : « Fréquence cardiaque sur 24 heures, de {min} à {max} bpm, moyenne {moy}, {n} trous de données » (le code construit déjà `markerDescription`).

---

## 6. Plan de sommeil et alarmes

> **Règle absolue** : aucune formule inventée. NOOP montre **sa propre règle, transparente**, et sa source. NOOP n'implémente **ni les coefficients ni l'algorithme privé de WHOOP**, qui restent inconnus.
>
> **Références WHOOP publiques (inspiration de modèle, pas de reprise d'algorithme)** :
> - [How Much Sleep Do I Need?](https://www.whoop.com/us/en/thelocker/how-much-sleep-do-i-need/) (WHOOP, article daté du 12 fév 2026) : WHOOP y décrit un besoin de sommeil tenant compte de la baseline, de l'effort (strain), de la dette, des siestes, des habitudes des 28 derniers jours et du comportement/voyage ; des objectifs 100/85/70 % ; un coucher calé autour du besoin et de la cohérence des horaires.
> - [Sleep Coach with Haptic Alerts](https://www.whoop.com/us/en/thelocker/new-whoop-4-0-feature-sleep-coach-with-haptic-alerts/) (WHOOP) : modes d'alarme exact, objectif de sommeil, récupération verte.
>
> Ces pages servent à **distinguer le modèle d'inspiration**. NOOP ne montre jamais 100/85/70 %, « optimal » ni un coefficient WHOOP.

### 6.1 Règles existantes dans le code (inventaire)

| Brique | Symbole | Ce qu'elle fait |
|---|---|---|
| Besoin par défaut | `RestScorer.defaultSleepNeedHours = 8.0` (`AnalyticsEngine.kt`) | 8 h si pas de besoin personnel. |
| Besoin personnel | `sleepNeedHours` / `sleepNeedNights` (`AnalyticsEngine`) | passé au score Rest ; `sleepNeedNights = 0` = encore sur 8 h. |
| Dette | `SleepDebt.kt` (`needHours` paramétrable) ; UI `SleepDebtLedgerCard` | dette de sommeil sur nuits récentes. |
| Prévision récupération | `RecoveryForecast.defaultNeedHours` | |
| Plancher perso | `CoupledScreen.sleepNeedForDay` (plancher « 7,5 h personal-mean », « matches SleepScreen needMin / SleepView.sleepNeedMin ») | **calcul divergent**. |
| Besoin rappel | `WindDownStore.sleepNeedMinutes`, `leadMinutes`, `bedtimeFor`-like : `wake − sleepNeed − lead` (min du jour) | **seule règle de « coucher » existante.** |
| Alarme téléphone | `phoneAlarmEnabled/TargetMinutes/WindowMinutes`, fenêtre intelligente + alarme OS exacte (permission `canScheduleExactAlarms`) | |
| Alarme sangle | `smartAlarmEnabled/Minutes/Weekdays/DayOverrides` (`StrapAlarmCard`) ; `buzzWhoop4Enabled` | programme hebdo **de réveil** avec exceptions par jour. |
| Rappel coucher | `WindDownStore`, `WindDownScheduler` (`WindDownCard`) | notification. |

**Plusieurs calculateurs de besoin divergent** (`defaultSleepNeedHours`, `CoupledScreen.sleepNeedForDay`, `needMin` de `SleepScreen`, `SleepDebt.needHours`, `RecoveryForecast.defaultNeedHours`, `WindDownStore.sleepNeedMinutes`). **À implémenter** : un `SleepNeedProvider` unique (§9.3) ; tant qu'il n'existe pas, le planificateur affiche le besoin **avec sa source** et ne mélange pas.

### 6.2 Absent aujourd'hui (à ne pas présenter comme existant)

- ~~Aucune définition de « Améliorer mon sommeil »~~ → **décision utilisateur reçue (2026-12-01)** : ≈ +1 h de temps au lit (§6.3). Reste **À implémenter** : aucun code n'existe.
- Aucun calcul de **coucher/réveil recommandés** autre que `wake − need − lead` de `WindDownStore`.
- Aucun **programme hebdomadaire de coucher** (seul le réveil de la sangle a jours + exceptions).
- Aucune confirmation fiable que le firmware a **réellement armé** l'alarme (l'app envoie la commande ; pas d'accusé lisible prouvé).
- Aucun pourcentage 100/85/70 %.

### 6.3 Écran Planificateur (`sleep_planner`, **À implémenter**)

```
┌ ✕  Planificateur de sommeil        ? ┐
│ OBJECTIF                              │
│ (•) Atteindre mon besoin              │  SegmentedPill, 2 choix
│ ( ) Améliorer mon sommeil (+ ~1 h)    │
├───────────────────────────────────────┤
│  Coucher        Réveil                │
│  22:40          06:30                 │  Gros chiffres 44 sp
│  recommandé     programmé             │
│  ▓▓▓▓▓▓▓▓▓▓ besoin : 7 h 50           │
│  Temps au lit visé : 7 h 50 / 8 h 50  │
│  Pourquoi ? › (formule + sources)     │
├───────────────────────────────────────┤
│ ALARME DE LA SANGLE      [  ON ]      │
│ État : programmée sur la sangle…      │  libellé exact §6.4
├───────────────────────────────────────┤
│ PROGRAMME HEBDOMADAIRE                │
│ L M M J V S D  (chips 48 dp)          │
│ Lun 06:30 · Mar 06:30 · Sam 08:00 …   │  exceptions par jour
└───────────────────────────────────────┘
```

- **Objectif** (2 choix) :
  - « Atteindre mon besoin » : coucher = réveil − besoin (− latence si définie). **Seule formule documentée ici** = celle de `WindDownStore` (réveil − besoin − marge). La **marge d'endormissement** : valeur actuelle `WindDownStore.leadMinutes` (à confirmer, **À valider** si c'est une latence ou un rappel avant coucher).
  - « Améliorer mon sommeil » — **décision utilisateur confirmée : « Ajouter environ 1 h au besoin calculé »** : coucher = réveil − (besoin + marge d'amélioration) − latence éventuelle, avec `marge d'amélioration = 60 min` **par défaut**. C'est du **temps au lit supplémentaire, distinct du besoin de sommeil** : le besoin affiché reste le besoin (ex. 7 h 50) ; le « temps au lit visé » devient 8 h 50. L'UI ne dit **jamais** que le besoin a changé, ni que +1 h « améliore » le sommeil de façon prouvée. Texte : « Objectif : vous coucher environ 1 h plus tôt que votre besoin pour vous laisser de la marge. C'est un objectif NOOP, pas une garantie. »
    - Valeur de départ **60 min, non modifiable en v1** ; marge **configurable = évolution possible** (**À valider**, aucun contrôle visible tant que non décidé).
    - Si le coucher calculé est irréaliste (ex. temps au lit > 12 h), afficher « Cet horaire est très tôt ; ajustez votre réveil. » plutôt que tronquer en silence (seuil **À valider**).
    - Les options (a) dette plafonnée, (b) cible de régularité, (c) combinaison ne sont **pas retenues** en v1.
- **Réveil recommandé** : si programme hebdo pour ce jour → son heure ; sinon heure habituelle (**À valider** source : médiane des réveils récents).
- **Besoin affiché** : `needMinutes` + `needSource` : « Votre besoin : 7 h 50 (moyenne de vos 14 dernières nuits) » ou « Besoin par défaut : 8 h (pas assez de nuits) ». Jamais de pourcentage de « performance » inventé.
- **« Pourquoi ? »** : feuille listant la formule en clair : « Atteindre mon besoin » = réveil − besoin − latence ; « Améliorer mon sommeil » = réveil − (besoin + 60 min) − latence. Entrées (besoin + source, marge, latence, réveil) et provenance, plus « Règle NOOP transparente, calculée sur ce téléphone. Elle ne reprend pas les calculs de WHOOP. Ce n'est pas un conseil médical. »
- **Programme hebdomadaire** : réutilise `AlarmWeekdayPicker`, `AlarmDayOverridePicker`, `smartAlarmWeekdays/DayOverrides` (existants, réveil). Le programme **de coucher** est dérivé (réveil du jour − besoin) tant qu'aucun stockage dédié n'existe ; **À implémenter** si on veut des heures de coucher libres.
- **Interface backend** : `SleepPlan` / `SleepPlanner` (§9.3).

### 6.4 États de l'alarme — libellés exacts

L'état affiché doit refléter ce que l'app **sait**, pas ce qu'elle espère.

| État réel | Pastille | Texte FR (affiché sous le toggle) |
|---|---|---|
| Désactivée | Neutre | « Alarme sangle désactivée. » |
| Activée, **WHOOP 4.0 connecté** | Positif | « Commande d'alarme envoyée à la sangle pour {HH:mm}. Testée sur WHOOP 4.0. Gardez une alarme de secours pour tout réveil important. » (texte existant, `StrapAlarmCard`) |
| Activée, **sangle non connectée** | Warning | « Enregistrée. Connectez la sangle pour qu'elle soit envoyée ; rien n'est armé tant qu'elle est hors ligne. » |
| Activée, **5/MG, mode Expérimental OFF** | Warning | « Heure enregistrée mais la sangle n'est PAS armée. Activez le mode Expérimental (Paramètres > Avancé). » (existant) |
| Activée, **5/MG, Expérimental ON** | Warning (pas Positif) | « Commande expérimentale envoyée. Un réveil par la sangle n'est pas confirmé sur 5/MG. Gardez une alarme de secours. » |
| Alarme téléphone sans permission d'alarme exacte | Warning | « NOOP n'a pas l'autorisation de programmer des alarmes exactes : votre réveil n'est pas garanti. [Autoriser] » (existant, ouvre `requestExactAlarmAccess`) |

**Interdit** : « Alarme armée » ou une coche verte sur 5/MG ; « Armée sur la sangle » sans connexion ; toute promesse de réveil sans mention de l'alarme de secours. Aucun accusé firmware n'est lisible → le vocabulaire est « commande envoyée », pas « armée/confirmée » (**À valider** : le texte existant « Armed on the strap itself » (`SmartAlarmScreen`) est plus fort que la preuve → à remplacer par « envoyée »).

Activer/désactiver : toggle (48 dp) → `vm.setSmartAlarmEnabled(Boolean)` ; désactivation immédiate + snackbar « Alarme désactivée [Annuler] » (**À implémenter**).

---

## 7. Actions → destinations / effets

### 7.1 Contrôles principaux

| Écran | Contrôle | Destination / effet | Retour |
|---|---|---|---|
| Accueil | Avatar | `settings` (`onOpenSettings`) | X/Back → Accueil |
| Accueil | ‹ › / titre / swipe | jour ±1 / `DatePickerDialog` (`launchDayOffset`, `dayNav*`) | — |
| Accueil | `+` | feuille actions rapides : FC en direct (`live`), Démarrer une séance (`workouts`), Journal (`insights`), Respiration (`breathe`) | Back ferme la feuille |
| Accueil | Batterie | `devices` | X/Back → Accueil |
| Accueil | [Synchroniser] (bandeau) | lance un offload (garde : `connected && bonded && !backfilling`) ; état « en cours » | reste sur l'écran |
| Accueil | Bandeau (hors bouton) | `devices` | X/Back → Accueil |
| Accueil | Anneau Sommeil / « Voir le sommeil complet » | tab `sleep` (sélection de tab) | tab |
| Accueil | Anneau Récupération | `ChargeBreakdownSheet` | Back ferme |
| Accueil | Anneau Effort | `workouts` (**À valider**) | X/Back |
| Accueil | Carte FC (corps) | `FullDayChartScreen` | X/Back |
| Accueil | Graphe FC (toucher) | sélection d'un point (pas de navigation) | — |
| Accueil | Activité | `workouts` ; pas → `vital_detail/{key}` | X/Back |
| Accueil | Moniteur santé | `health` | X/Back |
| Accueil | Stress | `stress` | **X** (existant) / Back |
| Accueil | Tendances | tab `trends` | tab |
| Accueil | Ce soir [Planifier] | `sleep_planner` | X/Back → Accueil |
| Accueil | Carte « Vos cartes » | `onOpenMetric(key)`, `onOpenStress`, `onOpenHealth`, `onOpenSleep`, `onOpenHydration` | X/Back |
| Accueil | Bannière séance en cours | `live` + `openActiveWorkout()` | — |
| Sommeil | ‹ › nuit | nuit précédente/suivante (`selectNight`) | — |
| Sommeil | Carte Ce soir | `sleep_planner` | X/Back → Sommeil |
| Sommeil | Tuile métrique | feuille `SleepMetricDetailSheetContent` | Back ferme |
| Sommeil | Marquer le sommeil | `SleepMarkCard` → `SleepMarkType` ; **bannière Annuler** (`SleepUndoBanner`) | — |
| Planificateur | Objectif | change le calcul (§6.3) | — |
| Planificateur | Toggle alarme sangle | `setSmartAlarmEnabled` | snackbar Annuler |
| Planificateur | Jours / exceptions | `setSmartAlarmWeekdays`, `setSmartAlarmDayOverride` | — |
| Planificateur | « Pourquoi ? » | feuille d'explication | Back ferme |
| Planificateur | Réglages avancés d'alarme | `smart_alarm` | X/Back → Planificateur |
| Alarmes | Fenêtre intelligente (toggle/heure/durée) | `setPhoneAlarmEnabled/TargetMinutes/WindowMinutes` ; permission exacte → `requestExactAlarmAccess` | — |
| Alarmes | Buzz sangle | `setBuzzWhoop4Enabled` | — |
| Tendances | Période | filtre graphes (`TrendsRange`) | — |
| Tendances | Carte métrique | `vital_detail/{key}` ou détail | X/Back |
| Séances | [Ajouter] | `ManualWorkoutDialog` | Annuler/Back ferme |
| Séances | Ligne | `WorkoutDetailSheet` | Back ferme |
| Séances | Sélection → Fusionner / Supprimer | `MergeSportDialog` / **confirmation** | — |
| Plus | Entrée | `navigateChild(route)` | X/Back → Plus |
| Settings | Ligne | enfant `settings/*` ou route propriétaire | X/Back → Settings |
| Appareils | Batterie/ligne appareil | détail/menu | — |
| Appareils | [Synchroniser maintenant] | offload | — |
| Appareils | Oublier | `ConfirmDialog` | — |
| Appareils | [Ajouter] | `AddDeviceWizard` | X/Back |
| Sauvegarde | Restaurer | **dialogue** puis restauration + relance | — |
| Sources | Import fichier | `OpenDocument` → `runImport` | — |
| Sources | Supprimer données Apple | `AlertDialog` (existant) | — |

### 7.2 Back / Close (règle)

| Contexte | X | Back système |
|---|---|---|
| Tab racine hors `today` | aucun | → `today` |
| `today` | aucun | quitte l'app |
| Enfant (push) | `popBackStack()` | idem X |
| Feuille / dialogue | X facultatif en en-tête | ferme la feuille seulement |
| Timeline profonde (`FullDayChartScreen`) | `onBack` | `BackHandler(onBack)` |
| Écran d'import/restauration en cours (`busy`) | désactivé | **bloqué** pendant l'écriture (**À valider**) |

### 7.3 Confirmations sensibles

| Action | Aujourd'hui | Cible |
|---|---|---|
| Import `.noopbak` depuis **Settings** (`importLauncher`) | **aucune confirmation** | **À implémenter** : redirigé vers `backup_sync` (dialogue existant). |
| Import `.noopbak` depuis **DataSources** | **aucune confirmation** | idem (bloc retiré). |
| Restaurer depuis `BackupSyncScreen` | dialogue (existant) | conserver ; expliquer que la sauvegarde courante sert de rollback temporaire en cas d'échec, puis est supprimée si la restauration réussit. Proposer une sauvegarde exportée préalable si l'utilisateur veut garder une copie. Bouton destructif « Remplacer » `statusCritical`. |
| Supprimer données importées (Apple Santé) | `AlertDialog` (existant) | conserver (`confirmDeleteApple`) |
| Oublier un appareil | `ConfirmDialog` (existant) | conserver |
| Recalibrer la baseline Charge | dialogue (existant, `SettingsScreen`) | conserver, déplacé dans `settings/advanced` |
| Supprimer une séance / fusion | à vérifier | **À implémenter** confirmation + Annuler |
| Activer l'alarme sans permission exacte | redirection système | texte explicite avant redirection |
| Désactiver alarme sangle | immédiat | snackbar Annuler |
| Activer sondes expérimentales 5/MG | toggle direct | **À valider** : dialogue « Expérimental, non vérifié » |

Pattern commun **À implémenter** : `ConfirmDestructiveDialog(title, body, confirmLabel, onConfirm)` (§9.2), fond `surfaceOverlay`, bouton confirmer `statusCritical`, annuler `accent` texte, titre `title2`, corps `body`, jamais Back = confirmer.

### 7.4 « Diffuser la FC » : deux fonctions, deux noms

| Fonction | Code | Libellé FR cible | Où |
|---|---|---|---|
| Le **téléphone** rediffuse la FC en capteur Bluetooth standard (0x180D/0x2A37) pour Garmin/Zwift/salle ; marche avec toute WHOOP ; local | `HrBroadcaster`, `DataSourcesScreen` « Broadcast heart rate », `MainActivity` | « Partager ma FC avec une autre appli (via le téléphone) » | `data_sources` |
| La **sangle** diffuse elle-même sa FC (firmware 5/MG, expérimental) | `PuffinExperiment.broadcastHr`, `vm.ble.setBroadcastHr` | « Diffusion FC par la sangle (5/MG, expérimental) » | `settings/advanced` |

Chaque libellé précise « ce n'est pas la même chose que… » en une ligne avec lien vers l'autre.

---

## 8. États et provenance (matrice)

### 8.1 Distinctions obligatoires

| Concept | Définition | Ne pas confondre avec |
|---|---|---|
| **Chargement** | Lecture en cours | calibration, vide |
| **Valeur** | Nombre réel | zéro |
| **Zéro réel** | Mesure = 0 (ex. effort 0,0) | absent (`null`) |
| **Absent** | `null`/pas de ligne | zéro |
| **Calibration** | Pas assez de nuits pour un score personnel (`ScoreState.Calibrating`, `Baselines.minNightsSeed`) | absence de données |
| **Reporté** | Score d'un jour précédent affiché (`ScoreState.CarriedLastNight`, `carriedCaption`, `isCarryStale`) | score du jour |
| **Périmé** | Donnée plus ancienne que le seuil | nouveau |
| **Erreur** | Échec de lecture/sync | vide |

**Rest, Effort, Récupération** ont des causes/provenances différentes (`ScoreState` couvre la **Récupération/Charge** : `Scored`, `Calibrating`, `CarriedLastNight`, `NeedsStrap`). **À implémenter** : un `ScoreDisplayState` générique par métrique (§9.2) au lieu de réutiliser `ScoreState` pour Rest et Effort.

**Today vs Trends** : Today peut afficher un **Rest reporté** (`freshRestScore`, `carriedDay`) et un **Effort live** (`effortScale`, point « Effort maintenant ») alors que Trends lit les lignes `DailyMetric` banquées. Les deux **peuvent diverger** ; **ne pas promettre l'identité** tant que le backend ne la garantit pas. Texte : sous l'anneau Today « Effort en cours — se fige à la clôture du jour » (**À valider**) ; sur Trends « Valeurs des jours clôturés ».

### 8.2 Matrice (par métrique)

| Métrique | Chargement | Valeur | Zéro réel | Absent / vide | Calibration | Reporté / périmé | Erreur | Provenance affichée |
|---|---|---|---|---|---|---|---|---|
| **Sommeil (Rest)** | squelette | « 86 % » + durée | « 0 % » improbable ; si 0 → « 0 % » + cause | « — » + « Pas de nuit détectée » | « Calibration : N nuits » | « Dernière nuit : {date} » | « Nuit illisible [Réessayer] » | « NOOP · calculé sur ce téléphone » / « Importé · {source} » (`restHeroSource`) |
| **Récupération (Charge)** | squelette | « 94 % » + mot (`readinessWord`) | « 0 % » | « — » + `NeedsStrap` « Pas de données aujourd'hui. Sangle portée et connectée cette nuit ? » | `Calibrating` « Environ N nuits avant des scores personnels » | `CarriedLastNight` : « Dernière récupération · {date} » (stale → « Dernière session notée ») | idem | `provenanceBadgeLabel` : « Sur l'appareil / Whoop / Apple Santé / Health Connect » |
| **Effort (Strain)** | squelette | « 7,4 » (échelle `EffortScale`) | « 0,0 » **valeur affichée** | « — » seulement si pas de FC du jour | « Effort après quelques jours de FC » (**À valider** s'il existe une calibration d'effort) | « Effort en cours / figé à la clôture » | idem | « NOOP · FC de la sangle » |
| **FC 24 h** | §5.3 | courbe | n/a | « Aucune FC… » | uniquement vraie calibration | « Données jusqu'à {HH:mm} » | « Impossible de lire… » | « Sangle {nom} » / « Importé » |
| **Heures du sommeil** | squelette | « 22:50 → 06:48 » + fuseau courant et offsets aux bornes | n/a | « — » | n/a | « Modifié à la main » | idem | provenance issue de la session si disponible; ne jamais la déduire des horaires |
| **Sync** | « Vérification… » | §4.1 B | n/a | « Jamais synchronisée » | n/a | « Données jusqu'à… » | « Synchronisation échouée » | « Sangle {nom} » |
| **Alarme** | — | §6.4 | — | « Désactivée » | — | — | — | « Commande envoyée / non confirmée » |
| **Pas** | squelette | « 6 420 » | « 0 » | « — » | n/a | n/a | idem | `stepsEstimateCaption` (estimation/capteur) |
| **Fitness Age estimée NOOP** | squelette | « 34 ans · estimée NOOP » | n/a | « n/4 jours de FC de repos » | n/a (prérequis) | « Calculée il y a n jours » | idem | « Nes/HUNT non-exercice, 7 j » (`FitnessAgeEngine`) |
| **VO₂max** | squelette | « 42 » + badge | n/a | « Tour de taille requis (estimé) » | n/a | idem | idem | « Mesuré · {source} » / « Importé · {source} » / « Estimé NOOP » |
| **Vitality** | squelette | « {valeur} · estimation NOOP » | n/a | « n/3 facteurs » | n/a | idem | idem | « Gompertz, 7 j, non clinique, ≠ WHOOP Age » (`VitalityEngine`) |
| **Moniteur santé** | squelette | « Dans votre plage habituelle · n/N » | n/a | « Aucun signe vital reçu » | n/a | « Dernières valeurs : {date} » | idem | « Live · Importé {source} · repères `VitalBands` » |

### 8.3 Rendu visuel des états (identique partout)

| État | Chiffre | Anneau/graphe | Légende |
|---|---|---|---|
| Chargement | squelette `surfaceInset` | piste seule | « Chargement… » |
| Valeur | `textPrimary` | rempli | provenance |
| Zéro réel | « 0 » `textPrimary` | piste, **marqueur de départ** visible | « 0 enregistré » |
| Absent | « — » `textTertiary` | piste hachurée | cause (une phrase) |
| Calibration | « — » `textTertiary` | piste + points de progression (N/seed) | « N nuits restantes » |
| Reporté | `textSecondary` | rempli atténué (alpha 0,6) | « {date} » |
| Périmé | `textSecondary` | atténué + hachures | « Depuis {HH:mm} » |
| Erreur | « ! » `statusCritical` | piste | « Réessayer » |

Source de textes existants à réutiliser : `ScoreState.noteText`-like (`ScoreStateNote`), `carriedCaption`, `buildingHint`, `restCaption`.

---

## 9. Priorités, ordre d'implémentation, interfaces à extraire

### 9.1 Ordre recommandé

| # | Lot | Contenu | État au 2026-12-02 | Risque restant |
|---|---|---|---|---|
| P0 | **Honnêteté** | Statut de nuit, fraîcheur, alarme, chargement et calibration | Partiellement livré : accueil distingue transfert, dernier échantillon et nuit; erreurs/vides restent à valider avec le bracelet réel. | Validation appareil |
| P0 | **Sécurité données** | Import `.noopbak`, snapshot et retour arrière | Snapshot SQLite/WAL testé en CI sur émulateur API 35; échec complet de restauration et retour arrière restent à tester. | Scénarios d'import réels |
| P1 | **Navigation** | Quatre onglets, écrans enfants, retour, Plus et réglages | Base native intégrée; retours de pile et restauration d'état non parcourus sur appareil. | Validation appareil |
| P1 | **FC 24 h** | Fenêtres, axe temporel, trous, sélection | Implémenté et couvert par tests ciblés; rendu et TalkBack non inspectés. | Validation visuelle |
| P2 | **États des scores** | Zéro, absence, calibration et report | Les états principaux sont distingués dans l'accueil; les valeurs de la base de l'utilisateur doivent confirmer le cas Rest/Effort signalé. | Données appareil |
| P2 | **Planificateur** | Besoin enregistr? ou estimation explicitement nomm?e, +60 min de temps au lit pour ? Am?liorer ?, calcul d?heure de coucher et acc?s aux alarmes existantes. | Carte ? Ce soir ? candidate int?gr?e ? Accueil et Sommeil dans la branche; elle reste consultative et n?arme pas d?alarme. Le programme hebdomadaire reste dans Alarmes. CI et validation appareil en attente. | Compilation, lien d?alarme et validation des ?tats r?els |
| P3 | **Heures/fuseau** | Heure locale appareil et diagnostic de la nuit de Dubaï | Fuseau et offset affichés pour chaque borne; cause de l'intervalle observé non prouvée sans données source. | Données appareil |
| P3 | **Séances et Santé** | Hiérarchie, détails, provenance et états sans données | Retouches natives intégrées; revue statique disponible, parcours et rendu réels non inspectés. | Validation appareil |
| P4 | **Polish** | Tailles, contraste, grande police, accessibilité | Revue statique des défauts majeurs faite; tailles, contraste et TalkBack restent à mesurer. | Validation visuelle |

### 9.1.1 Avancement vérifié au 2026-12-02

- **Direction native appliquée en première passe** : fond graphite, cartes tonales sans contour décoratif, palette stable des scores, anneaux Accueil Sommeil/Récupération/Effort, navigation enfant avec retour système, anneau de score et jalons de stade de sommeil. Les prototypes HTML restent des références de composition, pas une preuve ni le rendu livré.
- **Température cutanée Accueil/Santé** : défaut confirmé. Santé sélectionnait la mesure la plus récente par champ; Accueil exigeait par erreur un score Récupération sur la même ligne. Accueil sélectionne maintenant la mesure cutanée la plus récente, d'abord aujourd'hui puis dans l'historique, avec garde contre les lignes datées dans le futur. Tests ciblés `TodayMetricTilesTest` passés.
- **Rest indisponible** : le code affichait « Calibrating » dès qu'une récupération existait sans score Rest. Aucun état de calibration Rest n'est établi par cette condition; l'accueil dit maintenant « Non calculé / pour cette nuit », sans supposer que la nuit n'a pas été suivie.
- **Rest absent après réappairage** : le correctif de résolution active + canonique est fusionné et couvert par les checks Android des PR #13/#14. Les valeurs réelles de la base du téléphone restent à confirmer. L'anneau Rest distingue maintenant valeur, report et absence de score; l'absence de score ne suffit plus à afficher « Calibrating ».
- **FC 24 h** : `HrSeries`, axe proportionnel au temps, fenêtres glissantes 24/12/6/3/1 h, sélection datée et coupures de données sont intégrés. Le halo suit le dernier point réel, les coordonnées restent alignées après filtrage et l'état vide est distinct du chargement. La revue statique confirme ces comportements; la lisibilité et l'accessibilité visuelles restent à inspecter sur téléphone.
- **Retour et navigation** : les quatre onglets sont conservés; la barre a largeur plafonnée, état sélectionné sémantique, indication d'appui et contrôles enfants avec retour. Le retour système et la restauration complète de pile n'ont pas été parcourus sur appareil.
- **Contrôles ciblés confirmés dans le code** : le repère Stress reste visible à un score nul; le statut BLE est neutre et n'annonce pas une fraîcheur; les anneaux ont une description TalkBack. Ces points viennent d'une revue statique, pas d'une capture d'exécution.
- **CI et publication** : les tests JVM et instrumentés ainsi que le build signé ont réussi dans les workflows GitHub de la PR #14 et de la release `v8.2.16` (versionName `8.2.16`, versionCode `275`). Le test SQLite/WAL a passé sur émulateur API 35 en CI. Cela vérifie le stockage et la compilation, pas le rendu Compose.
- **Limites restantes** : aucun rendu UI de cette version n'a été inspecté sur appareil ou émulateur; ce checkout Windows n'a pas de Java, platform-tools ni AVD installés. Le fuseau est maintenant affiché par borne avec son offset local, mais la nuit précise de Dubaï reste non attribuée faute de ligne SleepSession/export de l'utilisateur.

### 9.2 Composants et interfaces UI (petits fichiers, sous `android/app/src/main/java/com/noop/ui/`)

Extraire du code existant, **un composant = un fichier**, pas de logique dans `TodayScreen.kt` (5 981 lignes) ni `SettingsScreen.kt` (2 792).

| Fichier (à créer) | Contenu | Origine |
|---|---|---|
| `nav/ChildNav.kt` | `fun NavHostController.navigateChild(route)` ; garder `navigateTopLevel` pour tabs | `AppRoot.kt` |
| `nav/ChildScreenScaffold.kt` | `@Composable ChildScreenScaffold(title, onClose, content)` : `ScreenScaffold` + `leading = X` | pattern local `StressScreen`/`VitalDetailScreen` |
| `nav/MoreScreen.kt` | page Plus + `drawerGroups` (déplacer hors `AppRoot`) | `AppRoot.kt` |
| `home/NightSyncStatusCard.kt` | UI du bandeau | nouveau |
| `home/HomeHeader.kt` | barre haute (avatar, date, +, batterie) | `LiquidTodayHeader`, `LiquidBatteryRing`, `QuickActionDisc` |
| `home/HeroRings.kt` | anneaux | `ScoreHeroRow`, `HeroRingColumn` |
| `home/HeartRateCard.kt` | carte FC (pills, résumé) | `HeartRateTrendCard`, `HrWindowPills` |
| `charts/Hr24hChart.kt` | graphe temps réel | `OverviewHRChart` |
| `charts/HrSeries.kt` | modèle pur + trous (testable JVM) | nouveau |
| `common/ScoreDisplayState.kt` | état unifié | `ScoreState` |
| `common/StateViews.kt` | `LoadingSkeleton`, `EmptyCause`, `ErrorRetry` | `StressLoading`, `StressEmpty`, `SparsePlaceholder`, `EmptyTrends` |
| `common/ConfirmDestructiveDialog.kt` | dialogue sensible | `DevicesScreen.ConfirmDialog` |
| `ui/sleep/DeviceSleepTime.kt` | `deviceSleepTime(start,end,zone)`, `deviceSleepDateLabel(ts,zone)` | heures locales de sommeil avec offset à chaque borne; `uiTzOffsetSec` reste un helper distinct pour la sélection de nuit |
| `settings/SettingsHome.kt` + `SettingsProfile.kt`, `SettingsAppearance.kt`, `SettingsData.kt`, `SettingsHealth.kt`, `SettingsAdvanced.kt`, `SettingsAbout.kt` | scission de `SettingsScreen` (blocs existants, sans changer leur logique) | `SettingsScreen.kt` |
| `sleep/SleepPlannerScreen.kt`, `sleep/TonightCard.kt` | planificateur + carte Ce soir | nouveau |
| `alarm/AlarmStatusText.kt` | fonction pure `alarmStatus(...) → (tone, text)` (§6.4) | `StrapAlarmCard` |

Interfaces (signatures cibles, Kotlin indicatif, **À valider** par le backend avant figement) :

```kotlin
// Statut de nuit — fonction pure, testable
data class NightSyncStatus(
    val lastSyncCompletedAt: Long?,      // LiveState.lastSyncAt (fin d'offload)
    val dataThroughTs: Long?,            // dernier échantillon réel
    val nightSession: NightSummary?,     // null = aucune nuit détectée
    val syncing: Boolean, val connected: Boolean, val error: String?,
)
data class NightSummary(val startTs: Long, val endTs: Long, val origin: String /* NOOP | import */)
fun resolveNightSync(live: LiveState, latestHrTs: Long?, night: SleepSession?, nowSec: Long): NightSyncStatus

// Série FC
data class HrPoint(val ts: Long, val bpm: Double)
data class HrSeries(val windowStart: Long, val windowEnd: Long, val points: List<HrPoint>,
                    val gaps: List<LongRange>, val dataEnd: Long?)
fun buildHrSeries(buckets: List<HrBucket>, windowStart: Long, windowEnd: Long, bucketSec: Long = 300, gapFactor: Int = 2): HrSeries

// État de score
sealed interface ScoreDisplayState {
    data object Loading : ScoreDisplayState
    data class Value(val v: Double, val provenance: Provenance) : ScoreDisplayState   // inclut 0.0
    data class Calibrating(val nightsRemaining: Int) : ScoreDisplayState
    data class Carried(val asOfDay: String, val stale: Boolean) : ScoreDisplayState
    data class NoData(val cause: NoDataCause) : ScoreDisplayState                     // jamais confondu avec 0
    data class Error(val message: String) : ScoreDisplayState
}

// Planificateur
enum class SleepGoal { REACH_NEED, IMPROVE /* = REACH_NEED + improveMarginMin (défaut 60) de temps au lit */ }
data class SleepNeed(val minutes: Int, val source: NeedSource, val nightsUsed: Int)
data class SleepPlan(val goal: SleepGoal, val bedtimeMin: Int, val wakeMin: Int, val need: SleepNeed,
                     val timeInBedMin: Int, val improveMarginMin: Int /* 0 ou 60 */,
                     val formulaId: String, val inputs: List<PlanInput>)
interface SleepNeedProvider { suspend fun current(): SleepNeed }
interface SleepPlanner { suspend fun plan(goal: SleepGoal, wakeMin: Int, dayOfWeek: Int): SleepPlan }
```

Contrainte backend : `SleepNeedProvider` **remplace** les calculateurs divergents sans changer silencieusement les scores existants (la migration des appels `RestScorer`/`SleepDebt`/`CoupledScreen` est un lot séparé **À valider**).

### 9.3 Tests à écrire par le backend (hors périmètre de ce document)

Tests disponibles et exécutés par la CI Android : `HrSeriesTest` (bornes, tri, doublons, trous, zéro), `ChartSelectionLabelTest`, `DeviceSleepTimeTest` (fuseau et changement de date), `TodayMetricTilesTest`, et les tests instrumentés SQLite/WAL de §9.1.1. Les essais de données réelles, de rendu et de restauration complète après interruption restent listés dans `ANDROID_RELEASE_TODO.md`.

---

## 10. Captures WHOOP → idée conservée → adaptation NOOP

Une revue visuelle indépendante a ouvert les **34 captures**. Le README décrit maintenant leur contenu réel : trois images rangées dans `sleep-trends/` sont des graphes de fréquence cardiaque sur la journée (paysage), et les cinq autres montrent les tendances de sommeil. La capture `recovery/20260811_133138` montre le stress, pas le détail Récupération. Les détails Récupération et Activité restent sans référence WHOOP; les wireframes NOOP sont donc fondés sur les écrans et données Android existants. Ces captures contiennent parfois des notifications, noms ou identifiants; ne pas les publier sans masquage.

| Capture source | Idée conservée | Adaptation NOOP |
|---|---|---|
| `overview/…132219_overview.jpg` — trois anneaux Sommeil · Récupération · Effort, libellés MAJUSCULES + chevron, cartes Moniteur santé / Moniteur de stress côte à côte, titre « Ma journée » | Ordre des 3 scores ; anneaux épais, chiffre central, chevron de profondeur ; 2 cartes 50/50 | Ordre identique mais **avec le bandeau État de nuit au-dessus** (absent chez WHOOP) ; carte Santé « plage habituelle » + « repère, pas un diagnostic » (`VitalBands`) ; 2 col → 1 col en grande police ; pas de bannière d'abonnement ni wordmark. |
| `overview` — barre haute avatar · flamme · ‹ AUJOURD'HUI › · batterie | Avatar à gauche, stepper de jour au centre, batterie à droite | Avatar → Paramètres (confirmé produit) ; pas de flamme/« streak » ; `+` conservé à droite ; cœur Soutien déplacé dans À propos. |
| `overview` — carte « VFC élevée … récupération maximale » | Une carte d'« insight » courte sous les anneaux | **Non reprise** (interprétation santé non validée) ; éventuel insight NOOP seulement avec source calculée (`ReadinessSection`, **À valider**). |
| `sleep-planner/…132230` — carte « SOMMEIL DE CE SOIR » : coucher recommandé 01:15, réveil + « ALARME ACTIVÉE », bouton « Modifier l'alarme » | Carte compacte « Ce soir » avec les deux heures et l'état d'alarme | `TonightCard` (§4.1 H, §4.2) ; texte d'état d'alarme **exact** (§6.4), pas de vert sur 5/MG ; bouton « Planifier ». |
| `sleep-planner/…132234` — « Demain, je veux : ATTEINDRE MES BESOINS EN SOMMEIL », grosses heures, barre hachurée avec durée (8:40) et « OPTIMAL 00:30–10:05 », bloc ALARME avec toggle | Sélecteur d'objectif ; deux gros chiffres ; barre de durée hachurée (« plein = vous, haché = contexte ») ; alarme dans le même écran | Objectif à 2 choix (le second = besoin + 60 min de temps au lit, décision utilisateur) ; barre de durée NOOP **sans** plage « optimale » ni 100/85/70 % (formule inconnue) ; bouton « Pourquoi ? » montrant la formule NOOP ; programme hebdo ajouté (WHOOP en a un entrée distincte). |
| `sleep-planner/…132237` — réglage coucher/réveil | Ajustement manuel des deux heures | Sélecteurs `TimeChip` existants (`NotificationsSettingsScreen.TimeChip`), plage de 15 min **À valider**. |
| `sleep/…` (score, durée & stades, restorative, efficacité, stress du sommeil, besoin & régularité) | Héros score + durée puis stades ; besoin vs dormi ; régularité | Ordre §4.2 ; `HoursVsNeededCard`, `SleepConsistencyCard`, `StageBreakdownRows` conservés ; hachures = « habitude typique » (`StagesVsTypical`). |
| `sleep-trends/…` (graphes hebdo : sommeil, besoin, durée, régularité, efficacité) | Petits graphes empilés avec période | `TrendsScreen` (`TrendsRange`, `MetricTrendCard`) ; trou = placeholder (`SparsePlaceholder`). |
| `recovery/…133138` — Moniteur de stress quotidien | Courbe journée + bandes | `StressScreen` (`DaytimeStressLine`, `StressTotalsBar`) ; X enfant ; libellé « proxy depuis votre base », pas de diagnostic. |
| `healthspan/…` (âge WHOOP, rythme de vieillissement, métriques) | Liste de métriques avec barre | `HealthScreen` (`FitnessAgeSection`, `VitalitySection`) ; **« Fitness Age estimée NOOP » / « Vitality »** (§4.3.1), jamais « âge de santé » ni équivalent WHOOP Age ; VO₂max mesuré/importé vs estimé distingués. |
| `device/…` (batterie, réglages FC, appareil connecté) | Carte appareil + réglages | `DevicesScreen` (`DeviceCard`, `BatteryTube`) ; réglages FC du firmware dans `settings/advanced`. |
| **[RÉF MANQUANTE]** détail activité/séance | — | Conception depuis `WorkoutsScreen` (§4.4). |
| **[RÉF MANQUANTE]** détail récupération/readiness | — | Conception depuis `ChargeBreakdownSheet`, `RecoveryDriversSection`, `ReadinessSection` ; **À valider** après capture éventuelle. |
| Aucun écran profil/compte WHOOP | — | Settings NOOP simple (§4.5), sans compte. |

---

## 11. Limites de ce document

- **Design et preuve** : le board décrit la cible et les adaptations natives; l'implémentation a depuis été compilée et les tests JVM/instrumentés ont passé dans GitHub Actions pour la PR #14 et `v8.2.16`. Le test SQLite/WAL a tourné sur émulateur API 35. Cela ne constitue pas une inspection visuelle Compose.
- **Rendu Android** : aucune capture NOOP ni parcours TalkBack n'a été réalisé sur téléphone ou émulateur. Les largeurs 360/430 dp, polices agrandies, contraste clair/sombre et interactions graphiques restent à contrôler. L'hôte Windows actuel n'a pas de JDK, ADB ni AVD configuré.
- **Captures WHOOP** : l'inventaire et les 34 captures classées ont été examinés. Il ne contient pas de détail d'activité/séance ni de détail de récupération; les recommandations pour ces vues s'appuient donc sur les fonctions et données NOOP existantes.
- **Cas Dubai** : la présentation emploie désormais le fuseau système de l'appareil et affiche l'offset de chaque borne. La nuit précise reste non diagnostiquée faute de ligne SleepSession/export et d'identifiant de fuseau pris au moment des données. Aucun décalage fixe n'est appliqué.
- **Sleep Planner** : formule WHOOP inconnue et non reproduite. « Améliorer mon sommeil » = besoin + environ 60 min de temps au lit est une règle NOOP décidée par l'utilisateur, pas une capacité livrée ni une promesse d'effet santé.
- **Fitness Age / Vitality / VO₂max** : les indications viennent de l'audit backend; elles ne doivent pas être présentées comme âge biologique/clinique ni comme équivalentes aux formules propriétaires WHOOP.
- **Alarme** : aucun accusé firmware fiable n'a été établi pour confirmer l'armement; les états UI restent à vérifier sur les modèles physiques pris en charge.
- **Données de l'utilisateur** : la résolution active + canonique est couverte par test, mais l'origine du Rest vide et de l'Effort observés sur le téléphone ne peut être confirmée sans consulter ses données et son écran après mise à jour.
- **Back-stack** : navigation enfant, X et barre à quatre onglets sont intégrés; le comportement depuis chaque origine, les deep-links et la restauration après processus restent à essayer sur Android.
- **Libellés et interfaces** : des chaînes ajoutées à Santé, Stress et Séances sont traduites; le parcours complet en français et les autres langues n'ont pas fait l'objet d'une relecture runtime exhaustive.

### Direction visuelle confirmée, 2026-12-01

- Base Android quasi noire, surfaces charbon ton sur ton et accent jaune chaud `#FFD43B` pour les actions, liens et focus.
- Les quatre onglets Accueil, Tendances, Sommeil et Plus sont conservés.
- Les couleurs des données restent distinctes quand elles codent un score ou une zone. Aucun texte, logo ou parcours propriétaire WHOOP n’est repris.
- Le thème sombre devient le choix par défaut d’une nouvelle installation. Un thème déjà enregistré reste inchangé.
- Sur Accueil, la synchronisation précède les anneaux; les notes explicatives viennent après les scores. Les preuves de transfert, d’échantillons et de nuit restent séparées.
