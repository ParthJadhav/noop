# Prototype — Coach, Support, Notifications

`index.html` : fichier autonome (HTML/CSS/JS natifs, aucune ressource externe, aucun appel réseau, aucune donnée réelle). Ouvrir directement dans un navigateur ; viewport conçu pour 360–430 px. Une barre « prototype » en haut (hors application) bascule entre les 3 vues ; chaque vue a un panneau repliable « États du prototype ».

Sources lues : `docs/design/ANDROID_REDESIGN_BOARD.md` (§2, §3, §8), `prototypes/README.md` (contrat), `CoachScreen.kt`, `CoachViewModel.kt`, `ai/AiCoach.kt`, `ai/AiProvider.kt`, `SupportScreen.kt`, `NotificationsSettingsScreen.kt`, `notif/ScheduledReportNotifier.kt`, `AppRoot.kt` (`Destination`), `AndroidManifest.xml`.

## Routes

| Vue | Route Android | Parent (X/Back, board §3.2/§3.4) | Statut |
|---|---|---|---|
| Coach | `coach` → `CoachScreen(coachViewModel)` | origine (Plus > Comprendre) | Existant |
| Support | `support` → `SupportScreen()` | origine (Plus > Réglages & aide ; cible : Réglages > À propos) | Existant |
| Notifications | `notifications` → `NotificationsSettingsScreen(viewModel)` | origine (Plus > Réglages & aide ; ligne dans Réglages) | Existant |

Le X de chaque vue est simulé (toast « popBackStack ») ; c’est la règle de navigation enfant du board.

## Ce qui est réellement disponible

### Coach
- **Réalité du code** : ce n’est pas une consultation hors ligne mais un chat avec un fournisseur choisi par l’utilisateur (OpenAI, Anthropic, ou serveur « Custom » compatible OpenAI, local possible). Clé API facultative pour Custom. Le manifeste déclare `INTERNET` pour ce Coach et l'app vérifie aussi les releases GitHub sur demande dans `UpdateCheck`. Le partage de contexte santé au fournisseur ne se fait qu'après action de l'utilisateur.
- Existant et montré : choix du fournisseur, modèle, clé masquée, URL (Custom), bouton Enregistrer/Connecter, pastille fournisseur · modèle, Déconnecter, **consentement « Laisser le coach utiliser mes données » (désactivé par défaut ; le retirer efface la conversation)**, instructions du coach modifiables + rétablir, 4 suggestions, composeur, erreurs (clé refusée, limite, serveur ; paraphrasées de `httpError`), note de confidentialité, garde « HTTP en clair seulement pour réseau local/privé ».
- Contenu envoyé avec consentement (d’après `buildContext`) : tableau des 14 derniers jours (charge, effort, rest, VFC, FC repos), moyennes 30 j, SpO₂/respiration/temp. cutanée/pas/énergie, ligne de stress (Baevsky) du jour. L’aperçu du prototype en montre un **exemple fictif**, étiqueté comme tel.
- **Aucune réponse IA n’est inventée** : l’envoi affiche une bulle « Simulé » expliquant que rien n’est parti et ce qui le serait.
- Non montré / inconnu : second consentement `NoopPrefs.coachSignals` (signaux sur l’appareil) — existe en préférence, emplacement UI non retrouvé ; liste live des modèles, « Custom… », rendu Markdown des réponses, indicateur « réflexion ».
- Ajouts de design (**À valider**) : aperçu de ce qui serait partagé, pastille d’état du consentement, confirmation avant Déconnecter et avant Rétablir (le code actuel n’en a pas).

### Support
- Existant : « Page du projet » (texte `github.com/MatB57/noop`, **sans bouton ni lien dans le code actuel**), « Construit sur » (`my-whoop`, `goose`, sans URL définie), avertissement de non-affiliation / non médical.
- Aucun e-mail, FAQ ni documentation n’est défini : l’écran le dit explicitement (« Non défini »). Des écrans d’aide existent ailleurs (`HowNoopWorksScreen`, `ScoringGuideScreen`, `ConnectionHelp`) ; leur routes et liens depuis Support n’ont pas été vérifiés.
- **Simulé / À valider** : boutons « Ouvrir » et « Copier l’adresse » ; états d’erreur (aucun navigateur, hors ligne, copie refusée) avec Réessayer.

