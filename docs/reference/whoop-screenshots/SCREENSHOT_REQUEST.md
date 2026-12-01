# Checklist de captures WHOOP manquantes

Objectif : demander uniquement les écrans qui ne figurent pas parmi les 34 captures rangées dans ce dossier et qui aideraient à concevoir NOOP. Les écrans sommeil, tendances sommeil, planificateur, santé à long terme et appareil déjà présents ne sont pas à refaire.

## Repères observés dans les captures

La barre basse visible porte les libellés `Accueil`, `Santé`, `Communauté`, `Plus`. `AUJOURD'HUI` est un titre de période, pas un onglet visible. Depuis Accueil, on voit les anneaux `SOMMEIL`, `RÉCUPÉRATION`, `EFFORT`, un avatar en haut à gauche et, en faisant défiler, `AJOUTER UNE ACTIVITÉ`, `COMMENCER ACTIVITÉ`, `SOMMEIL DE CE SOIR` et `MON JOURNAL`.

Le dossier `sleep-trends/` contient 8 captures, mais seules 5 montrent des tendances de sommeil hebdomadaires. Les trois images `20260804_103427`, `20260811_132833` et `20260811_132845` sont des graphiques de fréquence cardiaque sur la journée, en paysage. Aucun titre, onglet ou chemin ne prouve que les tendances de sommeil se trouvent dans un onglet distinct nommé `Tendances`. Pour les demandes Tendances ci-dessous, le premier onglet à ouvrir est donc le `Santé` visible; tout chemin après son écran initial est **à confirmer**.

`recovery/20260811_133138_recovery.jpg` montre un moniteur de stress moyen, pas le détail du score de récupération. Les captures `healthspan/` documentent WHOOP Age et ses facteurs, mais pas le menu d'où cette section s'ouvre.

### Écrans déjà suffisamment couverts

| Section | Captures existantes | Couverture et limite |
|---|---|---|
| Accueil, aperçu journalier | [overview/20260911_132219_overview.jpg](overview/20260911_132219_overview.jpg) | Les anneaux Sommeil/Récupération/Effort, VFC, moniteur de santé et stress sont visibles. Le fil sous « Ma journée » n'est pas cadré. |
| Sommeil, score, facteurs, phases et nuits | [sleep/](sleep/) (12 captures) | Score et facteurs, besoin/régularité, durée, phases, efficacité, stress et vues de plusieurs nuits. Pas de capture P1 sommeil à refaire. |
| Sommeil, tendances hebdomadaires | [sleep-trends/](sleep-trends/) (5 captures) | Besoin/durée, sommeil réparateur, régularité, temps au lit, efficacité et stress. Ne pas redemander ces graphiques. Les trois autres images de ce dossier montrent la fréquence cardiaque sur une journée. |
| Sommeil, planificateur | [sleep-planner/](sleep-planner/) (3 captures) | Heure recommandée, alarme et réglage des heures. Les boutons d'ajout/démarrage d'activité et l'aperçu Mon Journal sont aussi visibles dans [sleep-planner/20260911_132230_sleep_planner.jpg](sleep-planner/20260911_132230_sleep_planner.jpg), mais leurs écrans ouverts ne le sont pas. |
| Appareil | [device/](device/) (2 captures) | État, batterie, synchronisation, réglages avancés, jumelage, micrologiciel et diffusion de fréquence cardiaque. Ne pas refaire ces réglages. |
| WHOOP Age / Healthspan | [healthspan/](healthspan/) (8 captures) | Vue WHOOP Age, rythme de vieillissement, tendances et facteurs. Seul le chemin d'entrée manque. |
| Moniteur de stress | [recovery/20260811_133138_recovery.jpg](recovery/20260811_133138_recovery.jpg) | Vue du moniteur de stress et de sa mesure; ne remplace pas le détail Récupération. |

## Parcours de capture rapide, sans doublons

