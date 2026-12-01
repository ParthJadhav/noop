# Prototype Sommeil (Android)

Fichier : [`index.html`](index.html), autonome (HTML/CSS/JS natifs, aucun réseau, CDN ni dépendance). À ouvrir directement dans un navigateur, viewport 360–430 px. Toutes les données sont fictives et rien n'est persisté : recharger la page remet tout à zéro.

Sources lues : `ANDROID_REDESIGN_BOARD.md` (§2, §4.2, §4.2.1), `prototypes/README.md` (contrat), `SleepScreen.kt`, captures WHOOP `sleep/20260911_132139` et `…132142` (hiérarchie : score en anneau, sous-métriques, barres de stades avec plage habituelle, bouton « Modifier »). Il n'y a pas de dossier `docs/audits` dans le dépôt : aucun audit sommeil séparé n'a pu être lu. Rien n'est copié de WHOOP (ni logo, ni libellés, ni algorithme).

## Écrans et parcours

| Vue | Contenu | Entrées / sorties |
|---|---|---|
| 1. Sommeil (principal) | Fraîcheur (synchro sangle, fuseau appareil), navigation de nuit, héros (indice + **au lit vs dormi**), horaires, aperçu des stades, 6 tuiles métriques, tendance 14 nuits, « Ce soir », repères de sommeil | Aperçu des stades → vue 2 ; tuile → vue 3 |
| 2. Détail de nuit | Au lit / dormi / éveillé / efficacité, horaires + provenance, hypnogramme approximatif (survol/toucher), mouvement, stades vs habituel, siestes, suppression | ‹ retour → vue 1 |
| 3. Détail métrique | Sélecteur de métrique, valeur de la nuit choisie, courbe 7/14 j (toucher pour changer de nuit), min/moy/max, méthode, lien vers la nuit | ‹ retour → vue 1 ; « Voir la nuit » → vue 2 |

Retour : bouton ‹ ou touche Échap (équivalent du Back système, board §3.4).

## Contrôles et équivalent Android

