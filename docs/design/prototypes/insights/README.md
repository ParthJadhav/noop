# Prototype « Comprendre » — Intelligence, Insights et hub d'analyses

Prototype mobile statique (HTML/CSS/JS purs, un seul fichier, aucun réseau ni dépendance) : [`index.html`](index.html). Ouvrir directement dans un navigateur, viewport 360–430 px. Il complète [`../../ANDROID_REDESIGN_BOARD.md`](../../ANDROID_REDESIGN_BOARD.md) (§2 tokens, §3.2/3.3 routes, §8 états).

**Toutes les données sont fictives** (bandeau « DÉMO » permanent). Aucune capture NOOP réelle, aucun build, aucun essai sur appareil.

## Vues (3)

| # | Vue | Écran Android correspondant |
|---|---|---|
| 1 | **Hub « Comprendre »** : accès aux analyses, filtres, observations mesurées, estimation, pistes à tester | `InsightsHubScreen` (`insights_hub`), entrée du groupe « Comprendre » de Plus |
| 2 | **Détail d'une observation** (avec/sans, décalage, taille d'effet, confiance, source) | Carte `MoverCard` d'`InsightsHubScreen` (pas de détail dédié aujourd'hui → **À implémenter**) |
| 3 | **Détail Intelligence** : Charge de demain (estimation) + « comment c'est calculé » + liste jour par jour | `IntelligenceScreen` (`intelligence`) |

Retour : ✕ sur le hub (= Back système vers Plus, board §3.4) ; ← et touche Échap sur les détails.

## Principe de séparation

- **Observations mesurées** : association dans les jours notés (moyennes avec/sans, n, d de Cohen, décalage, confiance). Moteur : `EffectRanker`.
- **Estimation** : Charge de demain ± bande, toujours étiquetée « Estimation, pas une mesure ». Moteur : `RecoveryForecaster`.
- **Conseils** : bloc en pointillés, étiqueté « Conseils · à valider / Pas une mesure », jamais prescriptif. Seule action : préparer une expérience de 7 jours.
- Aucun score inventé : chaque chiffre vient d'un champ que le moteur produit (moyennes, n, d, p implicite via la barre de confiance, charge ± bande). Aucun diagnostic.

## Contrôles → routes / moteurs existants

Légende : **Existant** = constaté dans le code ; **Proposé** = n'existe pas, **À valider** avant de promettre.

