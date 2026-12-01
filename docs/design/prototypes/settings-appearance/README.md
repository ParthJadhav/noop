# Prototype · Paramètres, Apparence, Avancé

`index.html` : fichier autonome (HTML/CSS/JS natifs, aucune dépendance, aucun réseau, aucun stockage navigateur). À ouvrir directement dans un navigateur, viewport 360–430 px. Données et état entièrement fictifs : **aucune préférence réelle n'est lue ni modifiée**. Le bouton Retour du navigateur joue le rôle du Back système (navigation par `#hash`).

Références : [`ANDROID_REDESIGN_BOARD.md`](../../ANDROID_REDESIGN_BOARD.md) §3.2 (routes), §4.5 (liste Paramètres), §7.3 (confirmations), §7.4 (diffusion FC) ; [`../README.md`](../README.md) (contrat) ; `SettingsScreen.kt`, `Theme.kt`, `PaletteTokens.kt`.

## Écrans (3)

| Vue | Route cible (board) | Contenu |
|---|---|---|
| Catégories | `settings` | Liste à un niveau, 56–64 px par ligne, résumé de valeur sous chaque titre, chevron |
| Apparence | `settings/appearance` | Aperçu en direct, thème, couleurs des graphiques, fond jour-nuit, icône |
| Avancé | `settings/advanced` | Expérimental 5/MG, diagnostics, export planifié, Centre de tests, recalibrage Charge, **Santé et bien-être** |

Écart assumé : le board place « Santé et bien-être » dans `settings/health` ; il est ici dans la vue Avancé (consigne de la tâche). La ligne « Santé et bien-être » de la liste y mène en défilant jusqu'à la section. À trancher à l'implémentation.

## Parcours cliquables

