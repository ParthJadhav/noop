# Prototype : Tendances et exploration cardio

Fichier : [`index.html`](index.html) (HTML/CSS/JS natifs, autonome, aucun réseau ni CDN). Ouvrir directement dans un navigateur mobile ou en mode appareil (360–430 px). Toutes les données sont **fictives** (aujourd'hui = mar. 1 déc. 2026, valeurs générées).

Sources : `ANDROID_REDESIGN_BOARD.md` (§2, §4.3, §5, §8), `prototypes/README.md`, `TrendsScreen.kt`, `TrendsExploreScreen.kt`, `FullDayChartScreen.kt`, captures `sleep-trends/20260804_103427` et `20260811_132833` (FC paysage : axe temps, bande de sommeil, repères Charge/Effort, trous) et `20260911_132156` (barres hebdo cliquables par jour).

## Écrans couverts (3)

| Vue (hash) | Écran Android | Rôle |
|---|---|---|
| `#tendances` | `TrendsScreen` (onglet `trends`) | Période, Charge, signaux quotidiens, semaine en revue |
| `#explorer` | `TrendsExploreScreen` (route `explore`) | Un signal au choix, résumé, entrée vers la journée |
| `#journee` | `FullDayChartScreen` (ouvert en ligne depuis Explorer) | Courbe de FC sur axe temps, trous, sélection |

## Parcours cliquables

1. **Tendances** : 7 / 30 / 90 jours → toutes les cartes se recalculent. Toucher ou glisser sur une courbe lit une valeur (barre de lecture fixe au-dessus, flèches ‹ › pour parcourir mesure par mesure, flèches du clavier aussi). Un jour sans mesure annonce « pas de mesure ». Semaine en revue : ‹ › entre semaines. « Explorer un signal » → Explorer.
2. **Explorer** : choix du signal (8, dont deux sans aucune donnée), période, lecture d'une valeur, résumé (moyenne, min, max, dernière, Δ période précédente). « Journée cardio » → Journée. X revient aux Tendances.
3. **Journée** : ‹ › change de jour (14 jours, › désactivé aujourd'hui). Pour aujourd'hui, fenêtres 24 h / 12 h / 6 h / 3 h / 1 h / Jour. Un jour passé = 24 h calendaires, sans fenêtres. Sélection d'une tranche de 5 min : « HH:mm · 74 bpm » ; dans un trou : « Pas de données de 08:26 à 09:35 (1 h 09) ». X revient à Explorer. Échap fait la même chose.
4. **Bandeau « Prototype »** (haut de page, hors maquette) : force l'état Normal / Périmé / Chargement / Vide / Erreur sur les trois vues. Ce contrôle n'existe pas dans l'app.

## Correspondance avec Android

| Contrôle du prototype | Route / action réelle | Statut |
|---|---|---|
| Onglet Tendances (barre du bas) | `trends` (`GlassBottomBar`) | Existant. Les 3 autres onglets affichent un toast : hors périmètre |
| Pills 7/30/90 jours (Tendances) | `var range` → `TrendsRange` (`Week/Month/Quarter`) | Existant, réduit à 3 valeurs (le code a aussi 6M, 1A, TOUT) |
| Courbe Charge / VFC / FC repos / Effort | `ChartCard`, `MetricTrendCard`, `ChartWithAxes`, `resolveMetric` | Existant. **Sélection, trous et axe date proportionnel : à implémenter** (le `LineChart` actuel espace par index et relie les jours manquants) |
| ‹ › Semaine en revue | `WeekNavBar`, `weekOffset`, `minWeekOffset` | Existant |
| « Voir 30/90 jours » dans une carte vide | `range = …` | À implémenter (voir écart 1) |
| « Explorer un signal » | `explore` (`TrendsExploreScreen`) | Route existante, atteinte aujourd'hui depuis Plus |
| Chips de signal (Explorer) | `MetricDropdown` / `builtInMetrics` | Existant en liste déroulante ; chips = proposition |
| Pills période (Explorer) | `ExploreRange` | Existant, réduit à 3 valeurs |
| « Journée cardio » | `showDeepTimeline = true` → `FullDayChartScreen` | Existant (affichage en ligne, `BackHandler`) |
| X (Explorer, Journée) | `nav.popBackStack()` / `onBack` | Conforme au board §3.4 |
| ‹ › jour (Journée) | `dayStartSec ∓ 86_400`, `›` bloqué à aujourd'hui | Existant (clamp `todayStart`) |
| Pills 24 h … Jour | `HrWindow` (`H24…H1`, `TODAY`→« Jour ») | Board §5.2 ; **à implémenter** dans `FullDayChartScreen` (aujourd'hui seulement sur la carte d'Accueil) |
| Sélection d'une tranche | `ChartMarkerPill` / `markerDescription` | **À implémenter** (board §5.2 pt 6) |
| « Ouvrir Appareils » (état périmé) | route `devices` | Existant, toast dans le prototype |
| « Ouvrir les sources de données » (vide) | route `data_sources` | Existant, toast dans le prototype |
| « Réessayer » (erreur) | relance de la lecture (`runCatching`) | À implémenter |

## États montrés

Valeur, vrai zéro (Effort 0,0 le 31 oct., distinct d'une absence), absence (VFC sans mesure depuis 9 jours, SpO₂ et respiration jamais mesurées : cartes **laissées vides**), donnée unique (pas de courbe sous 2 points), chargement (squelette), périmé (démo : données arrêtées il y a 12 jours ; sur la journée : « Pas de données depuis 10:12 » après 2 h), partiel (trous hachurés), vide, erreur avec Réessayer, jour passé sans aucune donnée (27 nov.). Le mot « calibration » n'apparaît nulle part : aucun état de calibration réel n'est connu (board §5.3).

## Décisions

- **Fenêtre jamais élargie en silence.** `resolveMetric` élargit aujourd'hui une fenêtre vide ; le prototype laisse la carte vide, indique la dernière mesure et propose un bouton explicite. Conforme à « tendances sans données laissées vides », mais **à valider** produit.
- **Axe proportionnel au temps** pour les jours (Tendances) comme pour les minutes (Journée) ; courbe interrompue et zone hachurée à chaque trou. Seuil de trou : > 1 jour (quotidien) et > 10 min = 2 × 5 min (FC, À valider, board §5.2).
- **Début et fin de fenêtre sans donnée hachurés aussi** (le board ne cite que la fin). Extension à valider.
- **Barre de lecture fixe + boutons ‹ ›** plutôt qu'une bulle flottante sous le doigt : cible 48 px, lecture TalkBack (`aria-live`), clavier.
- Couleurs de zone : sommeil `restColor`, FC rose, VFC violet, Effort `effortColor`, Charge selon `recoveryColor` (≤ 33 rouge, ≤ 66 jaune, sinon vert, avec le mot Faible / Moyenne / Élevée ; seuils À valider vs `Palette.recoveryStops`). Les teintes `metricRose` / `metricPurple` sont **approchées** : reprendre les hex de `Palette.kt`.
- Inspiration WHOOP : bande de sommeil, repères Charge et Effort en tirets, axe horaire, ‹ date ›, zones hachurées. Pas de logo, texte ni mise en page copiés. « Charge » et « Effort » sont les noms NOOP.
- Effort affiché sur l'échelle 0–21 (une décimale) ; Android le stocke sur 0–100 et suit `UnitPrefs.effortScale`.
- Ordre de Tendances suit le board §4.3 (période, Charge, signaux, semaine en revue) ; le code place aujourd'hui la semaine en revue en premier.

## Écarts avec le code actuel / non couvert

1. Auto-élargissement des fenêtres vides (voir ci-dessus).
2. Périodes 6 mois, 1 an, Tout non prototypées ; `RecoveryHistoryCard` (barres sur un an), export PDF du rapport (`TrendsReportExportSection`), fond « ciel » (`LiquidScreenSky`), animations d'apparition ignorés.
3. `FullDayChartScreen` réel : métriques FC / rMSSD / SpO₂ / température / respiration / mouvement / état de bande, bascule « Owned / All », zoom pincement et glisser sur 3 jours, lecture brute par seconde. Le prototype ne traite que la FC en tranches de 5 min. Le titre actuel « Deep Timeline » est remplacé par « Fréquence cardiaque » (à valider).
4. Les couches de la courbe (bande de sommeil, Charge au réveil, Effort « maintenant ») reprennent le board §5.2 pt 8 ; leurs sources exactes côté repository sont **non vérifiées** ici. Aucune donnée n'est tirée de l'app.
5. Charge/Effort du jour passé : lus dans les agrégats quotidiens ; la cohérence avec les repères horaires n'est pas prouvée.
6. « Données jusqu'à HH:mm » est l'horodatage de la dernière tranche de FC, pas un signal de synchronisation : il ne dit rien de `lastSyncAt` et ne prouve pas qu'une nuit est synchronisée.
7. Mode clair, grande police (200 %), TalkBack réel : non testés. Contrastes `textTertiary` sur carte ≈ 4,7:1 (limite AA, board §2.5), réservés aux axes et légendes.
8. Validation faite : syntaxe du script vérifiée (`node --check`) et aperçu visuel à 390 px. La barre d'onglets reste après le contenu dans l'aperçu pleine page. Interactions complètes, grande police, TalkBack et rendu sur appareil non testés.
