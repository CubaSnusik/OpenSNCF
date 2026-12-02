# OpenSNCF

[English](README.md) · [Русский](README.ru.md) · **Français**

Application Android pour les trains SNCF : votre prochain train, sa voie et les retards d'un coup d'œil, avec un widget
pour l'écran d'accueil. Basée sur les données ouvertes officielles de la SNCF.
**Sans compte, sans clé d'API, sans publicité, sans pistage.**

## Fonctionnalités

- **Mon train.** Configurez une fois votre trajet habituel (par exemple Vendenheim → Strasbourg). L'application affiche
  le prochain train, un compte à rebours, sa voie, les retards et suppressions, et les départs suivants.
  Le sens s'inverse d'un seul geste.
- **Horaires.** N'importe quelles gares, n'importe quel jour et heure : une bande de jours, des boutons
  « matin / midi / soir » et un cadran.
- **Widget** (grand ou compact) : départ → arrivée, voie, compte à rebours en direct, état (à l'heure / retard /
  supprimé) et départs suivants. Il passe au train suivant exactement à l'heure du départ.
  Boutons : trouver ma gare par GPS, inverser le sens, actualiser.
- **Suppressions.** Si le prochain train est supprimé, l'application le signale et affiche le suivant.
- **Sens automatique par GPS** (facultatif). Après l'arrivée de votre train, l'application vérifie à quelle gare du trajet
  vous êtes et inverse le trajet toute seule.
- **Trois langues :** anglais, russe, français (langue du système ou au choix dans l'application).
- **Assistant de configuration** au premier lancement : langue, trajet, autorisations, widget.
- **Alertes en haut de l'écran** quand quelque chose empêche l'application de fonctionner (localisation désactivée,
  économie de batterie…), avec un bouton « Corriger ».
- **Mises à jour depuis l'application** à partir des publications GitHub.

## Installation

1. Téléchargez le dernier `OpenSNCF-x.y.z.apk` depuis [Releases](https://github.com/CubaSnusik/OpenSNCF/releases).
2. Ouvrez-le sur votre téléphone et autorisez l'installation depuis cette source.
3. Google Play Protect peut signaler une application inconnue (elle n'est pas sur Google Play).
   Touchez « Plus de détails » → « Installer quand même ».

Les versions suivantes s'installent depuis l'application : un bandeau apparaît en haut quand une mise à jour est
disponible (vérification toutes les 6 heures, ou manuellement dans **Plus → Rechercher des mises à jour**).

Android 8.0 ou plus récent. Fonctionne sans les services Google (par exemple sur Huawei).

## Données

Données ouvertes officielles de la SNCF sur [transport.data.gouv.fr](https://transport.data.gouv.fr) :

| Quoi | Source | Téléchargement |
|---|---|---|
| Horaires (TGV INOUI, OUIGO, Intercités, TER, cars TER) | GTFS, environ 6 Mo | tous les 3 jours ; ensuite la recherche se fait hors ligne |
| Retards et suppressions | GTFS-Realtime, environ 0,8 Mo | seulement si un train part dans les 3 heures |
| Voies | SIRI Lite, environ 14 Mo | pour les trains de l'heure à venir ; en Wi-Fi automatiquement, en données mobiles seulement si activé ou à la demande |

Limite : seuls les trains **directs** sont affichés (pas de correspondances). Toutes les heures sont à l'heure de Paris.

## Autorisations

Toutes facultatives ; l'assistant explique chacune d'elles.

| Autorisation | Pourquoi |
|---|---|
| Position | bouton « Je suis ici » : trouver la gare la plus proche |
| Position en arrière-plan | sens automatique quand l'application est fermée |
| Alarmes exactes | le widget passe au train suivant exactement au départ |
| Ignorer l'optimisation de la batterie | le widget et le sens automatique continuent en arrière-plan |
| Installation d'applications | installer les mises à jour de cette application depuis ses publications GitHub |

La position sert uniquement sur le téléphone à trouver la gare la plus proche. Rien n'est envoyé nulle part.

## Compiler depuis les sources

Prérequis : JDK 17+, Android SDK (platform 35), Gradle 8.10.

```powershell
gradle assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Les versions release sont signées avec votre propre clé. Créez `keystore.properties` à la racine du projet
(il est ignoré par git) :

```properties
storeFile=C:/chemin/vers/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Sans ce fichier, la compilation release s'arrête avec une erreur au lieu de produire un APK non signé.

### Publier une version

1. Augmentez `versionCode` et `versionName` dans `app/build.gradle.kts`, faites un commit et un push.
2. Installez une fois [GitHub CLI](https://cli.github.com/) et lancez `gh auth login`.
3. Lancez `.\scripts\release.ps1 -Notes "Nouveautés"`. Le script compile l'APK et crée la publication `v<versionName>`.

Gardez une sauvegarde de la clé : sans la même clé, les applications installées ne peuvent pas être mises à jour.

### Tests sur des données réelles

```powershell
$env:GTFS_ZIP  = "chemin\vers\Export_OpenData_SNCF_GTFS_NewTripId.zip"
$env:GTFS_RT   = "chemin\vers\sncf-gtfs-rt-trip-updates.pb"
$env:GTFS_SIRI = "chemin\vers\sncf-siri-lite-estimated-timetable.xml"
gradle testDebugUnitTest
```

Sans ces fichiers, les tests sont ignorés. Le test des voies a besoin d'un fichier SIRI récent :
il ne contient que les trains proches de l'heure actuelle.

## Structure du projet

```
app/src/main/java/com/opensncf/app/
  data/     index des horaires (GTFS), temps réel (GTFS-RT), voies (SIRI), réglages, mises à jour, position
  render/   dessin du train (commun à l'application et au widget)
  widget/   widget, alarmes, travail en arrière-plan (WorkManager), bouton GPS
  ui/       écrans Compose : train, horaires, plus, assistant de configuration, bandeaux
```

OpenSNCF est un projet indépendant, sans lien avec la SNCF.