1. **Accueil :** ouvrir `RÉCUPÉRATION`, puis `EFFORT`, et capturer chaque détail une fois.
2. **Accueil :** depuis la zone déjà visible dans `sleep-planner/20260911_132230_sleep_planner.jpg`, ouvrir `AJOUTER UNE ACTIVITÉ` et `COMMENCER ACTIVITÉ`. Capturer seulement les écrans avant toute validation ou enregistrement.
3. **Accueil :** chercher une activité déjà enregistrée et en ouvrir une seule fiche. Si aucune n'est disponible, noter son absence sans en créer.
4. **Accueil :** toucher l'avatar une fois pour identifier sa destination. Si c'est le profil, capturer le profil; ne pas chercher un second écran de profil depuis Plus.
5. **Santé :** capturer l'écran initial une fois. Ensuite, seulement si des entrées Tendances sont visibles, capturer une tendance Récupération et une tendance Effort/Activité. Si elles n'existent pas ou ne sont pas trouvables depuis cet écran, noter les libellés et s'arrêter.
6. **Sommeil :** aucune nouvelle capture prioritaire. Les détails et tendances sont déjà couverts. Ne pas refaire les vues sommeil.
7. **Plus :** capturer le menu une fois, puis les réglages de l'application s'ils y sont accessibles. Si WHOOP Age y figure, le point d'entrée suffit; ses vues de détail sont déjà couvertes.

Les éléments P2 sont facultatifs et ne sont à prendre qu'après les P1. Cette séquence évite de reprendre les captures déjà classées et n'exige aucune modification de données dans WHOOP.
## À capturer en priorité P1

### Aujourd'hui / onglet Accueil

- [ ] **Détail Récupération (readiness)**  
  **Onglet :** Accueil. **Chemin confirmé :** toucher l'anneau ou le libellé `RÉCUPÉRATION` sur le tableau de bord, visible dans [overview/20260911_132219_overview.jpg](overview/20260911_132219_overview.jpg).  
  **À cadrer :** score complet, facteurs qui le composent, valeurs/unités et texte d'explication ou recommandation.  
  **Variantes / défilement :** capture du haut, puis chaque écran plus bas jusqu'au dernier facteur, avec un petit chevauchement. Fermer la bulle de coaching si elle masque le contenu.  
  **Pourquoi :** les captures actuelles ne montrent que le score synthétique 94 %; la capture du moniteur de stress ne montre pas le détail de récupération nécessaire pour comprendre son modèle de score.

- [ ] **Détail Effort du jour**  
  **Onglet :** Accueil. **Chemin confirmé :** toucher l'anneau ou le libellé `EFFORT`, visible sur le tableau de bord.  
  **À cadrer :** score, jauge/objectif, zones ou intensité et explication de la charge.  
  **Variantes / défilement :** haut du détail et sections inférieures jusqu'à la fin; inclure une activité rattachée seulement si elle apparaît dans ce détail.  
  **Pourquoi :** le seul score d'effort classé est le résumé 0,1 de l'accueil; aucun détail de charge journalière n'est présent. Ne pas refaire les métriques d'effort de WHOOP Age, qui sont des agrégats distincts.

- [ ] **Sélecteur « Ajouter une activité »**  
  **Onglet :** Accueil. **Chemin confirmé :** faire défiler jusqu'au bouton `AJOUTER UNE ACTIVITÉ`, visible dans [sleep-planner/20260911_132230_sleep_planner.jpg](sleep-planner/20260911_132230_sleep_planner.jpg), puis l'ouvrir.  
  **À cadrer :** écran de choix du type d'activité et toute option de date/durée avant validation. Ne pas enregistrer d'activité.  
  **Variantes / défilement :** une capture de l'écran de choix; s'il s'agit d'une longue liste, capturer la liste par segments avec chevauchement.  
  **Pourquoi :** le bouton d'entrée est visible, mais aucun écran de sélection ou d'ajout n'est classé.

- [ ] **Préparation « Commencer une activité »**  
  **Onglet :** Accueil. **Chemin confirmé :** même zone de la page, ouvrir `COMMENCER ACTIVITÉ` dans [sleep-planner/20260911_132230_sleep_planner.jpg](sleep-planner/20260911_132230_sleep_planner.jpg).  
  **À cadrer :** choix d'activité et écran de préparation/suivi juste avant le démarrage. Ne pas démarrer ni enregistrer une séance pour cette capture.  
  **Variantes / défilement :** une capture de chaque écran distinct avant démarrage; si l'écran exige de lancer l'enregistrement pour avancer, s'arrêter à cet écran.  
  **Pourquoi :** le bouton est visible, mais l'écran de préparation de séance n'est pas documenté.

