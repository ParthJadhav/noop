# Prototype « Outils du jour » : Hydratation, Rythme circadien, Intervalles

Fichier : `index.html` (HTML/CSS/JS natifs, aucun réseau, aucune police ni bibliothèque externe, données fictives). Ouvrir directement dans un navigateur, en largeur 360 à 430 px. Thème sombre graphite uniquement (tokens `DarkTokens` du board). Le mode clair « Warm Paper » n'est pas décliné.

Référence : `../README.md` (contrat), `../../ANDROID_REDESIGN_BOARD.md` (§2, §3.4, §8), code lu : `HydrationScreen.kt`, `HydrationGoal.kt`, `HydrationStore.kt`, `IntervalsScreen.kt`, `RhythmScreen.kt`, `CircadianEngine.kt`, `SkinTempCardsScreen.kt` (`BodyClockCard`), `V5HealthSignals.kt`, `HealthScreen.kt`, `AppRoot.kt`, `MainActivity.kt` (`NoopPrefs.hydrationTracking`).

Vérifié ici : syntaxe JS (`node --check`) et logique pure (objectif d'hydratation, cosinor/phase, plan de décalage) exécutée sous Node. Aucun essai navigateur, appareil ni lecteur d'écran n'a été fait.

## Écrans et parcours

| Écran | Hash | Parent (X / Retour) |
|---|---|---|
| Plus · Corps & activité (liste simulée, 3 entrées) | `#/` | racine |
| Hydratation | `#/hydration` | Plus |
| Rythme circadien | `#/circadian` | Plus |
| Intervalles | `#/intervals` | Plus |

Parcours : Plus → un outil → X (ou Retour du navigateur) → Plus. Chaque enfant a un X à gauche (zone 48 px) comme le board §3.4 ; le focus va au titre à chaque changement d'écran. Chaque écran a un volet « Atelier du prototype (hors app) » pour forcer les états ; il n'existe pas dans l'app.

## Correspondance boutons → Android

Légende : **Actuel** = comportement prouvé dans le code lu. **Simulé** = effet fictif du prototype. **Proposé** = décision de design, absente du code (à valider).

### Plus (hub)
| Contrôle | Android | Statut |
|---|---|---|
| Ligne Hydratation | `nav.navigate(Destination.Hydration.route)` (`"hydration"`), `HydrationScreen(viewModel)` | Actuel. Dans l'app la carte Today n'apparaît que si `NoopPrefs.hydrationTracking` est activé. |
| Ligne Intervalles | route `"intervals"`, `IntervalsScreen(viewModel)` | Actuel (déjà dans `drawerGroups` > Body). |
| Ligne Rythme circadien | aucune route | **Proposé** : `circadian`, enfant de `health` (carte Horloge corporelle) et/ou de Plus. À valider, le board fixe 26 entrées. |
| Note sur « Rythme » | route `"rhythm"` = `RhythmScreen`, visualisation expérimentale des battements (Poincaré, consentement) | Actuel. **Distincte** du rythme circadien. |

### Hydratation
| Contrôle | Android | Statut |
|---|---|---|
| Gorgée / Tasse / Bouteille | `log(HydrationGoal.SIP_ML/CUP_ML/BOTTLE_ML)` = 30 / 237 / 500 ml → `HydrationStore.log(repo, ml)` | Actuel (total du jour additif, écrit via `upsertMetricSeries`, local). Toast de confirmation : simulé. |
| Montant libre | `CustomAmountDialog`, `parseCustomHydrationMl` (1 à 3000 ml, borné) puis `log` | Actuel. Message « ramené à 3000 ml » : proposé. |
| Annuler (n ml) | `remove(last)` → `HydrationStore.remove`, visible seulement pour l'ajout de la session | Actuel. |
| Effacer aujourd'hui | `remove(totalMl.toInt())` | Actuel : **sans confirmation** dans le code. La boîte de confirmation du prototype est **proposée** (règle board §7.3). |
| Activer (état désactivé) | interrupteur `NoopPrefs.setHydrationTracking` dans `SettingsScreen` (Santé & bien-être) | Simulé ici. Le code ne gère aucun état « désactivé » dans l'écran lui-même : proposé. |
| Détail du calcul de l'objectif | `HydrationGoal.dailyGoalMl(sex, effort)` : base 2700 / 3700 / 3200 ml + `round(effort/100*700)`, arrondi à 50 | Calcul actuel, port exact. Affichage détaillé : proposé. |
| Barres 7 jours | `HydrationStore.history(days = 7)` | Actuel. Un jour sans saisie vaut 0.0, donc zéro et absence sont indiscernables (dit à l'écran). |

### Rythme circadien
| Contrôle | Android | Statut |
|---|---|---|
| Carte estimation + graphe 24 h | `CircadianEngine.estimatePhase(bins, days, wake)` → `BodyClockCard` | Moteur et carte : actuels. **Pas d'entrée de données** : `V5HealthSignals` laisse `bodyClock = null` (« activity-bin pipe is the gap ») et `HealthScreen` n'affiche alors rien. Les profils du prototype sont fictifs. |
| Graphe d'activité, repères, seuils | non existants | **Proposé**. Le moteur ne produit que `tempMinHour`, `acrophaseHours`, `offsetVsScheduleMinutes`, `confidence`. |
| Plus tôt / Plus tard, décalage, coucher/réveil | `CircadianEngine.planShift(shiftHours, sleepHour, wakeHour)` | Actuel (port exact, 1 h/jour max). `BodyClockCard(onOpenPlanner)` existe mais n'est branché nulle part. L'écran qui le porte est proposé. |
| Scénarios (Atelier) | n/a | Simulé : profils horaires générés, estimation recalculée par le port du moteur. |

Aucune liaison n'a été trouvée entre ce plan et une alarme ou un rappel. Le prototype ne propose donc aucun bouton de ce type et l'écrit à l'écran.

### Intervalles
| Contrôle | Android | Statut |
|---|---|---|
| Démarrer / Pause / Recommencer | `toggleRunning()`, moteur 1 Hz, cycle travail → repos, 3-2-1, fin | Actuel (port de la logique). |
| Réinitialiser | `resetToStart()`, désactivé à l'état initial | Actuel. |
| Travail/Repos 5 à 600 s (pas 5), Tours 1 à 30 | `ConfigStepper`, verrouillés pendant l'exécution | Actuel. |
| Signaux de la sangle | `vm.buzz(loops)` seulement si `live.bonded` : ×3 début de travail, ×1 repos, ×1 par seconde de 3 à 1, ×5 fin | Appel actuel. Le **journal visuel** est simulé : aucune vibration n'est envoyée, et l'écran ne prétend pas qu'elle a été ressentie ou confirmée. |
| Réglages non mémorisés | `remember` : valeurs par défaut 30 / 15 / 8 à chaque ouverture ; minuteur coupé en quittant l'écran | Actuel, reproduit. |
| Vitesse ×5 / ×20, Sangle liée | n/a | Atelier uniquement. |

## États montrés

- **Hydratation** : désactivé, chargement (squelette), aucun enregistrement (0 ml, vrai zéro dans le contrat du store), en cours, objectif atteint, Effort non calculé (objectif sur la base seule), erreur de saisie du montant libre.
- **Circadien** : aucune donnée (état réel actuel), calibration (moins de 7 jours), peu marqué (amplitude < 10 %), en construction (7 à 13 jours), solide (14 jours ou plus).
- **Intervalles** : sangle non liée / liée, pause, en cours, terminé, réglages verrouillés, état vide du journal et d'historique (aucun historique n'existe).
- Non montrés : état périmé et erreur réseau/BLE, faute de source prouvée.

## Décisions

- Données et conclusions n'affirment que ce que le code prouve : pas de « nuit synchronisée », pas d'alarme confirmée, pas d'écriture Health Connect (aucun code d'export d'hydratation trouvé), pas de rappels d'hydratation (aucun trouvé).
- Couleur jamais seule : mots (« Objectif atteint », « Calibration »), glyphes (TRAVAIL / REPOS / TERMINÉ), pourcentages en texte.
- Accessibilité : cibles 48 px, `role="timer"`, `progressbar`, `aria-live` pour les transitions (pas pour chaque seconde), graphiques décrits par texte, `prefers-reduced-motion`, `forced-colors`. Contrastes calculés à la main depuis les tokens, non mesurés par outil.
- Pas de pastille grise 11 px : minimum 12 px.
- Phase « Rest » (periwinkle) vs « Work » (bleu effort) : proches, donc distinguées par libellé et glyphe.
- Copie FR originale, sans reprise de textes WHOOP. Prudence santé : repères indicatifs, jamais de diagnostic ; le rythme circadien reste « lumière et horaires de sommeil uniquement ».

## Inconnues à valider

1. Source réelle du profil d'activité horaire du moteur circadien (aucune dans le code).
2. Existence/forme de la route `circadian` et de son entrée (Santé ou Plus).
3. Masquer le « creux estimé » quand la confiance est illisible : le `BodyClockCard` actuel l'affiche toujours.
4. Confirmation avant « Effacer aujourd'hui » et état désactivé de l'écran Hydratation.
5. Comportement exact de `vm.buzz` selon la famille de sangle (5/MG non confirmés d'après le board).
6. Rendu réel sur appareil, grande police (200 %), TalkBack : non testés.
