# Prototype · Accueil / Today

Fichier : [`index.html`](index.html) — HTML/CSS/JS natifs, autonome, aucun réseau ni CDN. À ouvrir directement dans un navigateur (mobile, ou fenêtre 360–430 px). Données **fictives** ; « maintenant » est figé à mar. 1 déc. 2026, 08:05. Sources : `ANDROID_REDESIGN_BOARD.md` (§4.1, §5, §7, §8), `prototypes/README.md`, `TodayScreen.kt`, `AppRoot.kt`, `HealthScreen.kt` (`SyncStatusSection`), capture WHOOP `overview` (hiérarchie seulement : pas de wordmark, flamme, bannière d'abonnement ni carte d'insight).

## Écran couvert

Accueil quotidien uniquement, dans l'ordre du board : barre haute → bandeau **État de nuit** → anneaux **Sommeil · Récupération · Effort** → **FC 24 h** → Activité → Moniteur santé + Stress → Tendances 7 j → **Ce soir** → Sources & provenance.
Les destinations (Paramètres, Appareils, Santé…) sont de simples vues simulées avec la route cible, un X (ou pas de X pour un onglet) et l'état « Existant / À implémenter » ; elles ne sont pas maquettées.

## Panneau « Simulation » (hors app)

Ce panneau n'existe pas dans l'app : il sert à la revue.

