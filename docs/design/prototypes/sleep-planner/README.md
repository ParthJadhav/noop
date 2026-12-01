# Prototype — Planificateur de sommeil, alarmes et rappel de coucher

Fichier : [`index.html`](index.html) (autonome : HTML/CSS/JS natifs, aucune dépendance, aucun réseau, exemples fictifs). Ouvrir directement dans un navigateur, viewport 360–430 px.

Statut : relu à la main et syntaxe JS vérifiée (`node --check`). **Pas** testé sur appareil ni rendu visuellement par un outil. Aucune donnée réelle, aucun appel BLE/AlarmManager.

Sources lues : `ANDROID_REDESIGN_BOARD.md` §6, `SmartAlarmScreen.kt`, `SmartAlarmStore.kt`, `WindDownStore.kt`, `AppViewModel` (setters d'alarme), `AutomationsScreen.kt` (sélecteur de jours), captures WHOOP `sleep-planner/` (utilisées pour la hiérarchie seulement : coucher/réveil en gros chiffres, bloc alarme, sélecteur d'heure — pas de reprise des textes, du « 100 % », ni d'« optimal »).

## Vues (3, onglets du prototype)

| Vue | Contenu |
|---|---|
| **Ce soir** | Objectif (2 modes), coucher recommandé + réveil modifiable, barre besoin / marge, source du besoin, « Pourquoi ces heures ? », alarme sangle + état, ligne alarme de secours téléphone, rappel de coucher. |
| **Semaine** | Jours (L M M J V S D), réveil habituel, exceptions par jour, coucher dérivé par jour, suppression des exceptions (avec confirmation). |
| **Alarmes** | Détail état sangle, limites WHOOP 4 / 5-MG, alarme de secours téléphone (fenêtre, permission), limites honnêtes, panneau « Simuler un état ». |

Côté Android, la cible du board (§6.3) est **un seul écran `sleep_planner`** en défilement ; les 3 vues servent à la revue. Le X en haut à gauche = `nav.popBackStack()` (règle §3.4).

## Modes et formule (décision produit confirmée)

- **Atteindre mon besoin** : `coucher = réveil − besoin − latence`.
- **Améliorer mon sommeil** : `coucher = réveil − (besoin + 60 min) − latence`.
- Les 60 min sont du **temps au lit supplémentaire**, affiché séparément (zone hachurée, ligne « Marge d'amélioration (ajoutée, ≠ besoin) »). Le besoin affiché **ne change jamais** entre les deux modes. Texte : « objectif NOOP, pas une garantie ». Marge fixe en v1, aucun contrôle visible.
- Latence d'endormissement : **0 min, non définie dans le code** (affichée comme telle dans « Pourquoi ? »).
- Temps au lit > 12 h : message « Cet horaire est très tôt ; ajustez votre réveil. » (seuil à valider ; testable avec « Extrême 11 h » + mode Améliorer).
- Source du besoin toujours visible : « Calculé sur ce téléphone » ou « Par défaut » (8 h, `RestScorer.defaultSleepNeedHours`). Exemple 7 h 50 « sur 14 nuits » = **fictif**.
- Rappel de coucher = coucher − `leadMinutes` (30 par défaut), présenté comme suggestion, pas comme alarme.

## Mapping contrôles → Android

| Contrôle | Effet / destination réel(le) | Statut |
|---|---|---|
| ✕ | `nav.popBackStack()` | Prototype : snackbar |
| ? | Feuille « Pourquoi ? » (formule, entrées, provenance) | À implémenter |
| Objectif (2 choix) | État local du planificateur → `SleepPlanner` (board §9.3) | À implémenter |
| Réveil / sélecteur d'heure | Réveil habituel : `vm.setSmartAlarmMinutes`. Exception : `vm.setSmartAlarmDayOverride(dow, min)` | Existant |
| Jours | `vm.setSmartAlarmWeekdays` + `toggledSmartAlarmWeekday` : **ensemble vide = tous les jours**, 7 sélectionnés → vide (reproduit dans le prototype) | Existant |
| Supprimer exceptions | `setSmartAlarmDayOverride(dow, null)` ×N, avec confirmation | Existant + confirmation à implémenter |
| Toggle alarme sangle | `vm.setSmartAlarmEnabled`; snackbar « Alarme désactivée [Annuler] » | Existant / snackbar à implémenter |
| Toggle alarme secours | `vm.setPhoneAlarmEnabled(Boolean)` (renvoie `false` si permission absente) | Existant |
| Fenêtre − / + | `vm.setPhoneAlarmWindowMinutes` (5–60, pas 5) | Existant |
| Autoriser (alarmes exactes) | `requestExactAlarmAccess` (`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`, API 31+) ; retour utilisateur → relire `canScheduleExactAlarms()` | Existant |
| Rappel de coucher | `vm.setWindDownEnabled` → `WindDownScheduler` | Existant, voir écarts |
| Autoriser notifications | Aucune permission `POST_NOTIFICATIONS` trouvée dans le manifeste ou `alarm/` | **Non vérifié** |
| Configurer › (secours) | Onglet Alarmes (≈ `smart_alarm`) | Prototype |

## États honnêtes de l'alarme sangle (board §6.4)

Vocabulaire « commande envoyée », jamais « armée/confirmée » : désactivée · hors ligne (rien n'est armé) · WHOOP 4.0 connecté (testé, pastille positive « Commande envoyée ») · 5/MG Expérimental OFF (« PAS armée ») · 5/MG Expérimental ON (avertissement, jamais vert). Mention permanente : aucun accusé de la sangle, NOOP ne peut pas vérifier l'armement.
Alarme de secours : « configurée » **seulement** si activée **et** alarme exacte autorisée ; sinon avertissement ; absente → « rien d'autre ne vous réveillera ». Le prototype ne promet jamais qu'une alarme sonnera.

## Écarts code ↔ prototype (à trancher avant Compose)

1. **Trois stores indépendants** : `SmartAlarmStore` (téléphone), `NoopPrefs.smartAlarm*` (sangle), `WindDownStore`. Le planificateur écrit au minimum le réveil sangle ; lier ou non l'heure du secours téléphone (`phoneAlarmTargetMinutes`) au réveil est une **proposition à valider**.
2. **L'alarme téléphone n'a pas de jours** (`SmartAlarmStore` : cible + fenêtre seulement). Elle ne suit pas le programme hebdomadaire — signalé dans l'UI.
3. **Rappel de coucher** : `WindDownScheduler.schedule` utilise `phoneAlarmStore.targetMinutes` et `WindDownStore.sleepNeedMinutes` (défaut 8 h, valeur propre), pas le besoin du planificateur ni les exceptions par jour. Le prototype affiche le rappel calculé depuis le coucher du planificateur ; cela exige le `SleepNeedProvider` unique (board §9.3).
4. Coucher par jour **dérivé**, non stocké.
5. Texte existant « Armed on the strap itself » plus fort que la preuve → à remplacer par « envoyée » (board §6.4).
6. Jour de la nuit planifiée fixé à mercredi (exemple) ; le vrai calcul « prochain réveil » dépend du fuseau et du programme.

## Limites Android / matériel

- WHOOP 4.0 : alarme testée (capture communautaire + essai sur appareil, #535). WHOOP 5/MG : expérimental, mode Expérimental requis, jamais capturé comme réveil par la sangle.
- Aucune lecture d'accusé firmware ; « armée » est inconnaissable aujourd'hui.
- Alarmes exactes : permission spéciale (API 31+), accordée hors de l'app, sans callback.
- La fenêtre « intelligente » du téléphone n'est qu'un signal FC grossier, non clinique.
- Le planificateur est une règle NOOP transparente, ne reprend pas l'algorithme WHOOP, n'est pas un avis médical.

## Panneau « Simuler un état »

(Onglet Alarmes, prototype uniquement) : bracelet 4.0/5-MG, connecté/hors ligne, mode Expérimental, permission alarmes exactes, notifications (non vérifié/accordées/refusées), source du besoin (14 nuits, défaut 8 h, extrême 11 h).

## Inconnues

Seuil « horaire irréaliste » · marge d'amélioration configurable · latence d'endormissement · source du réveil recommandé (médiane récente ?) · lien secours ↔ réveil · permission de notification · affichage de la carte « Ce soir » sur Accueil/Sommeil (hors périmètre de ce prototype).
