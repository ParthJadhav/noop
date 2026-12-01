# Prototype · Intégrations (Appareil, Sources, Dossier fusionné)

Fichier : [`index.html`](index.html) (HTML/CSS/JS natifs, sans réseau ni CDN, ouvrable en double-clic, mobile d'abord 360–430 px, thème sombre uniquement).

**Statut : maquette.** Aucune donnée n'est réelle, aucune permission Android n'est demandée, aucun fichier n'est lu. L'état simulé est gardé dans `localStorage` (navigateur seulement, jamais envoyé) ; « Réinitialiser » est dans le panneau de démo en bas de page. Référence produit : `ANDROID_REDESIGN_BOARD.md` §3.3, §4.6, §7, §8 ; contrat : `prototypes/README.md`. Horloge fixée au 1 déc. 2026, 08:12.

## Vues (3) et parcours cliquables

| Vue | Ce que l'on peut faire |
|---|---|
| **Appareil** (`devices`) | Lire connexion, batterie, trois faits de synchro distincts ; **Synchroniser maintenant** (simulé : progression, puis succès ou échec) ; menu d'actions, retrait avec confirmation ; changer de scénario dans le panneau de démo. |
| **Sources** (`data_sources`) | Health Connect : autoriser (fenêtre système simulée : Autoriser/Refuser), importer, vérification périodique + délai 6/12/24 h, partage en retour (autorisation d'écriture simulée), retrait des autorisations. Apple Santé : choisir un export fictif (valide ou non reconnu), retirer les données importées (confirmation). |
| **Dossier fusionné** (`fused_record`) | Choisir le jour (1 déc. / 28 nov.) ; voir la meilleure valeur par métrique avec provenance et accord ; toucher une ligne « Sources divergentes » pour comparer. Le dossier **se recalcule** selon l'état des sources de l'onglet Sources. |

Le panneau de démo propose 8 scénarios d'appareil : connectée avec nuit, aucune nuit détectée, données anciennes, non connectée, jamais synchronisée, échec, appairage, batterie non rapportée ; plus « la prochaine synchro échoue » et « Health Connect non installé ».

## Correspondance contrôle → Android

| Contrôle (maquette) | Équivalent Android réel | Statut |
|---|---|---|
| Synchroniser maintenant | Offload BLE ; garde du board : `connected && bonded && !backfilling`. Hors garde, un texte d'aide remplace le bouton (pas de bouton mort). | Garde et carte Synchronisation sur `devices` : **À implémenter** (le board déplace `HealthScreen.SyncStatusSection` vers `devices`). |
| Trois faits (dernière synchro terminée / données jusqu'à / nuit détectée) | `LiveState.lastSyncAt` ; `repo.latestHrSampleTs(...)` (candidat, **À valider**) ; session de sommeil. Fonction pure `resolveNightSync` prévue §9.2. | **À implémenter** |
| Batterie « — » si inconnue | `DeviceCard` ne montre `BatteryTube` que si `liveBatteryPct != null`. | Existant (le « — » explicite est un ajout) |
| Pastille Active · Live / Appairage / Hors ligne | `StatePill` de `DeviceCard` (Active · Live, Active, Paired, Removed). « Appairage » et « Hors ligne » sont des libellés proposés. | Partiel |
| Menu ⋮ · Retirer cet appareil… | `DeviceActionsMenu`, `ConfirmDialog` (retrait : données conservées). Ici non exécuté. | Existant |
| Ajouter un appareil | `AddDeviceWizard`. Non reproduit. | Existant |
| Autoriser et importer (Health Connect) | `startHealthConnect()` : `getGrantedPermissions()` puis `hcPermissionLauncher` (lecture), puis `HealthConnectImporter.import`. Refus : toast « Health Connect access not granted ». | Existant |
| Vérifier périodiquement + 6/12/24 h | `vm.setHcAutoSync`, `vm.setHcSyncHours`, `hcLastSync`. Actif **à l'ouverture de NOOP** seulement (commentaire du code : pas de worker d'arrière-plan). L'activer lance `startHealthConnect()`. | Existant |
| Partager en retour | `vm.setHcWriteback`, `startWriteback()`, `HealthConnectWriter.PERMISSIONS` (+ `EXERCISE_PERMISSIONS`). Un refus remet l'interrupteur sur off. | Existant |
| Gérer les autorisations dans Health Connect | **Aucun équivalent dans NOOP** : la révocation se fait dans les réglages système. | Maquette (à documenter, pas à coder) |
| Health Connect non installé | `HealthConnectImporter.sdkStatus(...)` ≠ `SDK_AVAILABLE` → note « Health Connect isn't set up… ». | Existant |
| Choisir un export Apple Santé | `appleImportLauncher` (`OpenDocument`) → `AppleHealthImporter.importExport`. Succès/échec : toast du `ImportSummary`. | Existant |
| Retirer les données importées | `confirmDeleteApple` → `vm.deletePairedDeviceData("apple-health")`, puis recomptage. | Existant (bouton visible seulement si importé) |
| Ligne « Sources divergentes » → comparer | `FusedMetricRow` / `ConflictCompareDialog` (`AgreementState.CONFLICT` seulement ; les autres lignes ne sont pas cliquables). | Existant (écran sans I/O : prend un `FusedRecord` déjà résolu) |

## Données → source dans le code

| Affiché | Source Android |
|---|---|
| Comptes WHOOP / Apple / Health Connect | `repo.days("my-whoop")`, `repo.workouts(...)`, `repo.appleDaily("apple-health"\|"health-connect", ...)` |
| Fusion : valeur gagnante, raison, accord | `FusionResolver`, `MetricArbitrationPolicy.reason/tolerance` |
| Tolérances d'accord utilisées par la maquette | **Réelles**, lues dans le code : FC repos ±3/±8 bpm, VFC ±8/±20 ms, SpO₂ ±2/±4 %, sommeil ±20/±60 min, pas ±10/±30 %. |
| Libellés de raison | Traduits de `MetricArbitrationPolicy.reason` (« counts directly », « best stager », « phone sleep buckets », « direct sensor »…). |
| Ordre de priorité des sources dans la maquette | **Inventé** pour la démo (sangle d'abord, sauf SpO₂ et pas). Le vrai ordre est `MetricArbitrationPolicy.tier(...)`, non relu en entier. |
| Valeurs de santé, comptes, firmware, erreurs | **Fictifs.** |

## Permissions et consentements

| Source | Permission Android | Modèle de la maquette |
|---|---|---|
| WHOOP (BLE) | Permissions Bluetooth gérées ailleurs (appairage). Rien ici. | Aucun consentement dans la vue Sources. |
| Health Connect, lecture | Permissions de lecture Health Connect (`HealthConnectImporter.PERMISSIONS`). | Fenêtre système simulée ; états **Autorisée (lecture)** / **Non autorisée**. |
| Health Connect, écriture | `HealthConnectWriter.PERMISSIONS` + `EXERCISE_PERMISSIONS`, demandées uniquement à l'activation. | Fenêtre simulée ; état « Écriture autorisée / non autorisée ». |
| Apple Santé | **Aucune** : fichier choisi par l'utilisateur (SAF). | Pas de pastille Autorisée/Non autorisée ; seulement **Importé / Rien d'importé**. |

## États montrés

Chargement : non représenté (écrans réels : « Counting… », `DataPendingNote`). Valeur / zéro : valeurs présentes ; aucun zéro réel utilisé. Absent : batterie « — », données « — », « jamais ». Périmé : « Données anciennes », import Apple arrêté au 28 nov. Importé vs calculé : pastilles Importé, provenance par ligne. Erreur : échec de synchro (avec texte), import non reconnu, accès refusé. Calibration : non pertinente ici.

## Garde-fous d'honnêteté appliqués

- Jamais « à jour », « nuit synchronisée » ni coche verte déduits de la seule fin de synchro : trois lignes séparées, et le message d'état exige une nuit détectée pour la pastille verte.
- Pas de promesse de synchro automatique : Health Connect = vérification **à l'ouverture de NOOP** si le délai est dépassé, texte explicite « pas de tâche en arrière-plan » ; Apple Santé = instantané, texte explicite « pas de synchro ».
- Pas de « connexion » Apple Santé sur Android : c'est un import de fichier.
- Un échec de synchro n'affiche aucune fraîcheur de données.
- Local seulement : aucun appel réseau, aucune API serveur, aucune donnée sortante.

## Inconnues et à valider

- Quel horodatage fait foi pour « Données jusqu'à » (`latestHrSampleTs` ou autre) : **À valider** (board §4.1 B).
- Seuil « données anciennes » (maquette : écart > 2 h entre fin de synchro et dernière donnée) : choix de démo, **À valider**.
- Textes d'erreur : fictifs ; les vrais messages (`lastSyncError`) n'ont pas été relus ici.
- Les sources secondaires (Nutrition CSV, Xiaomi, musculation, GPX/FIT, Oura/Fitbit/Garmin, partage de FC) ne sont pas dans ces 3 vues (max 3 écrans).
- Pas de capture réelle, de build, de test TalkBack, de police 130/200 % ni de mode clair. Libellés FR proposés, non relus ; clés `tr()` à créer. Non montré : bouton X de l'en-tête enfant (`ChildScreenScaffold`, board §3.4).