| Contrôle (prototype) | Route / écran | Moteur / code | Statut |
|---|---|---|---|
| ✕ (hub) | retour Plus (back système) | `AppRoot` navigation parent/enfant | Existant (règle board §3.4) |
| Tuile « Hub d'analyses » | `insights_hub` | `Destination.InsightsHub` | Existant |
| Tuile « Intelligence » | `intelligence` | `Destination.Intelligence`, `IntelligenceScreen` | Existant (→ vue 3) |
| Tuiles Journal / Coach / Explorer / Comparer | `insights` / `coach` / `explore` / `compare` | `Destination.*` dans `drawerGroups` | Existant, **non prototypées** (toast) |
| Filtre « Indicateur » (Charge, VFC, Rest, FC repos) | — | `InsightsOutcome` (`recovery`, `avgHrv`, `efficiency`, `restingHr`), `rankFor` | Existant (`SegmentedPillControl`). Noter : « Rest » = `efficiency` |
| Filtre « Fenêtre » 7/30/90 j | — | Le hub lit `vm.recentDays` sans choix de fenêtre | **Proposé**. Le moteur n'a pas de paramètre de fenêtre exposé |
| Filtre « Afficher : Tout / Mesuré / Conseils » | — | — | **Proposé** (aide à garder la séparation visible) |
| Sélecteur « État démo » | — | — | Outil de revue seulement, **à ne pas porter** |
| Carte observation (tap) → vue 2 | à créer (sous-écran de `insights_hub`) | `RankedEffect`, `BehaviorEffect` | Carte existante ; **détail à implémenter** |
| Pastille de décalage | — | `RankedEffect.leadLagText`, `EffectRanker.lagSet = {0,1,2}` | Existant |
| Pastille de confiance | — | `ScoreConfidence`, `EffectRanker.confidence` (seuils 5 / 10) | Existant |
| Écart « d = … (grand/modéré…) » | — | `cohensD`, `effectMagnitudeWord` | Existant |
| Barres Avec / Sans | — | `meanWith`, `meanWithout`, `nWith`, `nWithout` | Existant (`StatTile`) |
| « Voir les jours » (vue 2) | — | Les séries jour par jour ne sont pas exposées par `RankedEffect` | **Proposé** — exige d'exposer les jours appariés |
| Sélecteur « Décalage testé » (vue 2) | — | `bestLag` ne conserve que le meilleur décalage | **Proposé** — les d des autres décalages sont simulés ici |
| « Voir dans le journal » | `insights` | `InsightsScreen` | Existant (route), lien contextuel proposé |
| « Préparer une expérience de 7 jours » / « Tester sur 7 jours » | `insights` › section expérience | `ExperimentSetupCard`, `ExperimentSection` | Existant (flux), pré-sélection de l'habitude **proposée** |
| Carte « Charge de demain » (hub) → vue 3 | `intelligence` | `RecoveryForecaster.forecast`, `RecoveryForecast` | Existant dans Intelligence ; **teaser dans le hub proposé** |
| « Comment la Charge est calculée » | — | `ExplainerCard`, `ModelBreakdownCard` | Existant (poids ~55/20/15/5/5 repris du texte de l'écran) |
| Période 7 j / 30 j / 3 mois / 1 an / Tout (vue 3) | — | `IntelRange` (W, M, 3M, 6M, 1Y, ALL) | Existant. **6M absent du prototype** par économie |
| Carte jour (Charge, Effort, Rest, source) | — | `DayCard`, `daySourceBadge` | Existant |
| Réessayer (erreur) | — | `hub.load(vm, days)` / relecture | Existant en principe ; **écran d'erreur dédié à implémenter** |

Non prototypé : la section dose-réponse alcool/caféine (`DoseSection`, `DoseResponseEngine`), `ActivityCostSection`, `RelationshipsSection`.

## États montrés (board §8)

Données · Peu de données (confiance « En construction ») · Chargement (squelette) · Vide · Erreur. Un groupe écarté par la barre « moins de 5 jours » est signalé (« n habitudes écartées ») au lieu d'être affiché avec un chiffre fragile. Le filtre 7 j montre ce cas.

## Risques de promesses (à relire avant implémentation)

1. **Association ≠ cause.** `EffectRanker` ne teste aucune causalité. Les phrases restent « les jours où vous avez noté… ». Ne jamais écrire « X fait baisser votre Charge ».
2. **Pastille « Calibration » inatteignable dans le classement** : `bestLag` écarte tout (comportement, indicateur) avec moins de 5 jours dans un groupe, donc aucun résultat ne peut être « Calibration » (`calibratingBelow = 5`). Le prototype affiche donc « Calibration » seulement comme palier de l'échelle et traite l'absence comme un état vide.
3. **Conseils** : aucun conseil n'existe dans le code (le hub dit « pas de conseil »). Le bloc « Pistes à tester » est une **proposition de design à valider produit** ; son texte doit rester invitation à tester, jamais consigne ni avis médical.
4. **Fenêtre 7/30/90 j** : absente du moteur ; ne pas l'afficher tant que le calcul ne l'accepte pas. Les n et d par fenêtre de la démo sont inventés.
5. **Décalages alternatifs et jours analysés** : simulés. Le moteur ne les renvoie pas.
6. **Prévision Charge** : estimation de base + effort + sommeil moyen (`RecoveryForecaster`). La durée de sommeil prévue n'est pas réglable aujourd'hui ; le prototype ne propose pas de curseur pour ne pas le promettre. La bande ± et la confiance doivent toujours accompagner le chiffre.
7. **Poids du modèle** (~55/20/15/5/5) : repris du texte de `ExplainerCard`, non revérifiés dans le scorer. L'écran dit aussi que le recalcul complet sur flux bruts est « un port ultérieur » : ne pas présenter les scores comme recalculés depuis les données brutes.
8. **Couleurs favorable/défavorable** : tonalité selon `InsightsOutcome.higherIsBetter`, doublée d'un mot (« écart favorable/défavorable ») et d'une flèche, jamais de couleur seule. Une lecture « favorable » reste une description d'écart, pas un jugement de santé.
9. **Provenance** : « NOOP · calculé sur ce téléphone » est correct pour ces moteurs ; les jours Intelligence peuvent être « Importé » (`daySourceBadge`), affiché sur chaque jour.
10. **Libellés** : les textes du code sont en anglais via `tr(...)` ; les textes FR du prototype sont des propositions (`R.string.*`). « Comprendre » vient du groupe du board §3.3 (le titre actuel est « Insights »/« What Moves You »).

## Accessibilité et contrat

360–430 px, cibles ≥ 44–48 px, états portés par un mot en plus de la couleur, `aria-pressed` sur les filtres, `prefers-reduced-motion` respecté, aucun hex ne sort des tokens du board §2.3. Aucune dépendance externe, aucune requête réseau.