- [ ] **Fiche d'une activité déjà enregistrée**  
  **Onglet :** Accueil. **Chemin partiellement confirmé :** anneau `EFFORT` vers une activité récente; la présence et l'emplacement de cette liste sont **à confirmer**. Sinon, chercher une activité passée depuis `AJOUTER UNE ACTIVITÉ` uniquement si l'application propose un historique, sans créer de donnée.  
  **À cadrer :** une fiche réelle avec type, durée, heure, charge et fréquence cardiaque; carte/itinéraire seulement s'ils existent et après masquage du lieu.  
  **Variantes / défilement :** écran de synthèse puis sections qui ajoutent des métriques distinctes. Si aucune activité enregistrée ou fiche n'est accessible, ne rien créer et noter l'écran vide ou l'absence de fiche.  
  **Pourquoi :** aucune des 34 captures ne montre une séance ou son détail; les activités dans WHOOP Age ne sont pas des fiches d'entraînement.

- [ ] **Profil ouvert depuis l'avatar**  
  **Onglet :** Accueil. **Chemin confirmé jusqu'au contrôle :** toucher l'avatar rond en haut à gauche, visible dans [overview/20260911_132219_overview.jpg](overview/20260911_132219_overview.jpg). La destination après ce toucher est **à confirmer**.  
  **À cadrer :** si cela ouvre un profil ou compte, capturer la page et les sections/commandes disponibles. Masquer nom, courriel, identifiants et données privées. Si le contrôle n'ouvre pas le profil, noter sa destination et arrêter là.  
  **Variantes / défilement :** écran initial, puis une vue des options si elles sont sous la ligne de flottaison; ne pas modifier les valeurs.  
  **Pourquoi :** aucun écran de profil ou de compte ne figure dans le dossier.

### Tendances / onglet Santé

- [ ] **Écran initial de Santé**  
  **Onglet :** Santé. **Chemin confirmé :** toucher `Santé` dans la barre basse visible sur l'écran Accueil.  
  **À cadrer :** premier écran après ouverture, son titre, les rubriques/cartes visibles et la barre de navigation.  
  **Variantes / défilement :** commencer en haut; si la page défile, capturer ses sections une fois, sans ouvrir à nouveau les graphiques de sommeil déjà classés.  
  **Pourquoi :** aucune capture n'identifie ce que contient l'onglet Santé ni s'il correspond aux tendances évoquées. Cette vue permettra de choisir le chemin suivant sans le deviner.

- [ ] **Tendance de récupération sur plusieurs jours, si proposée dans Santé**  
  **Onglet :** Santé. **Chemin après l'écran initial : à confirmer.** Ouvrir une entrée explicitement nommée `Tendances`, `Récupération` ou équivalente si elle est visible; si rien de tel n'apparaît, ne pas chercher dans des menus au hasard et noter les libellés observés.  
  **À cadrer :** évolution sur plusieurs jours du score de récupération ou de ses facteurs (VFC, fréquence cardiaque au repos, fréquence respiratoire), période, unités/légende et valeur sélectionnée si possible.  
  **Variantes / défilement :** une métrique représentative et son détail uniquement si toucher le graphique ouvre un écran distinct. Pas besoin de refaire les captures sommeil.  
  **Pourquoi :** aucun historique de récupération n'est classé; les captures existantes montrent un score journalier et un moniteur de stress, pas une évolution comparable.

- [ ] **Tendance d'effort / activité sur plusieurs jours, si proposée dans Santé**  
  **Onglet :** Santé. **Chemin après l'écran initial : à confirmer.** Suivre seulement une rubrique explicitement liée à `Effort`, `Activité` ou équivalente.  
  **À cadrer :** évolution de la charge sur plusieurs jours, période, unités, et ventilation par activité si l'écran la propose.  
  **Variantes / défilement :** une vue représentative; ne pas refaire une fiche de séance demandée sous Accueil. Si aucune rubrique n'existe dans Santé, noter ce qui est visible sans explorer d'autres menus au hasard.  
  **Pourquoi :** aucune tendance de charge journalière n'est classée; les mesures WHOOP Age ne montrent pas le journal ou la charge quotidienne.

### Sommeil

**Aucune capture P1 à demander.** Le score, les facteurs, les phases, le stress, plusieurs nuits, les tendances sommeil et le planificateur sont déjà documentés. Le premier écran et le chemin d'entrée du sommeil ne sont pas isolés, mais le tableau de bord et l'en-tête `AUJOURD'HUI` montrent suffisamment la relation pour l'audit actuel. Ne pas refaire le détail sommeil.

### Plus / onglet Plus