- **Scénario d'état** (10) : nuit détectée · synchro en cours · aucune nuit · données anciennes · jamais synchronisée · sangle non connectée · échec · chargement · calibration · FC illisible.
- **Résultat de la prochaine synchro** : nuit détectée / aucune nuit / échec (pilote ce que fait le bouton Synchroniser).
- **Police 130 %** (grille Santé/Stress → 1 colonne, libellés d'anneaux sur 2 lignes) et **largeur** 360/390/430 px.
- **Retour système (Échap)** : ferme la feuille, sinon la vue, sinon indique que Back sur Accueil quitte l'app (À valider).

## Parcours cliquables

1. Lire le bandeau → **Synchroniser** → 6 « paquets » reçus → bandeau final selon le résultat choisi.
2. Anneau Sommeil ou « Voir le sommeil complet » → onglet Sommeil ; Récupération → feuille ; Effort → Séances.
3. Pills de fenêtre FC → graphe recalculé ; toucher/glisser (ou flèches ← → au clavier, Maj = pas d'1 h) → infobulle `HH:mm · bpm` ou « Pas de données de … à … ».
4. ‹ › / titre du jour → jours passés (anneaux, FC 24 h calendaires sans pills, sync remplacée par une note, Ce soir masqué) ; titre → sélecteur de date.
5. `+` → actions rapides ; batterie / bandeau → Appareils ; avatar → Paramètres.

## Contrôles → fonctions / routes Android

| Contrôle (prototype) | Android actuel | Comportement manquant / écart |
|---|---|---|
| Avatar | `LiquidTodayHeader.onOpenSettings` → `nav.navigateChild(Destination.Settings.route)` (`AppRoot.kt`) | Retour système conserve l'écran qui a ouvert les paramètres. Le X reste à ajouter à l'écran Paramètres. Zone tactile à vérifier sur appareil. |
| ‹ jour précédent | `dayNavOlder(offset)` ; `launchDayOffset` | **Chevrons visibles absents** : seul le swipe (`dayNavSwipeTarget`) existe. |
| › jour suivant (désactivé à aujourd'hui) | `dayNavNewer`, `dayNavCanGoNewer` | idem. |
| Titre du jour / sélecteur | `DatePickerDialog` (`TodayScreen.kt`) | Le prototype montre une liste de 7 jours, pas le dialogue natif. |
| `+` | `QuickActionDisc` → `onQuickActions` → `showQuickActions` ; `quickActions` : FC en direct (`live`), Démarrer une séance (`workouts`), + Journal (`insights`) et Respiration (`breathe`) d'après le board | Libellés/routes des 2 dernières non relus dans `quickActions`. |
| Batterie | `LiquidBatteryRing.onClick` → `onOpenDevices` → `navigateChild(Devices)` | Retour système conserve l'écran qui a ouvert Appareils. Batterie inconnue → « — », pas 0 %. |
| Cœur Soutien | **retiré de la barre** (`HeaderHeartButton`/`onSupport` → `Support`) | Déplacement vers Paramètres > À propos : À valider. |
| Bandeau (zone texte) | `TodayDataFreshnessCard` ; `RecordingStatusChip` reste du code mort | Carte branchée sur `lastSyncAt`, la dernière mesure HR et la dernière nuit calculée sur le téléphone. Ces trois heures décrivent des faits séparés et ne prouvent pas que la nuit est complète. Le statut consolidé `NightSyncStatus` reste à faire (board §4.1 B, §9.2). |
| Bouton Synchroniser / Appareils | `viewModel.syncNow()` ; garde `connected && bonded && !backfilling` ; `backfilling` + compte de paquets ; ouvre Appareils hors connexion | Le bouton existe dans la carte. Le bouton « Réessayer » dédié à une erreur reste à faire. |
| Anneau Sommeil / « Voir le sommeil complet » | `onOpenSleep` → `navigateTopLevel(Destination.Sleep.route)` (sélection d'onglet) | Lien « Voir le sommeil complet » : à ajouter. |
| Anneau Récupération | `showChargeBreakdown = true` → `ChargeBreakdownSheet` (via `ReadinessHeroPill`/`onOpenReadiness`) | **RÉF MANQUANTE** : facteurs du prototype fictifs. Le tap direct sur l'anneau est à câbler. |
| Anneau Effort | aucun tap défini à ma connaissance ; cible proposée `workouts` | À valider (board §4.1 C). |
| Pills 24 h/12 h/6 h/3 h/1 h/Jour | `HrWindow` (24 h glissantes par défaut, `DAY` garde l'ancien ordinal 0), `HrWindowPills` | Fenêtre glissante et journée civile sont câblées. Revoir le défilement à grande police. |
| Graphe FC (toucher) | `HeartRateTrendCard` / `OverviewHRChart` + `HrSeries` (axe temporel, lignes coupées aux trous, lecture datée; un point dans un trou n'est pas sélectionnable) | Partiel : hachures, bande de fin sans donnée et annonce TalkBack de la sélection à faire. **Absents du prototype** : pinch-zoom (`hrZoom`), double-tap reset, couches sommeil/séance/Charge. |
| Titre de la carte FC | `FullDayChartScreen` (`BackHandler`) | Vue simulée vide. |
| FC « Chargement / Aucune donnée / Erreur + Réessayer / Périmé » | Chargement, vide, erreur et bouton Réessayer sont maintenant distincts; « Calibrating » a été retiré pour une absence de FC | L'état périmé et son seuil restent à implémenter/valider. |
| Activité (carte, séances) | `TodayWorkoutsSection`, route `workouts` | — |
| Cellule « pas » | `vital_detail/steps` via `onOpenMetric(key)` | Clé `steps` à valider (`dashboardCardMetricKey`). Cellule kcal non interactive (assumé). |
| Moniteur santé | `onOpenHealth` → `nav.navigate(Destination.Health.route)` | Texte « Repère, pas un diagnostic » (`VitalBands`) à ajouter. |
| Stress | `onOpenStress` → `nav.navigate(Destination.Stress.route)` ; X local → `popBackStack()` | Carte à 2 colonnes → 1 colonne en police > 130 %. |
| Tendances | tab `trends` | Mini-courbes `SparkStatTile` : bloc Accueil à créer. Pas de graphe sous 2 points (état vide montré). |
| Ce soir › Planifier | `sleep_planner` (**route inexistante**) ; besoin : `WindDownStore`/`RestScorer.defaultSleepNeedHours` divergents | Carte, `SleepPlanner`, `SleepNeedProvider` À implémenter. Alarme : texte « commande envoyée » (board §6.4), jamais « armée ». Heure d'affichage 17:00 : À valider — le prototype l'affiche car un programme est actif. |
| Onglets Tendances / Sommeil / Plus | `GlassBottomBar`, `navigateTopLevel` | Barre cachée ou non dans les écrans enfants : inconnu. |
| Sources & provenance (repliable) | Aucun équivalent unique | À créer ; textes de provenance existants : `restHeroSource`, `provenanceBadgeLabel`, `stepsEstimateCaption`. |
| Séance en cours / `IllnessBanner` | `WorkoutInProgressCard` (`onOpenActiveWorkout`) | **Non montrés** : prioritaires au-dessus du bandeau si actifs. Idem « Vos cartes » (`YourCardsSection`) et « Plus de détails ». |

## États montrés

- **Sync** : en cours (pulsante + mot), nuit détectée, aucune nuit, données anciennes, jamais, hors ligne, échec, chargement. « Synchronisée à HH:mm » est toujours séparé de « Nuit … détectée · données jusqu'à HH:mm » ; jamais de coche verte sur `lastSyncAt` seul.
- **Anneaux** : valeur, **zéro réel** (« 0,0 », marqueur de départ, « 0 enregistré »), absent (« — », piste pointillée + cause), calibration (« 3 nuits restantes »), reporté (atténué + date), chargement (squelette).
- **FC** : données, partielle (trous hachurés, « Données jusqu'à »), périmée, vide, jour passé vide, erreur, chargement.
- **Santé / Stress / Activité / Tendances** : valeur, absent, périmé, chargement.
- Chaque état coloré porte un mot (✓ ! ✕) en plus de la couleur ; cibles ≥ 48 px ; `prefers-reduced-motion` respecté.

## Décisions de design

- Anneaux : Récupération colorée selon la valeur (≤33 rouge, 34–66 jaune, ≥67 vert — seuils À valider vs `Palette.recoveryStops`), Effort toujours bleu, échelle 0–21 (hypothèse d'après `EffortScale`, non relue).
- Le bandeau a deux zones : texte cliquable (→ Appareils) et bouton d'action séparé, pour ne pas imbriquer deux contrôles.
- Pas d'insight santé type « récupération maximale » (interprétation non validée).

## Inconnues / non prouvé

- Valeurs, heures, fuseau et noms de sangle sont inventés ; aucune donnée réelle ni asset WHOOP.
- Source exacte de « Données jusqu'à » (`latestHrSampleTs`) et seuil de trou (2 × 300 s) : À valider.
- Nombre de nuits de calibration (N/seed) non affiché faute de valeur prouvée.
- Aucun accusé firmware d'alarme n'est lisible : le prototype dit « commande envoyée, non confirmée ».
- Aperçu visuel contrôlé à 390 px. Le simulateur est replié par défaut et les six fenêtres cardiaques tiennent sur deux lignes. Contrastes, rendu 200 %, interactions complètes et TalkBack non testés ; prototype jamais essayé sur appareil.
