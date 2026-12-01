# Prototype — Séances, détail de séance, séance en direct

Fichier : [`index.html`](index.html) — HTML/CSS/JS pur, autonome, sans CDN ni réseau. Ouvrir directement dans un navigateur, viewport 360–430 px.

Toutes les données sont **fictives** (horloge figée au 1 déc. 2026, 19:05). Le flux de FC du mode direct est généré localement et n'a aucune valeur de mesure. **Aucune position GPS n'est simulée** : distance, allure et tracé restent « — ».

Sources lues : `ANDROID_REDESIGN_BOARD.md` (§4.4, §7), `prototypes/README.md` (contrat), `WorkoutsScreen.kt`, `WorkoutStart.kt`, `LiveWorkoutScreen.kt`, `AppViewModel.kt` (`ActiveWorkout`, `startWorkout`, `endWorkout`, CRUD séances), `HrZones.kt`, `PRODUCT.md`, README des captures WHOOP (aucune capture d'activité : **[RÉF MANQUANTE]**, conception depuis le code).

## Écrans (3 vues)

1. **Séances** (`workouts`) : en-tête, démarrage, période + filtres, bilan, liste, par sport, zones agrégées.
2. **Détail de séance** (`WorkoutDetailSheet`, feuille haute avec ✕) : effort, métriques, courbe FC avec trous, zones, tableau « Source et fiabilité ».
3. **Séance en direct** (`LiveWorkoutScreen`, plein écran) : FC, zone, effort en cours, moy/max, GPS, fin avec confirmation.

Panneau « SIMULATION » (haut de page, hors app) : état de l'écran (historique / chargement / aucune séance / sans sangle), Retour système, réinitialisation. Dans le live : signal FC perdu/OK et vitesse ×1/×30/×120.

## Décisions de design

- **Trois efforts distincts**, nommés différemment partout : *Effort moyen des séances* (bilan, moyenne des séances de la période qui ont un effort ; les autres sont ignorées, pas comptées à 0), *Effort de cette séance* (détail, figé), *Effort de cette séance, en cours* (live, avec « pas l'effort du jour »). La feuille « Quelle différence ? » les explique. Le code actuel intitule le héros « Typical effort » ; le libellé proposé est **À valider**.
- **Liste avant analyses** : la liste « Toutes les séances » passe juste après le bilan (le board la place en 7ᵉ). Écart **À valider**.
- **Ligne scannable** : sport, horaire, badge de source, durée à droite, pastille effort ; « Sans effort » (pointillé) ≠ effort 0 ; « Aucun détail fourni » si rien ; « FC incomplète » si trous. Hauteur ≥ 72 px, cibles ≥ 44–48 px.
- **Trous** : zones hachurées + libellé « Aucune mesure reçue », minutes manquantes comptées, jamais interpolées ni comptées dans les zones dérivées. Lecture par toucher/clavier sur la courbe.
- **Provenance** (tableau détail) : Mesurée / Importée / Saisie / Capturé NOOP / Dérivée approx. / Partielle / Absente — texte + couleur, jamais couleur seule.
- **Fin de séance adaptée** : < 2 mesures FC → « Abandonner la séance » (rien n'est enregistré, comme `endWorkout`) ; sinon « Terminer et enregistrer » avec rappel des trous si le signal est perdu. Back/Réduire ne termine jamais.
- Couleurs : tokens du board (`#121518`, `#25292C`, accent `#60A0E0`, effort `#4090E0`…). Zones : Z1 `#4A90E2` et Z5 `#E0662F` viennent du board ; Z2–Z4 sont des intermédiaires **choisis ici** (à valider vs `Palette.zone2..4`).
- FC max fictive 190 ; bornes de zones 50/60/70/80/90/100 % comme `HrZones.zoneEdges`.

## Parcours cliquables

- Liste : plages 7J/30J/90J/1A/Tout (élargissement automatique si trop peu, légende en orange), filtre sport, filtre source, recherche, effacer, « Afficher N de plus », « Par sport » (toucher = filtrer).
- Ligne → détail ; ‹ › navigue entre séances ; ⋯ → actions ; ✕/Retour système ferme.
- Sélectionner → cocher (manuelles/détectées seulement, importées verrouillées) → Fusionner (nom demandé si toutes « détectées ») / Supprimer, avec confirmation.
- + Ajouter / Modifier / Dupliquer : formulaire avec validations du code.
- Démarrer → choix du sport, GPS (demande de permission simulée, refus = démarrage sans GPS) → live → Réduire → bannière « séance en cours » (Ouvrir / Terminer) → Terminer → confirmation → séance enregistrée (toast « Voir »).
- Boutons de navigation vers d'autres écrans (Retour, Appareils, Sources de données) affichent un message indiquant la route visée.

## Correspondance actions → Android

| Action prototype | Android existant | Remarque |
|---|---|---|
| Retour ‹ | `popBackStack()` (route `workouts`) | board §7.2 |
| + Ajouter / vide « Ajouter une séance » | `ManualWorkoutDialog` → `vm.saveManualWorkout(row, replacing)` | validations : sport requis, durée > 0 et ≤ 24 h, FC 25–250, kcal 0–20 000 |
| Plages 7J…Tout | `RangeBar`, `WorkoutRange`, `effectiveRange`, `defaultRange` | ancrage sur la dernière séance |
| Filtres sport / source / recherche / Effacer | `FilterBar`, `WorkoutFilter`, `WorkoutSource` | |
| Bilan, tuiles | `EffortHero`, `SummarySection`, `HeroStat` | libellé « effort moyen » : voir décisions |
| Par sport | `BreakdownSection`, `SportCard` | le toucher-pour-filtrer est nouveau |
| Zones agrégées | `ZonesSection`, `zoneSummary` | import seulement, comme le code |
| Afficher N de plus | `SESSIONS_PAGE_SIZE` (50 dans le code, 8 ici pour la démo) | |
| Ligne → détail | `SessionRow` → `WorkoutDetailSheet` | |
| Courbe / zones | `vm.workoutHrBuckets`, `vm.workoutZoneMinutes`, `parseZonePercents` | l'import prime sur le dérivé |
| ⋯ Re-labelliser | `vm.relabelDetected(row, sport)` | détectées |
| ⋯ Ignorer | `vm.dismissDetected(row)` | snackbar Annuler = **À implémenter** |
| ⋯ Modifier | `ManualWorkoutDialog(editing=row)` | |
| ⋯ Supprimer (+ confirmation) | `vm.deleteWorkout(row)` | confirmation = **À implémenter** (board §7.3) |
| Dupliquer en manuelle | `RowActionsMenu` : `onEdit(row.copy(source="manual"…))` | |
| Sélectionner / Fusionner | `SelectionToolbar`, `WorkoutMerge.canMerge/resolvedSport`, `MergeSportDialog`, `vm.mergeWorkouts(rows, sport)` | confirmation de fusion = **À implémenter** |
| Supprimer la sélection | `vm.bulkDeleteWorkouts(rows)` | confirmation = **À implémenter** |
| Démarrer une séance | `WorkoutStartSection` → `StartWorkoutSheet(vm)` → `vm.startWorkout(sport, gpsEnabled)` | affiché seulement si `live.bonded` |
| Permission GPS | `rememberRequestLocation` (ACCESS_FINE_LOCATION) | refus = sans route (#101) |
| Live : Ouvrir / Réduire | `LiveWorkoutScreen(vm, onClose)` ; `vm.openActiveWorkout()` + route `live` depuis Accueil | fermer n'arrête pas l'enregistrement |
| Terminer | `vm.endWorkout()` | <2 mesures et <2 points GPS = abandon silencieux ; **la confirmation est nouvelle** |
| Sans sangle → Appareils | route `devices` | aujourd'hui rien n'est affiché sans sangle : **À valider** |
| Vide → Sources de données | route `data_sources` | |

## Ce qui manque ou est à valider

- **Aucune capture WHOOP** de liste d'activités ni de détail : toute la composition vient du code.
- `ConfirmDestructiveDialog` (suppression, fusion, fin de séance) n'existe pas ; `endWorkout()` est appelé sans confirmation aujourd'hui.
- Annuler après « Ignorer » : proposé ici, pas dans le code.
- Échelle d'effort WHOOP 0–21 (`EffortScale`) non montrée : le prototype est en 0–100.
- Non simulés : capteurs standard (`SensorRow`, RSC/CSC/CPS), écran toujours allumé (`workoutKeepScreenOn`), vibration de la sangle au démarrage/fin, écriture Health Connect, note post-enregistrement (`computeActivityCosts`), restauration d'une séance après arrêt du processus (`ActiveWorkoutStore`), sélecteur de sports complet (≈ 25 dans `WorkoutSport.all`, 10 ici).
- Calories et distance d'une séance live : le code ne montre pas de valeur, le prototype affiche « — ». Distance/allure GPS : à brancher sur `GpsSession` ; non vérifiés ici.
- Effort après fusion : le code le recalcule (`rescoreAfterEdit`) ; le prototype le laisse vide et l'indique.
- Taille de police > 130 % : cartes empilées prévues par le board, non testées ici.
- Aucun test sur appareil ni build Android ; vérification limitée à un smoke test navigateur.