### Notifications
- Existant : interrupteur général « Alertes au poignet » (désactivé par défaut), pastille sangle (connectée/au repos/non connectée), compteur d’apps, Test vibration (actif si sangle appairée), note d’accès aux notifications (`ACTION_NOTIFICATION_LISTENER_SETTINGS`), carte Appels (téléphone avec permission `READ_PHONE_STATE`, VoIP, motif), catalogue d’apps par catégorie (Gmail, Outlook, WhatsApp, Messages, Slack, Telegram, Teams, Zoom, Calendrier) avec motif Simple/Double/Triple/Long et test, « Seulement si porté » (activé par défaut), « Toutes les autres apps », Heures calmes (22:00–07:00 par défaut, peut franchir minuit), Bilan du matin et Résumé après séance (téléphone, désactivés par défaut, après synchro).
- **Fréquence** (carte « Fréquence résumée », ajout de design) : alerte poignet = une par notification reçue ; bilan du matin = au plus 1/jour ; résumé séance = 1 par nouvelle séance synchronisée. Déduit de `ScheduledReportPolicy`.
- Non couverts car hors de cet écran : notifications de batterie, maladie, inactivité, alarme intelligente (classes dans `notif/`) ; leurs réglages sont ailleurs ou inconnus.
- Inconnu : les heures calmes ne s’appliquent-elles qu’aux alertes poignet (le texte du prototype le suppose, **À valider**). Permission `POST_NOTIFICATIONS` : parcours de demande non montré. Les valeurs de l’exemple de bilan sont fictives.
- Les réglages sont conservés en mémoire de page seulement (l’app réelle : `NotifPrefs` / `NoopPrefs`).

## Correspondance des actions

| Contrôle | Effet dans le prototype | Équivalent Android |
|---|---|---|
| Sélecteur fournisseur / modèle / URL / clé / Enregistrer | Valide les champs ; passe à l’état connecté, clé effacée | `vm.selectProvider`, `selectModel`, `setCustomBaseUrl`, `saveKey` / `connectCustom` |
| Déconnecter (confirmation) | Efface conversation, retour à la connexion | `vm.disconnect` |
| Interrupteur consentement | Efface la conversation, change l’aperçu | `vm.setConsent` |
| Instructions / Rétablir | Édition locale | `setSystemPrompt` / `resetSystemPrompt` |
| Suggestions, Envoyer | Remplit le champ ; ajoute bulle utilisateur + bulle « Simulé » | `vm.send` (réseau réel) |
| Erreur simulée | Affiche le texte d’erreur | `vm.error` |
| Ouvrir / Copier (Support) | Toast simulé | Non implémenté (À valider) |
| Interrupteurs de notifications, motif, heures | État local | `NotifPrefs.*`, `NoopPrefs.setMorningReportEnabled` / `setPostWorkoutReportEnabled` |
| Test vibration / ▶ | Toast ; désactivé si sangle non connectée | `vm.buzz(loops)` |
| Ouvrir l’accès aux notifications | Toast simulé | `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` |
| Simuler un refus de permission | Affiche l’erreur Téléphone | Refus de `READ_PHONE_STATE` |

## États montrés
Coach : non connecté, connecté, consentement off/on, vide, conversation simulée, erreurs (clé, limite, serveur, hors ligne, URL invalide), valeur absente (« — ») distincte de zéro dans l’aperçu. Support : normal, trois erreurs + réessayer, contenu « non défini ». Notifications : master off (contenu atténué), accès non accordé/accordé, trois états de sangle, permission refusée.

## Décisions et limites
- Texte FR source de copie à passer par `tr()` ; libellés proposés, **À valider**.
- Couleurs = tokens du board (graphite `#121518`, cartes `#25292C`, accent `#60A0E0`). Contraste non mesuré.
- Marges 16 px, cibles ≥ 44–48 px (certaines chips à 44 px : à porter à 48 dp en Compose).
- Non testé sur appareil ni dans un navigateur de façon automatisée ; seule la syntaxe JavaScript a été vérifiée.
