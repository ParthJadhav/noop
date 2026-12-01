# Prototype Santé · Signes vitaux · Détail vital

Fichier : [`index.html`](index.html) (HTML/CSS/JS autonomes, aucun réseau, données **fictives** générées localement). À ouvrir directement dans un navigateur, largeur 360–430 px.

Sources lues : `ANDROID_REDESIGN_BOARD.md` (§3.4, §4.3, §4.3.1, §8), `prototypes/README.md` (contrat), `HealthScreen.kt` (`HealthScreen`, `VitalSignsScreen`, `VitalDetailScreen`, `vitalsFor`, `FitnessAgeSection`, `VitalitySection`, `filterVitalPoints`, `unlockedVitalRanges`), `AppRoot.kt` (routes), `VitalBands.kt`, `FitnessAgeEngine.kt`, `VitalityEngine.kt`, `docs/FITNESS_AGE.md`. Rien n'a été compilé ni testé sur appareil.

## Écrans et parcours

| Vue | Route Android | Existant |
|---|---|---|
| Santé | `health` (`Destination.Health`) | `HealthScreen` |
| Signes vitaux | `vital_signs` (`Destination.VitalSigns`) | `VitalSignsScreen` |
| Détail vital | `vital_detail/{key}` (`Destination.VitalSignsDetail`) | `VitalDetailScreen` |