1. Catégories → **Apparence** : changer thème (Système/Clair/Sombre) et style graphique ; l'aperçu, les tokens et le résumé de la ligne changent. « Système » suit `prefers-color-scheme`.
2. Catégories → **Avancé** : activer une sonde 5/MG (dialogue d'avertissement), activer R22 (le bouton d'envoi dépend de l'état simulé « lien chiffré » / « sangle portée »), recalibrer Charge (case à cocher requise), activer un opt-in santé (feuille de consentement pour certains).
3. Catégories → **Santé et bien-être** : ouvre Avancé à la section santé ; le compteur « n actifs » se met à jour sur la liste.
4. Bloc « Simulation (hors application) » : bascule WHOOP 5/MG ↔ 4.0 (masque la section expérimentale), profil masculin (masque le suivi du cycle). Ces contrôles n'existent pas dans l'app.
5. Les autres lignes de la liste (Profil, Sangle, Alarmes, Notifications, Données, À propos) ne sont **pas dessinées** : un toast indique la route cible.

## Correspondance contrôle → réglage Compose

Variables dans `SettingsScreen.kt` (état local) et stockage associé. Statut : **Présent** = existe dans le code lu ; **À venir** = décision de design du board, absente du code ; **À valider** = hypothèse.

### Apparence

| Contrôle | Réglage réel | Statut |
|---|---|---|
| Thème Système / Clair / Sombre | `themeMode` → `AppearancePrefs.set(context, mode)`, enum `AppearanceMode` (`SYSTEM/LIGHT/DARK`), clé `theme.appearance`, lu par `NoopTheme` | Présent |
| Couleurs des graphiques Titanium / Classic | `chartStyle` → `ChartStylePrefs.set`, enum `ChartStyle`, clé `chart.style` ; rampes `ClassicDark/ClassicLight` | Présent |
| Fond jour-nuit | `showDayCycleBackground` → `NoopPrefs.setShowDayCycleBackground` (#698), lu à l'entrée d'Aujourd'hui | Présent |
| Icône Titane / Titane bleu | `appIconNavy` → `setAppIcon` (`activity-alias` `.IconDefault/.IconNavy`) | Présent |
| Aperçu en direct (anneau, barres, hypnogramme) | Aucun équivalent : n'existe pas dans `SettingsScreen` | À venir |
| Écran séparé `settings/appearance` | Aujourd'hui section « Appearance » + « App icon » d'un écran de 2 792 lignes | À venir |
| Libellé « Warm Paper » sous Clair | Nom du thème clair dans `PaletteTokens.kt` (`LightTokens`), pas dans l'UI actuelle | À valider |
| Couleurs des tokens de l'aperçu | Copiées de `DarkTokens` / `LightTokens` / `ClassicDark` / `ClassicLight`. Écart : `--t3` clair assombri (`#6A7484` au lieu de `#7C8696`) pour le contraste | À valider (mesurer) |

### Expérimental · WHOOP 5 / MG (visible si `showFiveMGControls`)

| Contrôle | Réglage réel | Statut |
|---|---|---|
| Sondes du protocole 5/MG | `puffinExperiments` → `puffinExperiment.isEnabled` | Présent (toggle direct) |
| Dialogue « Expérimental, non vérifié » à l'activation | — (board §7.3) | À valider |
| Diffusion FC par la sangle | `broadcastHr` → `puffinExperiment.broadcastHr` + `vm.ble.setBroadcastHr` | Présent |
| Dialogue avant écriture du réglage `whoop_live_hr_in_adv_ind_pkt` | — | À venir |
| Débloquer données profondes (R22) | `deepData` → `puffinExperiment.isDeepDataEnabled` | Présent |
| Envoyer la séquence à la sangle | `vm.ble.enableWhoop5DeepData()`, actif si `live.encryptedBond && live.worn` | Présent |
| Capture brute 5/MG | `puffinCapture` → `puffinExperiment.isCaptureEnabled` | Présent |
| Partager la capture 5/MG | `LogExport.shareWhoop5Capture` | Présent |
| Exporter capture brute + journal | `LogExport.shareRawAndLog` | Présent |
| Section masquée sur WHOOP 4.0 | `showFiveMGControls` (`selectedModelName` / `live.whoop5Detected`) | Présent |
| Bascule 4.0 / 5/MG, lien chiffré, sangle portée | Simulation prototype uniquement | — |
| Libellé « Diffusion FC par la sangle » + renvoi vers « Partager ma FC » | Board §7.4 (aujourd'hui « Broadcast heart rate (Garmin/ANT) ») | À venir |
| Pastille « Expérimental » | Board §4.5 (`statusWarning`) | À venir |

### Diagnostics

| Contrôle | Réglage réel | Statut |
|---|---|---|
| Stades de sommeil expérimentaux V2 | `experimentalSleepV2` → `puffinExperiment.experimentalSleepV2` | Présent |
| Exporter les capteurs (CSV) | `RawSensorExport.export(context, vm.repo)` | Présent |
| Faire vibrer l'heure | `vm.ble.buzzTimeNow(is24h)` | Présent |
| Export quotidien auto | `debugExportEnabled` → `debugExportSettings.enabled` + `DebugExportScheduler.reschedule` | Présent |
| Heure d'export | `TimeChip` → `debugExportSettings.timeMinutes` + `applyTimeChange` (le prototype fait défiler 4 heures ; pas de vrai sélecteur) | Présent |
| Exporter maintenant | `LogExport.writeScheduledExport` + Toast | Présent |
| Rapport de tendances PDF (`TrendsReportExportSection`) | Non dessiné ici | Présent, hors prototype |

### Centre de tests et Charge

| Contrôle | Réglage réel | Statut |
|---|---|---|
| Ouvrir le Centre de tests | `onOpenTestCentre` → route `test_centre` | Présent |
| Recalibrer la baseline Charge | `AlertDialog` existant ; écrit `noop.hrvBaselineEpoch` et `noop.recoveryBaselineEpoch` | Présent |
| Case « Je comprends… » avant confirmation | — | À valider |

### Santé et bien-être (opt-in)

| Contrôle | Réglage réel | Défaut | Statut |
|---|---|---|---|
| Alerte de début de maladie | `illnessWatch` → `vm.setIllnessWatchEnabled` | off | Présent. Feuille de consentement : À valider |
| Suivi du cycle | `cycleTracking` → `vm.setCycleTrackingEnabled`, masqué si `!cycleTracking && !cycleOptInApplies(profile.sex)` (#801) | off | Présent. Consentement : À valider |
| Suivi d'hydratation | `NoopPrefs.setHydrationTracking` | off | Présent |
| Détection auto. des séances | `NoopPrefs.setAutoDetectWorkouts` | off (le prototype l'affiche activée pour montrer les deux états) | Présent |
| Écran allumé pendant une séance | clé `workoutKeepScreenOn` | off | Présent |
| Live Sessions (bêta) | `LiveSessionPrefs.setEnabled` (`live_sessions_beta`) | **on** (seule exception) | Présent |
| Pauses respiration (vibration) | `BiofeedbackPrefs.setCheckInEnabled` ; coupe aussi `autoNudge` | off | Présent |
| Proposer une respiration auto. | `BiofeedbackPrefs.setAutoNudge`, visible si le parent est actif | off | Présent |
| Rythme (expérimental) | `RhythmConsent.KEY_ENABLED` ; l'écran Rythme montre déjà son propre avertissement à la première ouverture | off | Présent. La feuille ici est un doublon à valider |
| Partager signaux locaux avec le Coach | `coachViewModel.setSignalsConsent`, exige le consentement du Coach | off | Présent |
| Compteur « n actifs » sur la liste | Résumé calculé (board §4.5) | — | À venir |

## États montrés

Valeur, vrai zéro (effort « 0,0 » dans l'aperçu), désactivé, désactivé par prérequis (bouton R22), masqué par modèle ou profil, défaut activé (bêta), dépendant (sous-option), confirmation destructive, consentement. Chargement, calibration, périmé, erreur, importé : non pertinents ici, non montrés.

## Accessibilité

Cibles ≥ 48 px, interrupteurs `role="switch"` avec `aria-checked` et activables au clavier, groupes segmentés `role="radiogroup"` (flèches), dialogues `role="dialog"` avec piège de focus, Échap et retour du focus, focus visible, toast `aria-live`, `prefers-reduced-motion`, mise en page fluide dès 320 px. La couleur ne porte jamais seule l'état : chaque pastille a un mot.

## Décisions et inconnues

- Le board prévoit des toggles directs pour les sondes 5/MG ; le prototype ajoute des dialogues sur les sondes, la diffusion FC et R22 (« À valider », board §7.3). La diffusion FC et R22 **écrivent dans la sangle** : le dialogue le dit.
- Aucune affirmation que la sangle a confirmé un effet : le retour R22 montré est un exemple fictif et rappelle qu'aucun flux séparé n'est démarré (#494).
- Contraste non mesuré avec un outil ; `--t3` clair modifié (voir plus haut).
- Rendu `color-mix`, `dvh` : navigateurs récents seulement. Ce n'est pas du Compose.
- Non vérifié : rendu sur appareil, TalkBack, police à 200 %. Seule la syntaxe JS a été contrôlée (`node --check`) ; aucune capture ni test navigateur effectué.
