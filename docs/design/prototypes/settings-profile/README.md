# Prototype · Paramètres, Profil et unités, Appareils

Fichier : [`index.html`](index.html), autonome (HTML/CSS/JS natifs, sans CDN, sans réseau, sans stockage). Ouvrir directement dans un navigateur, viewport 360 à 430 px. Recharger remet tout à zéro. Valeurs entièrement fictives.

Sources lues : `ANDROID_REDESIGN_BOARD.md` (§3.2, §3.4, §4.5, §4.6, §7.1 à §7.3), `prototypes/README.md` (contrat), `SettingsScreen.kt` (sections Profil photo, Profil, Unités, Strap), `DevicesScreen.kt`, `AppRoot.kt` (routes `settings`, `devices`), captures WHOOP `device/*.jpg` et `overview/*.jpg`. Rien n'a été compilé ni testé sur appareil.

## Écrans (3)

| # | Vue | Route cible (board) | Hash prototype |
|---|---|---|---|
| 1 | Home des paramètres, par catégories | `settings` | `#/` |
| 2 | Profil et unités (photo, fiche, unités) | `settings/profile` (à implémenter) | `#/profile` |
| 3 | Appareils (statut, batterie, synchro, appairer, retirer) | `devices` | `#/devices` |

## Parcours cliquables

- Home → en-tête « Profil local » ou ligne « Profil et unités » → vue 2 ; X ou Back → home.
- Home → ligne « Sangle et appareils » → vue 3 ; X ou Back → home.
- Vue 3 → ⋮ d'une carte → Rendre active / Renommer / Retirer / Supprimer les données.
- Retirer l'appareil actif → avertissement, case « J'ai compris » → choix d'une nouvelle sangle active (s'il en reste), sinon état « Aucun appareil actif ».
- Vue 3 → Ajouter un appareil → type → recherche simulée (1,6 s) → appareil ajouté.
- Panneau « Simulation » (vue 3, hors interface réelle) : état de liaison, batterie (76 / 22 / 12 / non rapportée), échec de la prochaine synchro.

## Correspondance contrôles → Android

Les destinations « hors proto » affichent seulement un message nommant la route.

### Home

| Contrôle | Effet dans le prototype | Réel / cible Android |
|---|---|---|
| X (en-tête) | message « Retour à Accueil » | `nav.popBackStack()` vers l'écran d'origine (board §3.4) |
| En-tête « Profil local » | vue 2 | `settings/profile` (cible) ; aujourd'hui : section Profil de `SettingsScreen` |
| Profil et unités | vue 2 | idem. Résumé = `âge · taille · poids · système` (valeurs `ProfileStore` + `UnitPrefs`) |
| Sangle et appareils | vue 3 | route `devices` (`Destination.Devices`). Résumé = appareil actif, batterie `live.batteryPct`, état `live.connected` |
| Apparence, Alarmes, Notifications, Données, Santé, Avancé, À propos | message, route nommée | `settings/appearance`, `smart_alarm`, `notifications`, `settings/data`, `settings/health`, `settings/advanced`, `settings/about` |

### Profil et unités

| Contrôle | Fonction réelle | Réf. code |
|---|---|---|
| Choisir / Changer la photo | sélecteur de fichier image local (équivaut à `PickVisualMedia.ImageOnly` → `ProfileAvatarStore.setAvatarFromUri`) | `SettingsScreen.kt` ~l.580 |
| Retirer la photo (visible seulement si une photo existe) | `ProfileAvatarStore.clearAvatar` | idem |
| Âge − / + | `profile.age`, bornes 13 à 100 | `ProfileStore.age` |
| Sexe | `male`, `female`, `nonbinary` (tags `SEX_OPTIONS`) | `ProfileStore.sex` |
| Poids − / + | métrique : pas de 0,5 kg ; impérial : pas de 1 lb, stocké en kg ; bornes 30 à 250 kg | `ProfileStore.weightKg` |
| Taille − / + | métrique : 1 cm ; impérial : 1 po, stocké en cm ; bornes 120 à 230 cm | `ProfileStore.heightCm` |
| Tour de taille − / + | facultatif, « Ajouter » tant que 0 ; premier « + » = 86 cm ; plancher 56 cm ; max 200 ; débloque l'estimation VO₂max | `ProfileStore.waistCm`, `WAIST_SEED_CM` |
| FC max − / + | `hrMaxOverride`, 0 = « Auto · 208 − 0,7 × âge (Tanaka) » | `ProfileStore.hrMaxOverride`, `Zones.hrMaxTanaka` |
| Système de mesure | `NoopPrefs.setUnitSystem` (Métrique / Impérial), affichage seulement | `SettingsScreen.kt` ~l.841 |
| Température | Auto / °C / °F, `NoopPrefs.setTemperatureUnit` | idem |
| Échelle d'Effort | 0–100 ou 0–21, `UnitPrefs.setEffortScale` | idem |

Les unités ne changent que l'affichage ; les valeurs restent stockées en SI. L'encart « Aperçu » est une aide du prototype, pas un composant existant.

### Appareils

