# Prototype Stress + Respiration

Fichier : [`index.html`](index.html), autonome (HTML/CSS/JS pur, aucun réseau, CDN ni police externe). À ouvrir directement dans un navigateur, largeur 360–430 px. Toutes les données sont **fictives** (générateur pseudo-aléatoire fixe, « aujourd'hui » = 1 déc. 2026 13:31).

Sources lues : `ANDROID_REDESIGN_BOARD.md` (§2.3 couleurs, §4 F, §8), `prototypes/README.md` (contrat), `StressScreen.kt`, `BreatheScreen.kt`, `AppRoot.kt` (routes), capture `recovery/20260811_133138_recovery.jpg` (hiérarchie : titre, sélecteur de jour, jauge 0–3, courbe avec bandes repos/sommeil, texte d'explication). Rien n'est copié de WHOOP (ni logo, ni textes, ni algorithme).

## Écrans et navigation

Deux écrans, routage par hash (`#/stress`, `#/breathe`) pour simuler la pile Compose.

| Écran | Route Android | Fonction Kotlin |
|---|---|---|
| Moniteur de stress | `Destination.Stress.route` = `"stress"` | `StressScreen(vm, onBreathe, onClose)` |
| Respiration | `Destination.Breathe.route` = `"breathe"` | `BreatheScreen(viewModel)` |

## Mapping contrôle → Android

| Contrôle du prototype | Effet réel visé |
|---|---|
| X (haut gauche, Stress) | `onClose` → `nav.popBackStack()` (existant, `AppRoot.kt`). Prototype : toast seulement, pas d'écran précédent. |
| ⓘ | Aucun équivalent code. À implémenter : déplie une carte d'explication (≈ `StressMethodologyCard`, remontée). |
| Jour / 7 j / 30 j | `StressRange` (W/M/3M/6M/1Y/ALL) existe pour la tendance seulement ; **la vue « Jour » 24 h à fenêtre glissante et le choix 7/30 j sont À implémenter / À valider** (le code actuel affiche l'intraday du jour via `loadDaytimeStress` + `DaytimeStressLine`). |
| ‹ › (jour précédent/suivant) | **À implémenter** : `loadDaytimeStress` ne charge que le jour courant. Nécessite une requête par date. |
| Jauge 0–3 + bande | `StressHeroCard`, `StressModel.score`, `StressBand.forScore` (<1 Faible, <2 Moyen, ≥2 Élevé). Textes FR du prototype à passer par `tr`/`R.string`. |
| Courbe 24 h | `DaytimeStressLine` / `DaytimeStress.HourPoint`. **Écart** : le code est horaire ; le prototype trace un point toutes les 5 min (**À valider**, dépend de la granularité réelle de `DaytimeStress`). Axe X proportionnel au temps réel, trous non reliés. |
| Bandes Sommeil / Repos / « pas de données » | **À implémenter** : pas dans `DaytimeStressLine`. Les plages sommeil existent côté sommeil ; les périodes « repos » (WHOOP) n'ont **aucune source prouvée dans NOOP** (**À valider**). |
| Ligne « Base 30 j » et bande ±1 σ | Base = FC repos/VFC sur 30 jours (`StressMethodologyCard`, `MarkerTile` « vs 30-day baseline »). Ligne et σ sur la courbe : **À implémenter**. |
| Curseur / glisser sur la courbe | **À implémenter** (sélection au doigt annoncée TalkBack, cf. board §2.5). Le curseur `<input range>` sert d'alternative clavier. |
| Pastille « Calculé par NOOP » / « Importé » | Provenance. Le code distingue l'historique importé (`StressEmpty` cite l'export WHOOP) mais **aucune étiquette d'origine n'existe** : À implémenter, source de vérité À valider. |
| Tuiles FC repos / VFC / Base / Stress | `StressTiles` + `MarkerTile` (`deltaText`). |
| Temps par niveau | `StressTotalsBar` / `TimeInBandRow`. |
| Carte « niveau élevé prolongé » + « Lancer une séance » | `SustainedBreatheCard` (`day.sustainedRun`, seuil du prototype : ≥ 3 h, À valider) → `onBreathe` → `nav.navigateTopLevel("breathe")`. À voir en jour −2 ou −6. |
| Bouton « Respirer » (sinon) | Même `onBreathe`. Bouton ajouté, À valider. |
| « Ouvrir Sources de données » (état vide) | Destination Sources de données (`StressEmpty`). Prototype : toast. |
| Réessayer (état erreur) | Rechargement de `loadDaytimeStress`. L'état erreur n'existe pas dans le code : À implémenter. |
| ← (Respiration) | Le code actuel n'a **pas** de X/retour sur `BreatheScreen` (route de niveau 1 ouverte via `navigateTopLevel`). Board §3.4 : X enfant + `navigateChild`, À valider. Prototype : retour à Stress. |
| Carte « Point stress » : Respirer maintenant / Pas maintenant / Désactiver | `StressCheckInCard` + `StressNudgeCenter.pending`. Respirer = démarre la séance ; Désactiver = préférence du nudge (action réelle non vérifiée). |
| Démarrer / Arrêter | Bouton `Start session` / `Stop session` : boucle de phases (`pace.inhale/exhale`), `sessionSeconds`, `endSession()`. Ici chronométrage par `requestAnimationFrame`, sans état persistant. |
| Test vibration | `Test buzz` (haptique sangle). Simulé : toast. |
| Exercices Détente 4-6, Cohérence 5,5, Carré 4-4, Résonance | Enum `Pace` : Relax 4/6, Coherence 5,5/5,5, Box 4/4 (sans rétention, comme le code), Resonance = bpm verrouillé, 40 % inspiration / 60 % expiration. Résonance désactivée sans rythme verrouillé (comme « only offered once a pace is locked »). |
| Calme-moi · 3 min | Le code a un **mode** distinct (`BreatheMode.Calm`, `HrDownPacer`, sangle requise). Le prototype l'aplatit en exercice de 180 s ; le rythme 4/6 est un placeholder, pas `HrDownPacer`. |
| Interrupteurs Signal sonore / Sangle / Résonance verrouillée | `AudioCueToggle` ; état de connexion (`live.worn` / `HapticHint`) ; `lockedBpm`. La sangle et le verrou sont ici simulés pour montrer les états. « Chronomètre ×10 » : démo uniquement. |
| Bilan de séance | `breatheOutcomeCore` : `null` sous 120 s (message « trop court »). Valeur simulée en %, sans promesse. |
| Estimation de cohérence | `CoherenceCard` / `coherenceState` (seuils RMSSD 20 / 45 / 80). |

## États montrés

Sélecteur « Contrôles de démonstration » (hors produit) : valeur, chargement (squelette), aucune donnée, calibration de base, données périmées (avec mention que cela ne prouve pas la synchronisation de la nuit), erreur avec réessai ; origine du score Calculé/Importé. Zéro/absence : trou de sangle hachuré dans la courbe, infobulle « pas de données ». Respiration : prêt, en cours, trop court, bilan, sangle absente (guidage visuel seul), exercices désactivés.

## Décisions de design

- Graphite et rôles du board §2.3 ; rampe stress bleu → vert → ambre (`StressRamp`), jamais de doré/rouge. La couleur est toujours doublée d'un mot (Faible / Moyenne / Élevée).
- Hiérarchie inspirée de la capture : sélecteur de période, jauge, courbe, explication, puis comparaisons. Le prototype ajoute provenance, base et états.
- Langage prudent : pas de « anxiété », « santé », « bénéfice » ; l'explication dit « activation par rapport à vos propres habitudes » et « ne remplace pas un avis médical ». La respiration n'annonce aucun résultat.
- Zones tactiles ≥ 44–48 px, `prefers-reduced-motion` respecté (pas de remplissage animé), chiffres tabulaires, contrôles étiquetés.

## Limites et inconnues

- Aucun test sur appareil, aucune capture Android, aucun build. Vérifié : syntaxe JS et rendu statique 390 px de l'écran Stress ; l'écran Respiration et les interactions n'ont pas été testés en navigateur.
- Données fictives ; granularité 5 min, bande « repos » et base ±σ sont des hypothèses de design.
- Aucune vibration, aucun son, aucune lecture de FC/VFC réelle ; mesures de séance simulées.
- Textes FR à valider avant passage en ressources ; langue du reste de l'app non vérifiée.
- Fonctions listées d'après lecture du code, non exécutées.