- [ ] **Page d'accueil Plus**  
  **Onglet :** Plus. **Chemin confirmé :** toucher `Plus` dans la barre basse visible sur [overview/20260911_132219_overview.jpg](overview/20260911_132219_overview.jpg).  
  **À cadrer :** écran initial et tous les groupes/libellés de menu.  
  **Variantes / défilement :** haut de page puis chaque groupe en faisant défiler; garder les titres visibles.  
  **Pourquoi :** seule l'icône de l'onglet est classée; son contenu n'apparaît dans aucune capture.

- [ ] **Réglages de l'application depuis Plus, s'ils y figurent**  
  **Onglet :** Plus. **Chemin après l'onglet : à confirmer.** Ouvrir une entrée explicitement nommée `Paramètres`, `Réglages` ou équivalente si elle apparaît sur la page Plus.  
  **À cadrer :** écran de réglages général et rubriques distinctes pour unités, notifications ou confidentialité, si elles sont proposées. Les réglages de l'appareil WHOOP sont déjà couverts et ne sont pas à refaire.  
  **Variantes / défilement :** capturer la liste sans toucher aux interrupteurs; ouvrir une rubrique seulement si son contenu est utile et distinct. Masquer les données privées.  
  **Pourquoi :** aucun réglage de compte ou de préférences de l'application n'est classé. Si Plus ne contient pas ce menu, noter l'écran de destination ou l'absence d'entrée, sans chercher à l'aveugle.

## Compléments P2, seulement si ces écrans sont accessibles

- [ ] **Fil « Ma journée » sur Accueil**  
  **Chemin confirmé :** Accueil > faire défiler sous les anneaux/cartes.  
  **À cadrer :** cartes et événements du fil, jusqu'à sa fin.  
  **Variantes / défilement :** une capture par écran avec chevauchement; ne pas répéter le tableau de bord supérieur.  
  **Pourquoi :** le titre apparaît au bord inférieur de [overview/20260911_132219_overview.jpg](overview/20260911_132219_overview.jpg), mais pas son contenu. Utile pour distinguer l'aperçu des événements quotidiens.

- [ ] **Détail du Moniteur de santé sur Accueil**  
  **Chemin confirmé jusqu'à la carte :** Accueil > carte `MONITEUR SANTÉ` visible dans le tableau de bord. **Chemin après la carte : à confirmer.**  
  **À cadrer :** écran des indicateurs de santé et leur explication s'il s'ouvre.  
  **Variantes / défilement :** une capture du résumé, puis des détails distincts s'ils existent. Si la carte n'est pas ouvrable, ne pas chercher ailleurs.  
  **Pourquoi :** l'accueil indique seulement « dans la plage, 5/5 indicateurs »; aucun des 34 écrans ne montre les indicateurs eux-mêmes.

- [ ] **Mon Journal de sommeil**  
  **Onglet :** Accueil. **Chemin confirmé jusqu'à la carte :** faire défiler jusqu'à `MON JOURNAL`, visible dans [sleep-planner/20260911_132230_sleep_planner.jpg](sleep-planner/20260911_132230_sleep_planner.jpg). **Chemin après la carte : à confirmer.**  
  **À cadrer :** journal ouvert, questions/habitudes et options de réponse, sans soumettre de réponse personnelle.  
  **Variantes / défilement :** écran initial et suite du formulaire si elle est visible sans validation.  
  **Pourquoi :** l'aperçu hebdomadaire des habitudes est visible, mais pas le questionnaire ni son interface de saisie.

- [ ] **Point d'entrée WHOOP Age / Healthspan**  
  **Onglet :** celui où l'entrée est visible, à identifier parmi Santé ou Plus. **Chemin à confirmer.**  
  **À cadrer :** uniquement la page/menu qui porte le lien vers `HEALTHSPAN` ou `WHOOP AGE`. Ne pas refaire les 8 captures détaillées déjà classées.  
  **Variantes / défilement :** une capture du menu et du libellé; si le chemin n'est pas évident, s'arrêter et noter les onglets consultés.  
  **Pourquoi :** les écrans WHOOP Age sont couverts mais leur emplacement dans la navigation n'est pas visible.

## Consignes de capture

- Capturer en portrait l'écran entier, titre et navigation visibles quand ils existent.
- Fermer la bulle de coaching WHOOP si elle masque une partie de l'écran.
- Pour une page longue, prendre une capture par écran avec un petit chevauchement.
- Masquer noms, courriels, identifiants, lieux et autres données privées. Ne modifier aucun réglage et ne valider aucune nouvelle activité ou réponse de journal.
- Si un libellé ou un écran demandé n'existe pas dans la version de l'application, noter ce qui est visible et s'arrêter; ne pas inventer un chemin.