| Contrôle | Effet simulé | Fonction réelle |
|---|---|---|
| Synchroniser maintenant | simule un transfert ; activé seulement si appareil actif ET connecté ET lié ET pas déjà en synchro ; devient « Réessayer » après échec | À implémenter (board §4.6 point 2) : même garde que `HealthScreen.SyncStatusSection` (`connected && bonded && !backfilling`) |
| Relancer la recherche | recherche 1,8 s puis reconnexion | `requestScan()` (aujourd'hui dans la section Strap de `SettingsScreen`) |
| Déconnecter | coupe la liaison, l'appareil reste appairé | `vm.disconnect()` (idem) |
| ⋮ Rendre active | confirmation, une seule sangle active à la fois | `viewModel.setActiveDevice` |
| ⋮ Renommer | change le nom affiché dans NOOP seulement | `viewModel.renamePairedDevice` (pas `vm.ble.renameStrap`) |
| ⋮ Retirer | confirmation destructive | `viewModel.archivePairedDevice` : données conservées ; si c'était l'appareil actif et qu'il en reste, `PickActiveDialog` |
| ⋮ Supprimer les données (appareils retirés) | seconde confirmation, case à cocher | `viewModel.deletePairedDeviceData` |
| Ajouter un appareil | feuille type → recherche | `AddDeviceWizard` ; le prototype ne reproduit pas ses branches |

## « Appairer » et « dissocier » : vocabulaire

- **Appairer** = « Ajouter un appareil » (`AddDeviceWizard`) et « Relancer la recherche ». Ne remplace pas la sangle active (contrairement au libellé de la capture WHOOP « remplacera tous les appairages »).
- **Dissocier** n'existe pas tel quel dans NOOP. Le plus proche est **Retirer** (archive : plus de connexion, données gardées). La capture WHOOP « Désappairer l'appareil » est reprise comme idée seulement. Le prototype n'affirme pas que « Retirer » désappaire la sangle côté Bluetooth du téléphone : non prouvé.
- **Déconnecter** ≠ **Retirer** ≠ **Supprimer les données**. Trois niveaux, trois confirmations croissantes (aucune, simple + case si actif, double).

## Avertissement de retrait (appareil actif)

Texte : NOOP cesse de se connecter, données conservées (fidèle à `ConfirmDialog` « Remove this device? »), plus : liste de conséquences (liaison coupée, plus de synchro/batterie/état, scores dépendant de nouvelles nuits figés, choix d'une autre sangle ensuite). La case « J'ai compris » et la liste de conséquences sont une **proposition de design à valider**, absente du code actuel. Le bouton danger utilise `statusCritical`.

## États montrés

- Valeur / absent : tour de taille « Ajouter » (absent) vs valeur ; FC max « Auto » vs manuelle.
- Appareil : liée et connectée, liée non connectée, non appairée, connectée en cours d'appairage (strapStatusTitle), recherche en cours, aucun appareil actif, retiré (dimmé).
- Batterie : valeur avec mot (Correcte / Faible / Très faible, seuils 30 et 15 % de `batteryTone`), non rapportée (« — »), jamais 0 % par défaut.
- Synchro : en cours (« n paquets reçus », `syncChunksThisSession`), terminée, sangle non connectée, échec avec Réessayer. L'heure affichée est « dernière synchronisation terminée » seule, avec la mention qu'elle ne prouve pas l'arrivée d'une nuit (board §4.1 B).
- Pas d'état Chargement / Calibration / Périmé : non pertinents ici.

## Décisions

- Home en 4 catégories (Moi, Appareils et alarmes, Données et santé, Application) selon la liste 0 à 9 de board §4.5. Le résumé de valeur de chaque ligne est fictif sauf ceux calculés (profil, appareil).
- Un seul propriétaire fonctionnel : tout ce qui touche la sangle (appairer, retirer, synchroniser, déconnecter, relancer la recherche) vit dans la vue Appareils. La home n'a qu'un résumé qui y renvoie, sans bouton d'action (board §3.3). Re-scan et Disconnect sont déplacés ici depuis `SettingsScreen` : **à implémenter**.
- Appareil actif unique ; en changer passe par confirmation.
- Cibles 48 px, états portés par un mot en plus de la couleur, `aria-label` sur les contrôles icône, Échap ferme les dialogues, focus rendu après chaque action.
- Dessin natif propre : palette board (`#121518`, `#25292C`, `#60A0E0`…), pas de logo ni de wordmark WHOOP ; la capture « Diffuser la FC » n'est pas reprise (autre écran, voir board §7.4).
- Texte sur bouton principal : encre foncée `#0E1115` sur `accent` (contraste), alors que le code actuel met un libellé blanc : **à valider**.

## Inconnues et écarts à signaler

- **Nom** : pas de champ nom/prénom dans `ProfileStore`. Le board mentionne un prénom dans l'en-tête de Settings, mais le code n'en a pas. Non reproduit, indiqué dans l'écran. Décision produit à prendre.
- **Âge** : c'est un entier 13–100, pas une date de naissance.
- **FC max** : dans le code, « + » depuis Auto passe à 1 bpm. Le prototype part de la valeur Auto (proposition, **à valider**).
- **Échelle d'Effort 0–21** : la conversion n'est pas simulée.
- **Nom Bluetooth de la sangle** (`vm.ble.renameStrap`, WHOOP 4.0 uniquement, redémarrage de la sangle) : non inclus. Cohabite avec « Renommer » local ; à placer dans Appareils.
- Calibration des pas, Doze/optimisation batterie, « Garder connecté en arrière-plan » et « Capture VFC continue » (section Strap actuelle) : non repris ; à répartir (Appareils ou Avancé).
- Signal (`SignalBars`), firmware réel, capacités détaillées par modèle : simplifiés ou fictifs (FW « démo-1.0 »).
- Libellés FR proposés, à passer par `tr(...)` ; le code actuel les a en anglais.
- La formulation « scores figés » dans l'avertissement est une conséquence déduite, non vérifiée sur appareil.
- Prototype non testé sur appareil ni dans un navigateur automatisé : seulement vérification de syntaxe JS et rendu simulé de toutes les vues et dialogues.
