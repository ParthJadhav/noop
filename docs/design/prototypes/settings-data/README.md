# Prototype — Données, Sources, Sauvegarde et restauration

Fichier : [`index.html`](index.html) (HTML/CSS/JS natifs, sans réseau ni CDN, ouvrable en double-clic). Mobile d'abord, 360–430 px, thème sombre (tokens `DarkTokens` du board §2.3). Textes en français ; données **toutes fictives** (dates, noms de fichiers, comptes). **Aucun fichier n'est lu ni écrit** : les sélecteurs Android, permissions Health Connect et résultats d'import/restauration sont simulés. Le thème clair « Warm Paper » n'est pas décliné.

Référence : [`ANDROID_REDESIGN_BOARD.md`](../../ANDROID_REDESIGN_BOARD.md) §3.2–3.3, §4.5–4.6, §7.1–7.3 ; code `SettingsScreen.kt`, `DataSourcesScreen.kt`, `BackupSyncScreen.kt`, `BackupSync.kt`, `data/DataBackup.kt`, `data/BackupSettings.kt`, et `docs/PROJECT_REBOOT.md` (lignes « Android backup restore », « Open export/restore crash durability »).

## Écrans (3 vues, barre de navigation du prototype en haut, hors application)

| Vue | Route cible | Rôle |
|---|---|---|
| 1 · Données | `settings/data` (**À implémenter**, aujourd'hui sections dans `SettingsScreen`) | Liste hiérarchisée : Importer → Exporter → Sauvegarder et restaurer, plus la carte « Ce que NOOP ne fait pas ». |
| 2 · Sources | `data_sources` (**Existant**, `DataSourcesScreen`) | Health Connect (sans fichier) puis 7 imports par fichier. Le bloc `.noopbak` est remplacé par un lien. |
| 3 · Sauvegarde | `backup_sync` (**Existant**, `BackupSyncScreen`) | Dossier, sauvegarde auto, « Sauvegarder maintenant », restauration, export `.noopbak`. **Seul** endroit où l'on restaure. |

Un panneau repliable « Prototype · simuler des états » (bas de chaque vue) force : dossier (aucun / choisi / accès perdu), contenu du dossier (4 sauvegardes / vide), résultat de sauvegarde, résultat de restauration (6 cas), Health Connect (absent / permission / refusée), export CSV. Ce panneau n'est pas de l'UI produit.

## Parcours cliquables

1. **Restaurer** : vue 3 → Restaurer depuis une sauvegarde… → liste (récentes d'abord) → **confirmation** → progression bloquante → redémarrage simulé ou erreur. Sans dossier, dossier inaccessible ou vide : bascule sur le sélecteur de fichier (types limités). Les fichiers d'exemple « Mac/iOS » et « endommagé » forcent leur erreur.
2. **Sauvegarder** : choisir un dossier (sélecteur SAF simulé, dont un dossier « synchronisé » → avertissement) → Sauvegarder maintenant → succès ou échec + Réessayer. Auto-backup désactivé par défaut et grisé sans dossier.
3. **Importer** : chaque carte ouvre un sélecteur de fichier simulé (fichier valide / invalide) → progression → compte mis à jour ou erreur inline + Réessayer. Health Connect : permission simulée → Autoriser / Refuser. Apple Santé : suppression avec dialogue destructif.
4. **Exporter en CSV** (vue 1) : dialogue d'information → « Enregistrer sous » simulé → résultat.
5. **X** (haut gauche) : enfant → parent (`popBackStack`) ; désactivé et message pendant une opération (`busy`, §7.2 « à valider »).

## Correspondance boutons → routes / appels réels

| Contrôle prototype | Destination / appel Android | Statut |
|---|---|---|
| X, vue 1 | retour `settings` | À implémenter (`navigateChild`, board §3.4) |
| Ligne « Sources de données » | route `data_sources` | Existant |
| Ligne « Sauvegarde et restauration » | route `backup_sync` | Existant |
| Exporter en CSV | `ActivityResultContracts.CreateDocument("application/zip")` → `WhoopCsvExporter.exportZip(context, uri, repo)` (nom proposé `noop-export-<date>.zip`) | Existant dans `SettingsScreen` ; la ligne dans `settings/data` est **À implémenter** |
| Importer Health Connect | `startHealthConnect()` → `hcPermissionLauncher` (`HealthConnectImporter.PERMISSIONS`) → `runImport { HealthConnectImporter.import(...) }` | Existant |
| Toggle sync périodique | prefs auto-sync HC ; l'activer déclenche `startHealthConnect()` | Existant (l'intervalle « Every » n'est pas montré) |
| Toggle « Partager en retour » | permissions d'écriture `HealthConnectWriter.PERMISSIONS (+ EXERCISE_PERMISSIONS)` → `vm.writebackHealthConnectNow()` | Existant |
| Importer WHOOP / Apple / Nutrition / Xiaomi / Force / GPX-TCX-FIT / Oura-Fitbit-Garmin | `OpenDocument` → `runImport { WhoopCsvImporter.importZip / AppleHealthImporter.importExport / NutritionCsvImporter.importCsv / XiaomiBandImporter.importExport / … / WearableExportImporter.importExport }` | Existant |
| Supprimer données Apple Santé | `AlertDialog` `confirmDeleteApple` → `vm.deletePairedDeviceData("apple-health")` | Existant |
| Choisir / Changer de dossier | `OpenDocumentTree` + `takePersistableUriPermission` + `BackupSyncPrefs.setTreeUri` + `BackupSync.reschedule` | Existant |
| Toggle sauvegarde auto | `BackupSyncPrefs.setAutoEnabled` + `BackupSync.reschedule` (défaut off, `keepCount` = `DEFAULT_KEEP` 10) | Existant |
| Sauvegarder maintenant | `BackupSync.backupNow(context)` (IO) ; échec → toast existant | Existant |
| Restaurer depuis une sauvegarde | `BackupSync.listSnapshotDocs(context, tree)` (récentes d'abord) ; vide → `pickRestoreFile` (`RESTORE_MIME_TYPES`) | Existant |
| Dialogue de confirmation | `pendingRestore` → `runRestore(uri)` → `DataBackup.importFrom` ; `NeedsRestart` / `Failed(message, restartRequired)` | Dialogue existant ; contenu enrichi **À implémenter** |
| Exporter un fichier `.noopbak` | `CreateDocument("application/octet-stream")` → `DataBackup.exportTo(context, uri)` | Existant ailleurs (Settings et Sources) ; **déplacé ici, À valider/implémenter** |

## États montrés

Aucun dossier · dossier choisi · accès perdu (erreur) · sauvegarde jamais faite / datée · occupé (barre indéterminée + contrôles désactivés) · dossier vide · import jamais fait / importé / en cours / erreur · Health Connect absent / permission à accorder / refusée / importé · restauration refusée (4 messages « données intactes »), échec après fermeture de la base (redémarrage de récupération), succès (redémarrage). La couleur n'est jamais seule : chaque état porte un mot.

## Confirmation de restauration (choix de design)

Titre « Remplacer toutes les données de ce téléphone ? », carte factuelle (fichier, date, âge des données actuelles), puis **5 conséquences** vérifiables dans le code :

1. Tout est remplacé (base Room unique).
2. Ce qui est plus récent que la sauvegarde est perdu.
3. Profil/unités restaurés : uniquement la liste blanche `BackupSettingsCodec.WHITELIST` (âge, sexe, poids, taille, tour de taille, FC max, unités, échelle d'effort).
4. Sangle mise en pause (`pauseForDatabaseMaintenance`), puis redémarrage auto (`AppRestart.relaunch`).
5. Copie de secours **temporaire** (`.import-bak`) : sert à revenir en arrière si ça échoue, **supprimée après succès** (`rollbackFile.delete()`), donc pas d'annulation ensuite.

Garde-fous : le bouton par défaut/focus initial est « Annuler, ne rien changer » ; « Remplacer mes données » (`statusCritical`) reste désactivé tant que la case « Je comprends… » n'est pas cochée ; Back/Échap = annuler, jamais confirmer. Option « Sauvegarder les données actuelles d'abord » si un dossier est utilisable. Case à cocher et sauvegarde préalable : **À implémenter** (le dialogue actuel n'a que Remplacer/Annuler).

## Contraintes de sécurité et de code respectées

- **Aucune sauvegarde complète partagée par défaut** : pas de dossier, pas d'auto-backup (off), pas de menu « Partager » ; seuls `CreateDocument` / `OpenDocumentTree` initiés par l'utilisateur. La carte « Ce que NOOP ne fait pas » et l'avertissement « dossier synchronisé » rappellent que `.noopbak` et le CSV contiennent toutes les données de santé et que seule l'appli de sync tierce les enverrait.
- Un seul propriétaire de la restauration (`backup_sync`) ; l'import `.noopbak` de `SettingsScreen`/`DataSourcesScreen` (sans confirmation aujourd'hui, board §7.3) est remplacé par un lien. Le prototype n'expose donc plus d'import direct.
- Restauration bloquante pendant l'écriture (§7.2, à valider) ; X désactivé.
- Messages d'erreur d'origine du code : `"Your current data is untouched"` (fichier endommagé, schéma incompatible), rejet des bases Mac/GRDB, `"The strap is still disconnecting"`, `"Restore failed … Reloading NOOP to recover"`. Les formulations FR sont des **propositions** ; dans le code ces messages sont aujourd'hui en anglais en dur, hors `tr()`.
- Aucune donnée santé, aucune requête réseau, aucun stockage navigateur.

## Décisions et inconnues

- **Réalité du rollback** : le board a été corrigé pour dire que `.import-bak` est un rollback temporaire, supprimé après restauration réussie. Le prototype montre cette limite et propose une sauvegarde exportée préalable pour garder une copie durable.
- La liste de sauvegardes montre nom + date + « il y a… » ; la **taille** n'est pas affichée car `SnapshotDoc(name, uri, timeMs)` ne la porte pas. Un fichier nommé à la main affiche la date du fichier (#852).
- Durée et ordre exact des étapes de progression : illustratifs ; `importFrom` n'expose pas de progression. La durabilité des renommages d'une restauration interrompue reste un **gate ouvert** (`PROJECT_REBOOT.md`), non prouvé sur appareil.
- Textes d'erreur d'import par source, noms de fichiers, comptes et dates : fictifs/propositions (les importeurs réels n'ont pas été relus ligne à ligne).
- Non couverts ici : Partage de FC (`HrBroadcaster`, autre lot), intervalle d'auto-sync HC, export de debug planifié, `TrendsReportExportSection`, rétention `keepCount` réglable (fixe à 10), thème clair, TalkBack réel.
- Non vérifié : rendu sur appareil ou navigateur ; seule la syntaxe JS a été contrôlée (`node --check`). Pas de test Compose.
