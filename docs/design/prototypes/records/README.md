# Prototype — Carnet de labo · Dossier fusionné · Automatisations

Fichier unique : [`index.html`](index.html) (HTML/CSS/JS natifs, aucun réseau, CDN ni stockage). Mobile 320–430 px, graphite NOOP, FR. **Simulation** : tout est en mémoire, rien n'est écrit ; « Réinitialiser » (bandeau du haut) remet l'état de départ. Les 3 onglets du bas sont un **sélecteur de prototype**, pas la navigation réelle (les écrans réels sont des enfants ouverts depuis Plus avec un X en haut à gauche, board §3.4).

Sources lues : `docs/design/ANDROID_REDESIGN_BOARD.md`, `docs/design/prototypes/README.md` (contrat), `LabBookScreen.kt`, `MarkerEditorScreen.kt`, `MarkerCatalog.kt`, `FusedRecordScreen.kt`, `FusionTypes.kt`, `MetricArbitrationPolicy.kt`, `AutomationsScreen.kt`, `AppViewModel.kt`, `AppRoot.kt`, `AndroidManifest.xml`. Rien n'a été lancé sur appareil ni compilé.

## Écrans et parcours cliquables

### 1. Carnet de labo — route `lab_book` (`LabBookScreen`)
- **＋ Ajouter un relevé** → éditeur (feuille). Marqueur : recherche dans un sous-ensemble du catalogue, ou « ＋ marqueur perso » (nom + unité). Valeur, unité (bascule mmol/L ↔ mg/dL avec conversion affichée), date, note, plage de *votre* rapport. Tension = paire systolique/diastolique. Enregistrer → ajoute en mémoire.
- **Validations** : marqueur, valeur numérique > 0 (virgule ou point), diastolique < systolique, date requise et pas dans le futur, nom/unité du marqueur perso. Erreur affichée sous le champ après interaction ; « Enregistrer » refuse et met le focus visuel sur l'erreur. Clavier : `inputmode="decimal"`, `enterkeyhint`, `type="date"` avec `max`.
- **Liste** par catégorie → ligne tappable → feuille de détail : courbe, phrase descriptive, plage du rapport, comparaison avec un signal (exemple fictif, seuil de 4 relevés), historique, 🗑 → **confirmation** avant suppression.
- **Importer un CSV** : simule le sélecteur de fichiers, ajoute 2 relevés « Import CSV » et un message de synthèse.
- **ⓘ / « Lire la note complète »** : feuille non clinique.
- **Distinction capteurs** : tout ce qui est saisi porte un badge **pointillé** « Saisie manuelle / Import CSV » et une courbe en pointillés ; les signaux de la sangle (comparaison) portent un badge **trait plein** « Signal capteur ». Le texte rappelle que le Carnet ne mesure ni ne juge.

### 2. Dossier fusionné — route `fused_record` (`FusedRecordScreen`)
- Lignes : valeur retenue + badge « de {source} » + raison de confiance + état d'accord (concorde / diffère légèrement / **sources divergentes**).
- Les conflits ne sont jamais masqués : bandeau « N conflits » en tête (jamais moyennés), pastille ⚠ sur chaque ligne, filtres Tout / Écarts / Conflits, et feuille « Comparer les sources » listant **toutes** les sources (valeur, raison, fraîcheur, périmé) avec « Utilisé » sur celle choisie.
- Cas montrés : conflit (FC de repos, pas), écart mineur (sommeil, source périmée), accord (VFC, kcal), source unique (température), absent (SpO₂ : « — », pas 0).
- Interrupteur « Une seule source » : reproduit la dégradation réelle (`contributingSourceCount ≤ 1`, plus de provenance). Contrôle de simulation uniquement.