| Contrôle | Effet dans le prototype | Équivalent / destination Android |
|---|---|---|
| ‹ › (nuit précédente/suivante) | `nightOffset` ±1, bornes désactivées | `NightNavHeader`, `nightOffset` (offset indexé par jour, `navDays`) |
| Bouton date + calendrier | Feuille avec calendrier mensuel ; jours hors historique désactivés ; jours sans donnée sélectionnables (état vide) | `DatePickerDialog` → `onPickNightDate` (ne fait rien si le jour n'a pas de nuit ; ici le vide est montré, choix de design à valider) |
| Bandeau de jours | Sélection directe, point plein = nuit, point creux = aucune donnée | Nouveau (À implémenter) ; mêmes données que `navDays` |
| Tendance 14 nuits | Barre = au lit (gris) + dormi (bleu) ; toucher = sélection | Remplace/complète `DurationTrend` |
| Modifier (horaires) | Feuille avec deux `<input type=time>`, aperçu, **Enregistrer simulé** | `NightNavHeader` : choix bed/wake (`TimePickerDialog`) → `onUpdateTimes` → `SleepEditGuard.clampedEditWindow`, `SleepWindowReclip.reclip`, `vm.updateSleepSessionTimes` |
| Garde-fous d'édition | Réveil dans le futur ou fenêtre inversée refusés (toast) ; coucher ≥ réveil = veille (correction minuit) ; fenêtre ne recouvrant pas la nuit détectée → confirmation | Même logique que le code (#940). La plage ajoutée « sans données de stade » est une **hypothèse** du prototype (`reclip` ne fait que rogner) |
| Tuiles métriques | Ouvrent la vue 3 | `MetricGrid` → `SleepMetricDetailSheetContent` (ModalBottomSheet aujourd'hui, écran enfant proposé) |
| Sélecteur 7 j / 14 j | Filtre la fenêtre | Android : W/M/3M/6M/1Y/ALL ; seules 14 nuits fictives existent ici |
| Hypnogramme | Toucher/glisser : heure + stade, marqué « approximatif » | `HypnogramWithAxis`, `parsePersistedSegments` (`stagesJSON`) |
| Supprimer cette nuit | Confirmation, retour vue 1, bandeau **Annuler** 7 s | `onDeleteSession` → `vm.deleteSleepSession` + `SleepUndoBanner` / `vm.undoDeleteSleepSession` |
| Planifier ce soir | Toast : renvoie au prototype `sleep-planner` (non interactif ici) | Route `sleep_planner` (À implémenter, board §6) |
| Je vais dormir / Je suis réveillé | Toast de consignation, nuit inchangée | `SleepMarkCard` → `SleepMark.now`, `upsertMetricSeries`, `ble.externalLog` |
| Onglets du bas | Sommeil actif ; les autres affichent un toast « hors périmètre » | `GlassBottomBar` (today / trends / sleep / more) |
| Puce « Démo » | États Données, Chargement, Vide, Calibration, Périmé, Erreur ; **Réessayer** simule une relecture ; « Réinitialiser » restaure les données | Hors produit |
| Sieste : modifier/supprimer | **Non interactif** (lecture seule, noté à l'écran) | `NapsCard` / `NapRow` |
| « Pourquoi cette nuit ? » | Déplie un texte d'exemple | `MainSleepFooter`, `mainSleepReasonText` (texte réel dérivé de `SleepStageTotals.mainNightSelection`) |

## États montrés

Valeur, absence (jours 3 et 9 : vides, jamais « 0 »), chargement, calibration, périmé, erreur, import (nuit 11 : minutes seulement, pas d'hypnogramme), nuit modifiée à la main, sieste, nuit enregistrée avec un autre fuseau (nuit 6).

## Temps et provenance

- **Au lit** = fenêtre détectée (ou éditée) ; **dormi** = léger + profond + REM ; la différence (éveillé, plus « sans données » si fenêtre étendue) est toujours montrée.
- Stades : badge « Approximatif », libellé « calculé sur ce téléphone ». Import : badge « Importé · fichier d'export ».
- Heure appareil : les heures sont affichées dans le fuseau courant de l'appareil (ici Europe/Paris UTC+1, fictif) avec la ligne « détecté par NOOP » / « modifié à la main » (board §4.2.1). La synchro sangle (07:41, fictive) est présentée comme indicative : elle ne prouve pas qu'une nuit est complète.

## Décisions et inconnues

- L'indice sommeil est une formule d'exemple (heures vs besoin, efficacité, part réparatrice), **pas** le score Rest Android. Besoin fixé à 8 h (fictif). Mots d'état d'après `sleepScoreWord` (Faible/Correct/Bon/Optimal), libellés FR à valider. Les données fictives donnent des indices plutôt élevés (83–98) : à varier si on veut montrer des nuits faibles.
- Régularité : écart-type du coucher sur 7 nuits (≥ 3), même formule que le détail Android (sd/90 min). Dette : `max(0, besoin − dormi)` ; le registre 14 nuits (`SleepDebtLedgerCard`) n'est pas reproduit.
- Imports : le board propose « pas de détail des stades » ; le code actuel reconstruit une architecture plausible. Le prototype suit le board (à valider).
- Mouvement (`MotionStrip`) : valeurs aléatoires fictives.
- Non reproduits : planificateur, alarme sangle, journal du matin (feuille « Good morning »), ajout de sieste, `SleepDebtLedgerCard`, `StagesVsTypical` détaillé en cartes distinctes, `HoursVsNeededCard`, `SleepConsistencyCard`, fond « ciel liquide ».
- Non testé sur appareil ni dans Compose ; seul un test de fumée du script (tous états/vues, édition simulée) a été exécuté sous Node.