Parcours : Santé → ligne d'un vital → détail ; Santé → « Voir tous les signes vitaux par jour » → Signes vitaux → tuile → détail ; Santé → « Historique › » (Fitness Age / Vitality) → `vital_detail/fitness_age|vitality`. **X** = `nav.popBackStack()` : revient à l'écran précédent de la pile (sur la racine, un toast rappelle le retour à l'origine). La barre « États de démonstration » permet d'ouvrir une route directement et de basculer les états.

## Boutons → effet Android

| Contrôle | Prototype | Android |
|---|---|---|
| X (barre haute) | dépile | **Existant** : `onClose = { nav.popBackStack() }` pour `VitalDetailScreen`. X sur `health`/`vital_signs` : **À implémenter** (board §3.4) |
| Ligne/tuile d'un vital | ouvre le détail | **Existant** : `onVitalClick = { nav.navigate("vital_detail/$it") }` (clés `resp`, `spo2`, `rhr`, `hrv`, `skin`) |
| « Voir tous les signes vitaux par jour » | ouvre `vital_signs` | Route **existante** (menu), mais **pas de lien depuis `HealthScreen`** : À implémenter |
| Sélecteur Avant-hier / Hier / Aujourd'hui | change le jour | **Existant** : `ThreeDaySelectorBar` (3 jours, état local) |
| Chips S / M / 3M / 6M / 1A / TOUT | filtre la période | **Existant** : `VitalDetailRange`, chips verrouillées selon `unlockedVitalRanges` (S toujours ; M si > 7 j ; 3M > 30 ; 6M > 90 ; 1A > 180 ; TOUT toujours), repli `coercedVitalRange`. Libellé `W`→`S` : traduction |
| Toucher/glisser/flèches sur la courbe | lecture d'un point | **Existant** : `LineChart(selectionEnabled = true)`. Clavier : À implémenter (accessibilité) |
| « Comment est-ce calculé ? » | déplie la checklist | **Existant** : « How accurate is this? » + `FitnessReadinessCard` |
| « Historique › » Fitness Age / Vitality | `vital_detail/fitness_age`, `/vitality` | Clés **existantes** (`SERIES_BACKED_VITAL_KEYS`) ; le bouton explicite est À implémenter (aujourd'hui via cartes Accueil) |
| « Ouvrir le profil » (tour de taille) | toast | Destination profil/paramètres : À implémenter (board §4.3.1) |
| Sync, Stress, Carnet de labo, Dossier fusionné, Sources de données | toast avec la route | `devices` (À implémenter : remplace `SyncStatusSection`, board §4.3), `stress`, `lab_book` et `fused_record` (**Existant** : `onOpenLabBook`/`onOpenFusedRecord`), `data_sources` |

## États montrés (menu démo)

- **Historique** : complet (import + strap) / court 9 j (calibration : plages typiques, périodes verrouillées, Fitness Age « 3/4 jours », Vitality « 2/3 facteurs ») / aucune donnée.
- **Fraîcheur** : à jour / périmé (dernières valeurs il y a 3 j, « périmé » sur les lignes, jour vide dans `vital_signs`).
- **Valeurs** : dans les repères / hors repères (VFC, SpO₂, température cutanée).
- **VO₂max** : estimé NOOP / importé / absent (tour de taille manquant).
- Chargement (squelette) à l'ouverture d'un détail série ; courbe interrompue sur les trous ; moins de 2 points = message, pas de courbe.

## Décisions de design

1. **Hors plage non diagnostique** : résumé « Hors de vos repères habituels · n sur N » en ambre, avec icône triangle et mots (jamais la couleur seule), « Repère statistique, pas un diagnostic », renvoi vers un professionnel de santé en cas de doute. Pas de « normal/anormal », pas de coche verte.
2. **Base de comparaison toujours dite** : « votre plage » (≥ 14 nuits valides) vs « plage typique » (`VitalBands.Basis`). SpO₂ reste en plage typique seule (pas de `MetricCfg`). La plage s'affiche en bande sur la courbe avec ses bornes.
3. **Fitness Age estimée NOOP** : « Estimée NOOP », « Modèle Nes/HUNT non-exercice, 7 jours », marge ± 5 ans visible (échelle + ruban sur la courbe, pas de décimale), jamais « âge de santé/biologique ». Absent = prérequis (« 3/4 jours »), pas calibration.
4. **Vitality** : « estimation NOOP, non clinique », n facteurs sur 7 j, « non équivalente au WHOOP Age ». L'« âge Vitality estimé » reprend `Body Age` du code ; son libellé FR est **À valider**.
5. **VO₂max** : toujours badgé (« Estimé NOOP » / « Importé · Apple Santé »), jamais fusionné dans une courbe. Sans tour de taille : message + [Ouvrir le profil].
6. **Sources importées vs strap** : puce par mesure, courbes en deux couleurs (strap / importé WHOOP CSV) avec légende. Température cutanée = écart ±, jamais présentée comme température absolue (`isAbsoluteSkinTemp`).
7. **Synchro** : la ligne indique la date des dernières valeurs et précise que ce n'est pas une preuve de synchronisation ; le détail renvoie à `devices`.

## À implémenter / à valider (absent du code actuel)

- **Provenance par mesure** : `Vital` n'a pas de champ source. Strap vs import par point demande d'exposer la source des lignes `DailyMetric` (À implémenter). Texte « WHOOP CSV » = exemple.
- **VO₂max importé/mesuré** : seul `vo2max_est` (estimé) est lu aujourd'hui ; la variante « Importé » est **À valider**.
- **Vitality / Fitness Age absents** : `VitalitySection` n'affiche rien sans valeur ; l'état « n/3 facteurs » est À implémenter. Fitness Age a déjà sa checklist.
- **Santé** : liste « moniteur » avec résumé n/N remplace les tuiles 2 colonnes actuelles ; `SyncStatusSection` et la FC en direct (`HeartRateSection`) ne sont pas repris (board §4.3 : sync déplacée, FC 24 h sur Accueil). Le bloc Cycle/Horloge corporelle/Illness (`SkinTempSuiteSection`) est hors prototype, inchangé.
- **Détail** : cartes plage/sources, bande de plage sur la courbe, callout hors plage, légende source = À implémenter (existant : valeur, chips, courbe, min/moy/max).
- Les repères du prototype approximent `VitalBands` (moyenne ± 2σ sur 60 nuits, ≥ 14 valides) au lieu de l'EWMA winsorisée ; teintes `--cyan/--rose/--purple` approximent `Palette.metric*` (hex non lus). Seul le thème sombre est montré. Barre d'onglets, grande police et TalkBack non testés (cibles ≥ 48 px et `aria-*` fournis). Contributeurs : durée de sommeil fictive.