### 3. Automatisations — route `automations` (`AutomationsScreen`)
Uniquement les actions **réelles et persistées** du code, chacune avec Déclencheur / Conditions / Action / Statut : double-tap (+ Tester l'action), coaching zone FC (+ vibration de récupération), rappel d'inactivité (seuil, relance, force, seulement porté, heures actives), détection de siestes (+ file Garder/Ignorer), alerte précoce de maladie, alertes batterie. Ligne « Alarme de la sangle » → `smart_alarm`.
- Panneau « Simuler l'environnement » (sangle connectée, notifications principales) pour voir les statuts « Bloqué / En attente / Actif ». **Absent de l'app.**
- **Exclus volontairement** : « nudge de stress au repos » et « verrouiller à retrait de la sangle », qui sont des `remember { mutableStateOf(false) }` non persistés et sans moteur dans `AutomationsScreen.kt`.

## Correspondance boutons → routes / actions Android

| Contrôle du prototype | Route / action réelle |
|---|---|
| X (haut gauche) | `nav.popBackStack()` (board §3.4) ; simulé par un toast |
| Ajouter un relevé / Enregistrer | `MarkerEditorScreen` → `vm.repo.upsertLabMarkers(drafts)` (source `"manual"`, deviceId `"my-whoop"`, 2 lignes pour la tension) |
| Importer un CSV | `LabMarkerCsvImport.importCsv` via `OpenDocument("*/*")` ; message `ImportSummary` |
| Ligne marqueur / feuille détail | `MarkerDetailSheet`, `vm.repo.metricSeries(LAB_BOOK_SOURCE_ID…)`, `resolvedSeries` |
| 🗑 supprimer | `vm.repo.deleteLabMarker(id)` — **le code supprime sans confirmation**, la confirmation est une proposition |
| Comparer / Terminé (fusion) | `ConflictCompareDialog` ; données : `viewModel.fusedRecordForToday()` → `FusionDayAdapter.buildFor` |
| Double-tap : sélecteur / Tester | `viewModel.setDoubleTapAction` / `testDoubleTapAction` |
| Zone FC, récupération | `setZoneCoaching`, `setZoneCoachRecovery` |
| Inactivité (toggles, pas, heures) | `InactivityPrefs.*` ; « seulement porté » = `NotifPrefs.WORN` ; dépendance `NotifPrefs.MASTER` |
| Siestes : activer / Garder / Ignorer | `setNapDetectionEnabled`, `acceptDetectedNap`, `dismissDetectedNap` |
| Maladie / Batterie | `setIllnessWatchEnabled`, `setBatteryAlertsEnabled` |
| « Ouvrir ›» notifications ; Alarme de la sangle | routes `notifications`, `smart_alarm` (enfants, board §3.2) |

## Permissions
Les écrans ne demandent **aucune** permission propre. Le CSV passe par le sélecteur de fichiers système (pas de permission de stockage). Les automatisations de sangle supposent `BLUETOOTH_CONNECT` déjà accordée ; l'inactivité/batterie/maladie supposent `POST_NOTIFICATIONS`. Le Dossier fusionné lit la base locale ; les sources Health Connect dépendent des permissions `health.READ_*` déjà déclarées.

## Décisions de design
- Pas de couleur seule : chaque état a un mot (« Bloqué », « Utilisé », « périmé »).
- Cibles ≥ 48 px, focus visible, libellés ARIA, `prefers-reduced-motion`.
- Aucune plage « normale » NOOP ; la plage affichée est celle que l'utilisateur a recopiée. Corrélation = « association, pas cause ».
- Statut d'automatisation = réglage + prérequis, jamais « s'est déclenché ».
- Les chiffres sont **fictifs** ; la corrélation « r = −0,42 » est un exemple, pas un calcul.

## Inconnues / à valider
1. **Source du relevé** : l'éditeur écrit `source = "manual"` sans la montrer ; l'affichage « Saisie manuelle / Import CSV » dans la liste est une proposition. La valeur exacte écrite par `LabMarkerCsvImport` n'a pas été lue.
2. **Virgule décimale** : le code utilise `toDoubleOrNull()` sur le texte brut, donc « 3,1 » est rejeté en français ; le prototype accepte la virgule (correctif à valider). Idem : > 0, diastolique < systolique et confirmation de suppression sont **absents** du code actuel.
3. **Date** : l'éditeur ne saisit pas d'heure ; clés de jour locales dans l'éditeur, UTC dans le détail (`labDayFromKey`) — risque de décalage à vérifier.
4. **Fusion** : quelles sources contribuent réellement, et quelles métriques `FusionDayAdapter` renvoie, n'ont pas été vérifiés ; la liste des 7 lignes est illustrative. Libellés de raison traduits depuis l'anglais du moteur (à passer par `tr`).
5. **Seuils d'accord** pris de `MetricArbitrationPolicy.tolerance` ; l'affichage des seuils dans la feuille est une proposition.
6. **Automatisations** : aucun journal de déclenchement visible ; état « sangle bonded » = `live.bonded`. Les conditions « heures actives » et « seulement porté » sont celles lues dans les prefs, pas validées sur appareil. Le seuil Zone 5 « 162 bpm » suppose une FC max de 180 (exemple).
7. **Permission `INTERNET`** : déclarée dans le manifeste pour le Coach IA optionnel et la vérification des releases GitHub à la demande. Ces trois écrans ne font aucune requête réseau.
8. Libellés FR non encore passés par `strings.xml` ; seuls `nav_lab_book`, `nav_automations`, `nav_fused_record` (« Vos données, réunies ») existent déjà.
