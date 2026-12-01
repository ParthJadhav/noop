# Prototype : Comparer · Vue couplée · Centre de tests

`index.html` : HTML/CSS/JS autonome (aucun CDN, réseau, police ou framework), mobile 360–430 px, FR, identité NOOP (jetons du board §3). Toutes les données sont **fictives**, générées localement (PRNG déterministe) ; aucune action n'est exécutée. Les nombres affichés (min–max, r, n) sont **calculés par le script** à partir de ces séries d'exemple, pas saisis à la main.

Sources lues : `docs/design/ANDROID_REDESIGN_BOARD.md`, `docs/design/prototypes/README.md` (contrat), `PRODUCT.md`, `CompareScreen.kt`, `CoupledScreen.kt`, `TestCentreScreen.kt`, `AppRoot.kt`, `testcentre/*`.

## Routes réelles (`AppRoot.kt`)

| Écran | Route | Composable | Accès |
|---|---|---|---|
| Comparer | `compare` | `CompareScreen(vm)` | Menu « Comprendre » (board §196) |
| Vue couplée | `coupled_view` | `CoupledScreen(vm, onOpenSleep)` | Destination existante ; `onOpenSleep` → `sleep` (navigateTopLevel) |
| Centre de tests | `test_centre` | `TestCentreScreen(vm)` | `SettingsScreen(onOpenTestCentre)` → `nav.navigate("test_centre")` |

Les onglets du prototype sont un artifice de maquette, pas une barre de navigation NOOP.

## Comparer : ce qui existe

| Contrôle du prototype | Réel dans le code |
|---|---|
| Période 7 j / 30 j / 3 mois / 6 mois / 1 an / Tout | `CompareRange` W/M/3M/6M/1Y/ALL (défaut 1 an). Fenêtre **relative au dernier point de chaque série**, pas à aujourd'hui. |
| Chips + « Ajouter une métrique » (2–4, « Max 4 ») | `selected` (max 4, min 2) ; sélection par défaut `recovery`, `sleep_performance`, `weight`. |
| Légende : source, unité, min–max | `Legend` affiche titre + min–max formatés (kg/lb, °C/°F selon `UnitPrefs`). |
| Superposition min–max normalisée | `OverlayChart`, chaque série mise à l'échelle 0–1 sur sa fenêtre ; plat → ligne médiane. |
| Paires : r signé, force, n jours, phrase | `CorrelationEngine.pearson` (null si n < 3 ou variance nulle), `strengthWord`, `insightSentence`. |
| Vide < 2 métriques / aucune donnée | `EmptyNote` / carte « besoin d'au moins deux métriques avec historique » → `data_sources`. |

**Ajouts du prototype, non vérifiés dans le code** (à valider) : libellés FR, étiquettes « Périmé », « Peu de relevés », « Estimé », lecture au toucher du graphique, phrase « association, pas une cause », ligne de provenance `source:clé` et son rendu (le code ne tient que `source` + `key`), repère de saturation « Vide » dans le sélecteur. Les noms FR de métriques (« Charge », « Rest », « Effort ») suivent le board.

**Limites / non disponible** : pas de comparaison de deux périodes côte à côte (carte pointillée « Non disponible ») ; la provenance fine par jour (importé vs capté vs calculé) n'est pas exposée, seuls la source du catalogue et l'étiquette « estimé » (`steps_est`, source calculée NOOP) le sont. Le mécanisme d'« élargissement automatique » du code ne se déclenche en pratique que si la fenêtre est vide, ce qui n'arrive pas pour une série non vide (fenêtre relative) ; le prototype montre donc un poids à 1 point en « 7 j » → « pas assez de jours communs ». Poids et humeur : peu de relevés fictifs, volontairement.

## Vue couplée : ce qui est exposé

Données réellement lues : Charge `%` (jour ou reportée), mot de préparation `ReadinessEngine` (5 niveaux ; **mots FR non vérifiés**), Effort stocké 0–100 converti en 0–21 (× 21/100, `UnitFormatter.effortValue`), plage « Optimal » (**table fixe** : ≥ 67 → 14–18 ; 34–66 → 10–14 ; < 34 → 4–10), calories actives estimées, séances, performance du sommeil (importée sinon `RestScorer.restFromDaily`), dormi/besoin (besoin importé sinon plancher 7 h 30), plage coucher–lever < 36 h, calibration « n sur 4 nuits » (`Baselines.minNightsSeed`).

**Liens** : le seul « lien » exposé est la table récupération → plage d'effort, présentée comme règle d'affichage (ni corrélation, ni calcul sur l'historique, ni causalité, non réinjectée dans un score). **Aucun calcul sommeil ↔ récupération ↔ effort n'existe sur cet écran** : le prototype le dit (« Non calculé ici ») et renvoie vers Comparer, où Charge et Rest sont déjà présélectionnés (Effort s'ajoute à la main). Aucune flèche causale ni verdict n'est affiché. États simulés : jour scoré, score reporté, calibration, aucune donnée.

Actions : toucher la Charge → `ChargeBreakdownSheet` (non reproduite : valeurs non inventées) ; toucher Sommeil → route `sleep` ; « Ouvrir Comparer » → route `compare` (le **bouton est une proposition** ; l'écran réel n'a pas ce lien).

## Centre de tests : actions réelles et confirmations

Séparation : bandeau « Zone développeur », fil d'Ariane Réglages › Avancé, étiquette « Dév. », pas d'entrée dans le parcours quotidien (board §196 le range dans Réglages & aide).

| Action du prototype | Réel dans `TestCentreScreen.kt` | Confirmation |
|---|---|---|
| 9 modes (Sommeil, Connexion, Séances/GPS, Affichage, Import, Pas, Batterie, Charge, VFC) | `TestCentreLayout.visibleModes`, `TestCentre.activate/deactivate` ; statut `Off` / `On` / « Capturing K of N nights/days » (K = jours réellement capturés) | Aucune aujourd'hui. **Proposée** pour Affichage (lance le moniteur de frames). |
| Signaler (par mode / général) | `buildPending` → `ReportReviewDialog` (relecture obligatoire, alerte si mode désactivé) → `TestReportFlow.run` | **Existante** (revue avant partage). |
| Partager le journal de la sangle | `LogExport.shareStrapLog(exportLogText())` | Aucune aujourd'hui (feuille de partage Android) ; **proposée** (ici). |
| Recalibrer la base de Charge | `AlertDialog` puis `Baselines.recalibrateRecoveryBaselines` + `vm.syncNow()` | **Existante** (~4 nuits de recalibrage). |
| Résumé d'environnement | Même appel que le partage du journal (le journal contient l'en-tête `AndroidDiagnostics`) | Voir ci-dessus ; incohérence de libellé signalée dans l'écran. |
| Export quotidien auto + heure | `DebugExportSettings` + `DebugExportScheduler` (WorkManager, Doze) | Aucune ; **proposée** à l'activation. |
| Staging V2, VFC continue | `PuffinExperiment.experimentalSleepV2`, `vm.setContinuousHrv` | Aucune ; **proposée**. |
| 5/MG : sondes, R22, diffusion FC, enregistrement trames | `PuffinExperiment` (visibles si `is5MG`) ; commutateur « Simuler 5/MG » du prototype | Aucune ; **proposée** (commandes vers la sangle, fichiers, diffusion). |

Toutes les confirmations « proposées » sont **À implémenter** ; valider un dialogue n'exécute rien, il ajoute une ligne « SIMULÉ » au journal du prototype.

## États montrés

Valeur, absence (« Aucune donnée », « Vide »), périmé, peu de relevés, estimé, calibration (n/4), reporté, désactivé/activé, erreur de calcul (r indéterminé). Non montrés : état de chargement et erreur réseau (sans objet : tout est local).

## Inconnues

Mots FR de préparation ; textes des blurbs des modes (paraphrasés sauf Sommeil) ; rendu exact de la feuille Charge ; vérification sur appareil et accessibilité TalkBack (non testés). Rendu vérifié uniquement par un test de fumée Chrome headless (navigation, dialogues, aucune erreur JS).
