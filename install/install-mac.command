#!/bin/bash
# Nag Killer installer for Mac (and Linux). Double-click it, or run it in Terminal.
# It downloads Google's adb and the latest Nag Killer, finds the car on your Wi-Fi, installs
# the app and sets it up. Nothing is installed on your computer: everything it downloads goes
# in a "nag-killer-install" folder next to this file, which you can delete afterwards.
#
#   NAGKILLER_APK=/path/to/naglab.apk   install this file instead of the latest release
#   NAGKILLER_IP=192.168.1.50           skip the search and use this address
set -u
REPO="jasoisjaso/byd-nag-killer"
PKG="au.jaso.naglab"
# Where its files go: next to this file, or, when it's run with the one line from the install
# page (no file), a "nag-killer" folder in Downloads. Installer and remover use the same place,
# so the remover's saved copy is found again.
case "$0" in
  *.command|*.sh) HERE="$(cd "$(dirname "$0")" && pwd)" ;;
  *) HERE="$HOME/Downloads/nag-killer"; [ -d "$HOME/Downloads" ] || HERE="$HOME/nag-killer"; mkdir -p "$HERE" ;;
esac
WORK="$HERE/nag-killer-install"
mkdir -p "$WORK"

# ---- words: in the computer's language when the installer has it (install/words.tsv)
# NAGKILLER_LANG=fr picks one. Otherwise the Mac's own language list, or LANG on Linux.
# ---- words: made by tools/installer-words.py from install/words.tsv. Edit them there.
# shellcheck disable=SC2034  # read through t()
nk_words_en() {
  W_title='Nag Killer installer'
  W_before='Before you start, in the car (parked, on the same Wi-Fi as this computer):'
  W_before1='  Settings > System > Version. Tap the white words "Factory reset" 7 times'
  W_before2='  (NOT the blue Reset button), turn the screen upright, and tap'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". The README has this step in full.'
  W_need_unix='This installer is for Mac and Linux. On Windows use install-windows.bat.'
  W_dl_adb='Downloading Google'\''s adb tool...'
  W_no_adb_dl='Couldn'\''t download adb. Check this computer'\''s internet connection.'
  W_no_unzip='Couldn'\''t unzip adb.'
  W_adb_missing='adb is missing.'
  W_dl_app='Downloading the latest Nag Killer...'
  W_no_app_dl='Couldn'\''t download Nag Killer from GitHub.'
  W_apk_empty='The app file is missing or empty: %s'
  W_looking='Looking for the car on your Wi-Fi (a few seconds)...'
  W_found='Found it at %s.'
  W_many='More than one device answered:'
  W_type_addr='Type the car'\''s address (Settings > Wi-Fi > your network on the car):'
  W_not_found='Didn'\''t find the car. Check debugging is on and the car is on the same Wi-Fi as this computer.'
  W_where_ip='Where to find it: on the car, Settings > Wi-Fi, tap the network it'\''s connected to. Its IP address shows there (looks like 192.168.1.50).'
  W_again_or_addr='Press Enter to look again, or type the car'\''s address (e.g. 192.168.1.50):'
  W_no_answer='Nothing is answering at %s. Is debugging on in the car, and is it on this Wi-Fi?'
  W_allow='The car'\''s screen will ask "Allow USB debugging?". Tick "Always allow" and tap Allow.'
  W_allow_wait='Already tapped Allow? Then just wait here.'
  W_allow_look='Look at the car'\''s screen: when it asks "Allow USB debugging?", tick "Always allow" and tap Allow.'
  W_not_allowed='The car didn'\''t allow the connection. Run this again and tap Allow on the car'\''s screen.'
  W_not_byd='The device at %s ("%s") doesn'\''t look like a BYD car screen.'
  W_install_anyway='Install anyway? Type yes to go on:'
  W_nothing_installed='Nothing was installed.'
  W_installing='Installing Nag Killer on the car...'
  W_newer_back='The car had a newer version than the latest release. Putting that one back (%s)...'
  W_err_downgrade='The car has a newer version than this one, or the kept settings of one. To go back to this version, remove everything first: run %s (next to this installer on GitHub) and pick 2. That clears its settings. Then run this again.'
  W_err_signature='The car has a copy from a different source. Remove it first:  %s  then run this again.'
  W_err_failed='The install failed (the message is above).'
  W_note_listener='Note: couldn'\''t set the restart permission. The app will ask in the car.'
  W_note_overlay='Note: couldn'\''t set the floating button permission.'
  W_finished='Done. Nag Killer %s is installed and open on the car'\''s screen.'
  W_done2='Pick the nags you want kept off in the car. You don'\''t need this computer again.'
  W_done3='You can delete the "nag-killer-install" folder.'
  W_done_tip='Nag Killer is free. If it'\''s worth a coffee to you: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Press Enter to close.'
  W_stopped='STOPPED: %s'
  W_send1='Want help? This can send what this window shows to the Nag Killer developer.'
  W_send2='It'\''s only the steps above: the Wi-Fi addresses it tried and what the car answered.'
  W_send3='Your name and folders aren'\''t in it. A copy stays in: %s'
  W_send_q='Send it? Type y and press Enter, or just press Enter to skip:'
  W_sent='Sent. Your code is  %s'
  W_sent2='Post it in a new issue (%s) or reply with it where you asked for help.'
  W_send_fail='Couldn'\''t send it (%s). You can attach the log file above to an issue instead.'
  W_restore_q='Found your saved Nag Killer settings from %s (settings, drivers, trips). Put them back? Press Enter for yes, or type no:'
  W_restoring='Putting your settings back...'
  W_restored='Your settings, drivers and trips are back.'
  W_restore_old='This version of Nag Killer can'\''t take saved settings (0.10.17-exp5 or newer can). Your copy is still in the nag-killer-backup folder.'
  W_restore_failed='Your settings couldn'\''t be put back (%s). Your copy is still in the nag-killer-backup folder.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_de() {
  W_title='Nag Killer Installer'
  W_before='Bevor es losgeht, im Auto (geparkt, im selben WLAN wie dieser Computer):'
  W_before1='  Einstellungen > System > Version. Tippe 7-mal auf die weiße Schrift "Factory reset"'
  W_before2='  (Werkseinstellungen, NICHT der blaue Knopf), dreh den Bildschirm hochkant und tippe auf'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". Genauer: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Dieser Installer ist für Mac und Linux. Unter Windows install-windows.bat verwenden.'
  W_dl_adb='Lade Googles adb-Werkzeug herunter...'
  W_no_adb_dl='adb ließ sich nicht herunterladen. Prüfe die Internetverbindung dieses Computers.'
  W_no_unzip='adb ließ sich nicht entpacken.'
  W_adb_missing='adb fehlt.'
  W_dl_app='Lade das neueste Nag Killer herunter...'
  W_no_app_dl='Nag Killer ließ sich nicht von GitHub herunterladen.'
  W_apk_empty='Die App-Datei fehlt oder ist leer: %s'
  W_looking='Suche das Auto im WLAN (ein paar Sekunden)...'
  W_found='Gefunden unter %s.'
  W_many='Mehr als ein Gerät hat geantwortet:'
  W_type_addr='Tippe die Adresse des Autos ein (im Auto: Einstellungen > WLAN > dein Netz):'
  W_not_found='Auto nicht gefunden. Prüfe, ob Debugging an ist und das Auto im selben WLAN ist wie dieser Computer.'
  W_where_ip='So findest du sie: im Auto Einstellungen > WLAN, auf das verbundene Netz tippen. Dort steht die IP-Adresse (sieht aus wie 192.168.1.50).'
  W_again_or_addr='Enter drücken, um noch einmal zu suchen, oder die Adresse des Autos eintippen (z. B. 192.168.1.50):'
  W_no_answer='Unter %s antwortet nichts. Ist Debugging im Auto an, und ist es in diesem WLAN?'
  W_allow='Der Bildschirm des Autos fragt "USB-Debugging zulassen?". Haken bei "Immer zulassen" setzen und Zulassen tippen.'
  W_allow_wait='Schon auf Zulassen getippt? Dann einfach hier warten.'
  W_allow_look='Schau auf den Bildschirm des Autos: wenn er "USB-Debugging zulassen?" fragt, Haken bei "Immer zulassen" setzen und Zulassen tippen.'
  W_not_allowed='Das Auto hat die Verbindung nicht zugelassen. Starte das hier noch einmal und tippe im Auto auf Zulassen.'
  W_not_byd='Das Gerät unter %s ("%s") sieht nicht wie ein BYD-Bildschirm aus.'
  W_install_anyway='Trotzdem installieren? Zum Weitermachen ja tippen:'
  W_nothing_installed='Es wurde nichts installiert.'
  W_installing='Installiere Nag Killer im Auto...'
  W_newer_back='Im Auto war eine neuere Version als die aktuelle. Sie wird wiederhergestellt (%s)...'
  W_err_downgrade='Im Auto ist eine neuere Version oder deren aufbewahrte Einstellungen. Um zu dieser Version zurückzugehen, zuerst alles entfernen: %s ausführen (neben diesem Installer auf GitHub) und 2 wählen. Das löscht die Einstellungen. Danach das hier noch einmal starten.'
  W_err_signature='Im Auto ist eine Kopie aus einer anderen Quelle. Zuerst entfernen:  %s  dann das hier noch einmal starten.'
  W_err_failed='Die Installation ist fehlgeschlagen (die Meldung steht oben).'
  W_note_listener='Hinweis: die Neustart-Berechtigung ließ sich nicht setzen. Die App fragt im Auto danach.'
  W_note_overlay='Hinweis: die Berechtigung für den schwebenden Knopf ließ sich nicht setzen.'
  W_finished='Fertig. Nag Killer %s ist installiert und auf dem Bildschirm des Autos offen.'
  W_done2='Wähle im Auto die Warnungen, die aus bleiben sollen. Den Computer brauchst du nicht mehr.'
  W_done3='Den Ordner "nag-killer-install" kannst du löschen.'
  W_done_tip='Nag Killer ist kostenlos. Wenn es dir einen Kaffee wert ist: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Enter drücken zum Schließen.'
  W_stopped='ANGEHALTEN: %s'
  W_send1='Hilfe gewünscht? Das hier kann den Inhalt dieses Fensters an den Nag-Killer-Entwickler schicken.'
  W_send2='Es sind nur die Schritte oben: die WLAN-Adressen, die es probiert hat, und was das Auto geantwortet hat.'
  W_send3='Dein Name und deine Ordner sind nicht dabei. Eine Kopie bleibt in: %s'
  W_send_q='Schicken? y tippen und Enter drücken, oder nur Enter zum Überspringen:'
  W_sent='Geschickt. Dein Code:  %s'
  W_sent2='Poste ihn in einem neuen Issue (%s) oder dort, wo du um Hilfe gefragt hast.'
  W_send_fail='Schicken ging nicht (%s). Du kannst die Log-Datei oben stattdessen an ein Issue hängen.'
  W_restore_q='Gespeicherte Nag-Killer-Einstellungen vom %s gefunden (Einstellungen, Fahrer, Fahrten). Wiederherstellen? Enter für ja, oder nein eingeben:'
  W_restoring='Einstellungen werden wiederhergestellt...'
  W_restored='Ihre Einstellungen, Fahrer und Fahrten sind wieder da.'
  W_restore_old='Diese Nag-Killer-Version kann keine gespeicherten Einstellungen übernehmen (ab 0.10.17-exp5). Ihre Kopie liegt weiter im Ordner nag-killer-backup.'
  W_restore_failed='Die Einstellungen konnten nicht wiederhergestellt werden (%s). Ihre Kopie liegt weiter im Ordner nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_pl() {
  W_title='Instalator Nag Killera'
  W_before='Zanim zaczniesz, w samochodzie (na postoju, w tej samej sieci Wi-Fi co ten komputer):'
  W_before1='  Ustawienia > System > Wersja. Stuknij 7 razy w biały napis "Factory reset"'
  W_before2='  (ustawienia fabryczne, NIE niebieski przycisk), obróć ekran pionowo i stuknij'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". Dokładniej: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Ten instalator jest dla Maca i Linuksa. Na Windows użyj install-windows.bat.'
  W_dl_adb='Pobieram narzędzie adb od Google...'
  W_no_adb_dl='Nie udało się pobrać adb. Sprawdź połączenie internetowe tego komputera.'
  W_no_unzip='Nie udało się rozpakować adb.'
  W_adb_missing='Brakuje adb.'
  W_dl_app='Pobieram najnowszego Nag Killera...'
  W_no_app_dl='Nie udało się pobrać Nag Killera z GitHuba.'
  W_apk_empty='Brakuje pliku aplikacji albo jest pusty: %s'
  W_looking='Szukam samochodu w Wi-Fi (kilka sekund)...'
  W_found='Znaleziony pod adresem %s.'
  W_many='Odpowiedziało więcej niż jedno urządzenie:'
  W_type_addr='Wpisz adres samochodu (w samochodzie: Ustawienia > Wi-Fi > Twoja sieć):'
  W_not_found='Nie znaleziono samochodu. Sprawdź, czy debugowanie jest włączone i samochód jest w tej samej sieci Wi-Fi co komputer.'
  W_where_ip='Gdzie go znaleźć: w samochodzie Ustawienia > Wi-Fi, stuknij połączoną sieć. Tam jest adres IP (wygląda jak 192.168.1.50).'
  W_again_or_addr='Naciśnij Enter, aby szukać ponownie, albo wpisz adres samochodu (np. 192.168.1.50):'
  W_no_answer='Pod adresem %s nic nie odpowiada. Czy debugowanie w samochodzie jest włączone i czy jest w tej sieci Wi-Fi?'
  W_allow='Ekran samochodu zapyta "Zezwolić na debugowanie USB?". Zaznacz "Zawsze zezwalaj" i stuknij Zezwól.'
  W_allow_wait='Już stuknięte Zezwól? To po prostu poczekaj.'
  W_allow_look='Spójrz na ekran samochodu: gdy zapyta "Zezwolić na debugowanie USB?", zaznacz "Zawsze zezwalaj" i stuknij Zezwól.'
  W_not_allowed='Samochód nie zezwolił na połączenie. Uruchom to jeszcze raz i stuknij Zezwól na ekranie samochodu.'
  W_not_byd='Urządzenie pod adresem %s ("%s") nie wygląda na ekran samochodu BYD.'
  W_install_anyway='Zainstalować mimo to? Wpisz tak, aby kontynuować:'
  W_nothing_installed='Nic nie zostało zainstalowane.'
  W_installing='Instaluję Nag Killera w samochodzie...'
  W_newer_back='W samochodzie była nowsza wersja niż najnowsze wydanie. Przywracam ją (%s)...'
  W_err_downgrade='W samochodzie jest nowsza wersja albo jej zachowane ustawienia. Aby wrócić do tej wersji, najpierw usuń wszystko: uruchom %s (obok tego instalatora na GitHubie) i wybierz 2. To czyści ustawienia. Potem uruchom to jeszcze raz.'
  W_err_signature='W samochodzie jest kopia z innego źródła. Najpierw ją usuń:  %s  potem uruchom to jeszcze raz.'
  W_err_failed='Instalacja się nie udała (komunikat jest powyżej).'
  W_note_listener='Uwaga: nie udało się ustawić uprawnienia do ponownego uruchamiania. Aplikacja zapyta w samochodzie.'
  W_note_overlay='Uwaga: nie udało się ustawić uprawnienia dla pływającego przycisku.'
  W_finished='Gotowe. Nag Killer %s jest zainstalowany i otwarty na ekranie samochodu.'
  W_done2='Wybierz w samochodzie ostrzeżenia, które mają zostać wyłączone. Komputer nie będzie już potrzebny.'
  W_done3='Folder "nag-killer-install" możesz usunąć.'
  W_done_tip='Nag Killer jest darmowy. Jeśli jest wart kawy: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Naciśnij Enter, aby zamknąć.'
  W_stopped='ZATRZYMANO: %s'
  W_send1='Potrzebujesz pomocy? Można wysłać zawartość tego okna autorowi Nag Killera.'
  W_send2='To tylko kroki powyżej: adresy Wi-Fi, które sprawdzał, i odpowiedzi samochodu.'
  W_send3='Nie ma w tym Twojego imienia ani folderów. Kopia zostaje w: %s'
  W_send_q='Wysłać? Wpisz y i naciśnij Enter, albo tylko Enter, aby pominąć:'
  W_sent='Wysłano. Twój kod:  %s'
  W_sent2='Wklej go w nowym zgłoszeniu (%s) albo tam, gdzie prosisz o pomoc.'
  W_send_fail='Nie udało się wysłać (%s). Możesz zamiast tego dołączyć plik logu do zgłoszenia.'
  W_restore_q='Znaleziono zapisane ustawienia Nag Killer z %s (ustawienia, kierowcy, trasy). Przywrócić? Enter = tak, albo wpisz nie:'
  W_restoring='Przywracam ustawienia...'
  W_restored='Ustawienia, kierowcy i trasy zostały przywrócone.'
  W_restore_old='Ta wersja Nag Killer nie przyjmuje zapisanych ustawień (potrafi to 0.10.17-exp5 i nowsze). Kopia jest nadal w folderze nag-killer-backup.'
  W_restore_failed='Nie udało się przywrócić ustawień (%s). Kopia jest nadal w folderze nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_fr() {
  W_title='Installation de Nag Killer'
  W_before='Avant de commencer, dans la voiture (à l'\''arrêt, sur le même Wi-Fi que cet ordinateur) :'
  W_before1='  Paramètres > Système > Version. Touchez 7 fois les mots blancs "Factory reset"'
  W_before2='  (réinitialisation, PAS le bouton bleu), tournez l'\''écran en vertical et touchez'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". En détail : jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Cet installateur est pour Mac et Linux. Sous Windows, utilisez install-windows.bat.'
  W_dl_adb='Téléchargement de l'\''outil adb de Google...'
  W_no_adb_dl='Impossible de télécharger adb. Vérifiez la connexion internet de cet ordinateur.'
  W_no_unzip='Impossible de décompresser adb.'
  W_adb_missing='adb est introuvable.'
  W_dl_app='Téléchargement du dernier Nag Killer...'
  W_no_app_dl='Impossible de télécharger Nag Killer depuis GitHub.'
  W_apk_empty='Le fichier de l'\''app est absent ou vide : %s'
  W_looking='Recherche de la voiture sur votre Wi-Fi (quelques secondes)...'
  W_found='Trouvée à l'\''adresse %s.'
  W_many='Plus d'\''un appareil a répondu :'
  W_type_addr='Tapez l'\''adresse de la voiture (dans la voiture : Paramètres > Wi-Fi > votre réseau) :'
  W_not_found='Voiture introuvable. Vérifiez que le débogage est activé et que la voiture est sur le même Wi-Fi que cet ordinateur.'
  W_where_ip='Où la trouver : dans la voiture, Paramètres > Wi-Fi, touchez le réseau connecté. L'\''adresse IP s'\''affiche (du type 192.168.1.50).'
  W_again_or_addr='Appuyez sur Entrée pour chercher à nouveau, ou tapez l'\''adresse de la voiture (ex. 192.168.1.50) :'
  W_no_answer='Rien ne répond à l'\''adresse %s. Le débogage est-il activé dans la voiture, et est-elle sur ce Wi-Fi ?'
  W_allow='L'\''écran de la voiture va demander "Autoriser le débogage USB ?" (Allow USB debugging?). Cochez "Toujours autoriser" (Always allow) et touchez Autoriser.'
  W_allow_wait='Déjà touché Autoriser ? Alors patientez ici.'
  W_allow_look='Regardez l'\''écran de la voiture : quand il demande "Autoriser le débogage USB ?", cochez "Toujours autoriser" et touchez Autoriser.'
  W_not_allowed='La voiture n'\''a pas autorisé la connexion. Relancez ceci et touchez Autoriser sur l'\''écran de la voiture.'
  W_not_byd='L'\''appareil à l'\''adresse %s ("%s") ne ressemble pas à un écran de voiture BYD.'
  W_install_anyway='Installer quand même ? Tapez oui pour continuer :'
  W_nothing_installed='Rien n'\''a été installé.'
  W_installing='Installation de Nag Killer dans la voiture...'
  W_newer_back='La voiture avait une version plus récente que la dernière sortie. Elle est remise (%s)...'
  W_err_downgrade='La voiture a une version plus récente, ou les réglages gardés d'\''une version plus récente. Pour revenir à celle-ci, retirez d'\''abord tout : lancez %s (à côté de cet installateur sur GitHub) et choisissez 2. Cela efface ses réglages. Puis relancez ceci.'
  W_err_signature='La voiture a une copie d'\''une autre source. Retirez-la d'\''abord :  %s  puis relancez ceci.'
  W_err_failed='L'\''installation a échoué (le message est au-dessus).'
  W_note_listener='Remarque : impossible de donner la permission de redémarrage. L'\''app la demandera dans la voiture.'
  W_note_overlay='Remarque : impossible de donner la permission du bouton flottant.'
  W_finished='Terminé. Nag Killer %s est installé et ouvert sur l'\''écran de la voiture.'
  W_done2='Choisissez dans la voiture les alertes à garder désactivées. Vous n'\''avez plus besoin de cet ordinateur.'
  W_done3='Vous pouvez supprimer le dossier "nag-killer-install".'
  W_done_tip='Nag Killer est gratuit. S'\''il vaut un café pour vous : jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Appuyez sur Entrée pour fermer.'
  W_stopped='ARRÊTÉ : %s'
  W_send1='Besoin d'\''aide ? Ceci peut envoyer le contenu de cette fenêtre au développeur de Nag Killer.'
  W_send2='Ce ne sont que les étapes ci-dessus : les adresses Wi-Fi essayées et ce que la voiture a répondu.'
  W_send3='Votre nom et vos dossiers n'\''y figurent pas. Une copie reste dans : %s'
  W_send_q='L'\''envoyer ? Tapez y puis Entrée, ou juste Entrée pour passer :'
  W_sent='Envoyé. Votre code :  %s'
  W_sent2='Publiez-le dans un nouveau ticket (%s) ou là où vous avez demandé de l'\''aide.'
  W_send_fail='Envoi impossible (%s). Vous pouvez joindre le fichier journal ci-dessus à un ticket.'
  W_restore_q='Réglages Nag Killer sauvegardés le %s trouvés (réglages, conducteurs, trajets). Les remettre ? Entrée pour oui, ou tapez non :'
  W_restoring='Remise de vos réglages...'
  W_restored='Vos réglages, conducteurs et trajets sont de retour.'
  W_restore_old='Cette version de Nag Killer ne sait pas reprendre des réglages sauvegardés (0.10.17-exp5 ou plus récente le peut). Votre copie reste dans le dossier nag-killer-backup.'
  W_restore_failed='Vos réglages n'\''ont pas pu être remis (%s). Votre copie reste dans le dossier nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_es() {
  W_title='Instalador de Nag Killer'
  W_before='Antes de empezar, en el coche (aparcado, en el mismo Wi-Fi que este ordenador):'
  W_before1='  Ajustes > Sistema > Versión. Toca 7 veces las palabras blancas "Factory reset"'
  W_before2='  (restablecer, NO el botón azul), gira la pantalla en vertical y toca'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". Con detalle: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Este instalador es para Mac y Linux. En Windows usa install-windows.bat.'
  W_dl_adb='Descargando la herramienta adb de Google...'
  W_no_adb_dl='No se pudo descargar adb. Comprueba la conexión a internet de este ordenador.'
  W_no_unzip='No se pudo descomprimir adb.'
  W_adb_missing='Falta adb.'
  W_dl_app='Descargando el último Nag Killer...'
  W_no_app_dl='No se pudo descargar Nag Killer de GitHub.'
  W_apk_empty='El archivo de la app falta o está vacío: %s'
  W_looking='Buscando el coche en tu Wi-Fi (unos segundos)...'
  W_found='Encontrado en %s.'
  W_many='Ha respondido más de un dispositivo:'
  W_type_addr='Escribe la dirección del coche (en el coche: Ajustes > Wi-Fi > tu red):'
  W_not_found='No se encontró el coche. Comprueba que la depuración está activada y que el coche está en el mismo Wi-Fi que este ordenador.'
  W_where_ip='Dónde encontrarla: en el coche, Ajustes > Wi-Fi, toca la red a la que está conectado. Ahí aparece la dirección IP (algo como 192.168.1.50).'
  W_again_or_addr='Pulsa Intro para buscar otra vez, o escribe la dirección del coche (p. ej. 192.168.1.50):'
  W_no_answer='Nada responde en %s. ¿Está activada la depuración en el coche y está en este Wi-Fi?'
  W_allow='La pantalla del coche preguntará "¿Permitir depuración por USB?" (Allow USB debugging?). Marca "Permitir siempre" (Always allow) y toca Permitir.'
  W_allow_wait='¿Ya has tocado Permitir? Entonces solo espera aquí.'
  W_allow_look='Mira la pantalla del coche: cuando pregunte "¿Permitir depuración por USB?", marca "Permitir siempre" y toca Permitir.'
  W_not_allowed='El coche no permitió la conexión. Vuelve a ejecutar esto y toca Permitir en la pantalla del coche.'
  W_not_byd='El dispositivo en %s ("%s") no parece la pantalla de un coche BYD.'
  W_install_anyway='¿Instalar de todos modos? Escribe sí para seguir:'
  W_nothing_installed='No se ha instalado nada.'
  W_installing='Instalando Nag Killer en el coche...'
  W_newer_back='El coche tenía una versión más nueva que la última publicada. Se vuelve a poner (%s)...'
  W_err_downgrade='El coche tiene una versión más nueva, o los ajustes guardados de una. Para volver a esta, primero quita todo: ejecuta %s (junto a este instalador en GitHub) y elige 2. Eso borra sus ajustes. Luego vuelve a ejecutar esto.'
  W_err_signature='El coche tiene una copia de otro origen. Quítala primero:  %s  y luego vuelve a ejecutar esto.'
  W_err_failed='La instalación ha fallado (el mensaje está arriba).'
  W_note_listener='Nota: no se pudo dar el permiso de reinicio. La app lo pedirá en el coche.'
  W_note_overlay='Nota: no se pudo dar el permiso del botón flotante.'
  W_finished='Hecho. Nag Killer %s está instalado y abierto en la pantalla del coche.'
  W_done2='Elige en el coche los avisos que quieres apagados. Ya no necesitas este ordenador.'
  W_done3='Puedes borrar la carpeta "nag-killer-install".'
  W_done_tip='Nag Killer es gratis. Si para ti vale un café: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Pulsa Intro para cerrar.'
  W_stopped='DETENIDO: %s'
  W_send1='¿Quieres ayuda? Esto puede enviar lo que muestra esta ventana al desarrollador de Nag Killer.'
  W_send2='Son solo los pasos de arriba: las direcciones Wi-Fi que probó y lo que respondió el coche.'
  W_send3='No incluye tu nombre ni tus carpetas. Queda una copia en: %s'
  W_send_q='¿Enviarlo? Escribe y y pulsa Intro, o solo Intro para saltarlo:'
  W_sent='Enviado. Tu código:  %s'
  W_sent2='Publícalo en una nueva incidencia (%s) o donde pediste ayuda.'
  W_send_fail='No se pudo enviar (%s). Puedes adjuntar el archivo de registro de arriba a una incidencia.'
  W_restore_q='Se encontraron los ajustes guardados de Nag Killer del %s (ajustes, conductores, viajes). ¿Volver a ponerlos? Pulse Enter para sí, o escriba no:'
  W_restoring='Volviendo a poner sus ajustes...'
  W_restored='Sus ajustes, conductores y viajes han vuelto.'
  W_restore_old='Esta versión de Nag Killer no puede recibir ajustes guardados (0.10.17-exp5 o posterior sí). Su copia sigue en la carpeta nag-killer-backup.'
  W_restore_failed='No se pudieron volver a poner sus ajustes (%s). Su copia sigue en la carpeta nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_it() {
  W_title='Installazione di Nag Killer'
  W_before='Prima di iniziare, nell'\''auto (parcheggiata, sullo stesso Wi-Fi di questo computer):'
  W_before1='  Impostazioni > Sistema > Versione. Tocca 7 volte la scritta bianca "Factory reset"'
  W_before2='  (ripristino, NON il pulsante blu), gira lo schermo in verticale e tocca'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". Nel dettaglio: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Questa installazione è per Mac e Linux. Su Windows usa install-windows.bat.'
  W_dl_adb='Scarico lo strumento adb di Google...'
  W_no_adb_dl='Impossibile scaricare adb. Controlla la connessione a internet di questo computer.'
  W_no_unzip='Impossibile estrarre adb.'
  W_adb_missing='Manca adb.'
  W_dl_app='Scarico l'\''ultimo Nag Killer...'
  W_no_app_dl='Impossibile scaricare Nag Killer da GitHub.'
  W_apk_empty='Il file dell'\''app manca o è vuoto: %s'
  W_looking='Cerco l'\''auto sul tuo Wi-Fi (qualche secondo)...'
  W_found='Trovata su %s.'
  W_many='Ha risposto più di un dispositivo:'
  W_type_addr='Scrivi l'\''indirizzo dell'\''auto (nell'\''auto: Impostazioni > Wi-Fi > la tua rete):'
  W_not_found='Auto non trovata. Controlla che il debug sia attivo e che l'\''auto sia sullo stesso Wi-Fi di questo computer.'
  W_where_ip='Dove trovarlo: nell'\''auto, Impostazioni > Wi-Fi, tocca la rete a cui è collegata. Lì c'\''è l'\''indirizzo IP (tipo 192.168.1.50).'
  W_again_or_addr='Premi Invio per cercare di nuovo, o scrivi l'\''indirizzo dell'\''auto (per es. 192.168.1.50):'
  W_no_answer='Nessuno risponde su %s. Il debug è attivo nell'\''auto, ed è su questo Wi-Fi?'
  W_allow='Lo schermo dell'\''auto chiederà "Consentire il debug USB?" (Allow USB debugging?). Spunta "Consenti sempre" (Always allow) e tocca Consenti.'
  W_allow_wait='Hai già toccato Consenti? Allora aspetta qui.'
  W_allow_look='Guarda lo schermo dell'\''auto: quando chiede "Consentire il debug USB?", spunta "Consenti sempre" e tocca Consenti.'
  W_not_allowed='L'\''auto non ha consentito la connessione. Avvia di nuovo questa installazione e tocca Consenti sullo schermo dell'\''auto.'
  W_not_byd='Il dispositivo su %s ("%s") non sembra lo schermo di un'\''auto BYD.'
  W_install_anyway='Installare lo stesso? Scrivi sì per continuare:'
  W_nothing_installed='Non è stato installato niente.'
  W_installing='Installo Nag Killer sull'\''auto...'
  W_newer_back='Sull'\''auto c'\''era una versione più nuova dell'\''ultima uscita. La rimetto (%s)...'
  W_err_downgrade='Sull'\''auto c'\''è una versione più nuova di questa, o le impostazioni salvate di una. Per tornare a questa versione, prima togli tutto: avvia %s (accanto a questa installazione su GitHub) e scegli 2. Cancella le sue impostazioni. Poi avvia di nuovo questa.'
  W_err_signature='Sull'\''auto c'\''è una copia da un'\''altra fonte. Prima toglila:  %s  poi avvia di nuovo questa.'
  W_err_failed='L'\''installazione non è riuscita (il messaggio è qui sopra).'
  W_note_listener='Nota: impossibile dare il permesso di riavvio. L'\''app lo chiederà nell'\''auto.'
  W_note_overlay='Nota: impossibile dare il permesso del pulsante flottante.'
  W_finished='Fatto. Nag Killer %s è installato e aperto sullo schermo dell'\''auto.'
  W_done2='Scegli nell'\''auto gli avvisi da tenere spenti. Questo computer non ti serve più.'
  W_done3='Puoi cancellare la cartella "nag-killer-install".'
  W_done_tip='Nag Killer è gratis. Se per te vale un caffè: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Premi Invio per chiudere.'
  W_stopped='FERMATO: %s'
  W_send1='Ti serve aiuto? Si può inviare quello che mostra questa finestra allo sviluppatore di Nag Killer.'
  W_send2='Sono solo i passaggi qui sopra: gli indirizzi Wi-Fi provati e cosa ha risposto l'\''auto.'
  W_send3='Non ci sono il tuo nome né le tue cartelle. Una copia resta in: %s'
  W_send_q='Inviarlo? Scrivi y e premi Invio, o premi solo Invio per saltare:'
  W_sent='Inviato. Il tuo codice è  %s'
  W_sent2='Pubblicalo in una nuova segnalazione (%s) o rispondi con il codice dove hai chiesto aiuto.'
  W_send_fail='Impossibile inviarlo (%s). Puoi allegare il file di log qui sopra a una segnalazione.'
  W_restore_q='Trovate le impostazioni di Nag Killer salvate il %s (impostazioni, guidatori, viaggi). Rimetterle? Premi Invio per sì, o scrivi no:'
  W_restoring='Rimetto le tue impostazioni...'
  W_restored='Impostazioni, guidatori e viaggi sono tornati.'
  W_restore_old='Questa versione di Nag Killer non può ricevere impostazioni salvate (dalla 0.10.17-exp5 in poi sì). La tua copia è ancora nella cartella nag-killer-backup.'
  W_restore_failed='Impossibile rimettere le tue impostazioni (%s). La tua copia è ancora nella cartella nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_ms() {
  W_title='Pemasang Nag Killer'
  W_before='Sebelum mula, dalam kereta (diparkir, dalam Wi-Fi yang sama dengan komputer ini):'
  W_before1='  Tetapan > Sistem > Versi. Ketik perkataan putih "Factory reset" 7 kali'
  W_before2='  (tetapan semula kilang, BUKAN butang biru), pusingkan skrin menegak dan ketik'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE". Terperinci: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='Pemasang ini untuk Mac dan Linux. Di Windows guna install-windows.bat.'
  W_dl_adb='Memuat turun alat adb Google...'
  W_no_adb_dl='Tidak dapat memuat turun adb. Semak sambungan internet komputer ini.'
  W_no_unzip='Tidak dapat menyahzip adb.'
  W_adb_missing='adb tiada.'
  W_dl_app='Memuat turun Nag Killer terkini...'
  W_no_app_dl='Tidak dapat memuat turun Nag Killer dari GitHub.'
  W_apk_empty='Fail aplikasi tiada atau kosong: %s'
  W_looking='Mencari kereta dalam Wi-Fi anda (beberapa saat)...'
  W_found='Dijumpai di %s.'
  W_many='Lebih daripada satu peranti menjawab:'
  W_type_addr='Taip alamat kereta (dalam kereta: Tetapan > Wi-Fi > rangkaian anda):'
  W_not_found='Kereta tidak dijumpai. Pastikan penyahpepijatan hidup dan kereta dalam Wi-Fi yang sama dengan komputer ini.'
  W_where_ip='Di mana mencarinya: dalam kereta, Tetapan > Wi-Fi, ketik rangkaian yang disambungkan. Alamat IP ditunjukkan di situ (seperti 192.168.1.50).'
  W_again_or_addr='Tekan Enter untuk cari semula, atau taip alamat kereta (cth. 192.168.1.50):'
  W_no_answer='Tiada jawapan di %s. Adakah penyahpepijatan hidup dalam kereta, dan adakah ia dalam Wi-Fi ini?'
  W_allow='Skrin kereta akan bertanya "Benarkan penyahpepijatan USB?" (Allow USB debugging?). Tandakan "Sentiasa benarkan" (Always allow) dan ketik Benarkan.'
  W_allow_wait='Sudah ketik Benarkan? Tunggu sahaja di sini.'
  W_allow_look='Lihat skrin kereta: apabila ia bertanya "Benarkan penyahpepijatan USB?", tandakan "Sentiasa benarkan" dan ketik Benarkan.'
  W_not_allowed='Kereta tidak membenarkan sambungan. Jalankan ini semula dan ketik Benarkan pada skrin kereta.'
  W_not_byd='Peranti di %s ("%s") tidak kelihatan seperti skrin kereta BYD.'
  W_install_anyway='Pasang juga? Taip ya untuk teruskan:'
  W_nothing_installed='Tiada apa-apa dipasang.'
  W_installing='Memasang Nag Killer dalam kereta...'
  W_newer_back='Kereta ada versi lebih baharu daripada keluaran terkini. Memasangnya semula (%s)...'
  W_err_downgrade='Kereta ada versi lebih baharu, atau tetapan yang disimpan daripadanya. Untuk kembali ke versi ini, buang semuanya dahulu: jalankan %s (di sebelah pemasang ini di GitHub) dan pilih 2. Itu memadam tetapannya. Kemudian jalankan ini semula.'
  W_err_signature='Kereta ada salinan daripada sumber lain. Buang dahulu:  %s  kemudian jalankan ini semula.'
  W_err_failed='Pemasangan gagal (mesejnya di atas).'
  W_note_listener='Nota: tidak dapat menetapkan kebenaran mula semula. Aplikasi akan memintanya dalam kereta.'
  W_note_overlay='Nota: tidak dapat menetapkan kebenaran butang terapung.'
  W_finished='Siap. Nag Killer %s sudah dipasang dan dibuka pada skrin kereta.'
  W_done2='Pilih dalam kereta amaran yang mahu dimatikan. Anda tidak perlukan komputer ini lagi.'
  W_done3='Anda boleh padam folder "nag-killer-install".'
  W_done_tip='Nag Killer percuma. Jika ia berbaloi secawan kopi: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='Tekan Enter untuk tutup.'
  W_stopped='BERHENTI: %s'
  W_send1='Perlukan bantuan? Ini boleh menghantar apa yang ditunjukkan tetingkap ini kepada pembangun Nag Killer.'
  W_send2='Ia hanya langkah di atas: alamat Wi-Fi yang dicuba dan jawapan kereta.'
  W_send3='Nama dan folder anda tiada di dalamnya. Salinan kekal di: %s'
  W_send_q='Hantar? Taip y dan tekan Enter, atau tekan Enter sahaja untuk langkau:'
  W_sent='Dihantar. Kod anda:  %s'
  W_sent2='Siarkannya dalam isu baharu (%s) atau di tempat anda meminta bantuan.'
  W_send_fail='Tidak dapat dihantar (%s). Anda boleh lampirkan fail log di atas pada isu.'
  W_restore_q='Tetapan Nag Killer yang disimpan pada %s dijumpai (tetapan, pemandu, perjalanan). Pulihkan? Tekan Enter untuk ya, atau taip tidak:'
  W_restoring='Memulihkan tetapan anda...'
  W_restored='Tetapan, pemandu dan perjalanan anda telah dipulihkan.'
  W_restore_old='Versi Nag Killer ini tidak boleh menerima tetapan yang disimpan (0.10.17-exp5 atau lebih baharu boleh). Salinan anda masih dalam folder nag-killer-backup.'
  W_restore_failed='Tetapan anda tidak dapat dipulihkan (%s). Salinan anda masih dalam folder nag-killer-backup.'
}
# shellcheck disable=SC2034  # read through t()
nk_words_th() {
  W_title='ตัวติดตั้ง Nag Killer'
  W_before='ก่อนเริ่ม ในรถ (จอดอยู่ และใช้ Wi-Fi เดียวกับคอมพิวเตอร์นี้):'
  W_before1='  ตั้งค่า > ระบบ > เวอร์ชัน แตะตัวหนังสือสีขาว "Factory reset" 7 ครั้ง'
  W_before2='  (รีเซ็ตเป็นค่าโรงงาน ไม่ใช่ปุ่มสีน้ำเงิน) หมุนจอเป็นแนวตั้ง แล้วแตะ'
  W_before3='  "CONNECT USB TO ENABLE DEBUGGING MODE" ดูละเอียด: jasoisjaso.github.io/byd-nag-killer'
  W_need_unix='ตัวติดตั้งนี้สำหรับ Mac และ Linux บน Windows ให้ใช้ install-windows.bat'
  W_dl_adb='กำลังดาวน์โหลดเครื่องมือ adb ของ Google...'
  W_no_adb_dl='ดาวน์โหลด adb ไม่ได้ ตรวจสอบการเชื่อมต่ออินเทอร์เน็ตของคอมพิวเตอร์นี้'
  W_no_unzip='แตกไฟล์ adb ไม่ได้'
  W_adb_missing='ไม่พบ adb'
  W_dl_app='กำลังดาวน์โหลด Nag Killer เวอร์ชันล่าสุด...'
  W_no_app_dl='ดาวน์โหลด Nag Killer จาก GitHub ไม่ได้'
  W_apk_empty='ไม่พบไฟล์แอปหรือไฟล์ว่างเปล่า: %s'
  W_looking='กำลังหารถใน Wi-Fi ของคุณ (สักครู่)...'
  W_found='พบรถที่ %s'
  W_many='มีอุปกรณ์ตอบกลับมากกว่าหนึ่งเครื่อง:'
  W_type_addr='พิมพ์ที่อยู่ของรถ (ในรถ: ตั้งค่า > Wi-Fi > เครือข่ายของคุณ):'
  W_not_found='ไม่พบรถ ตรวจสอบว่าเปิดการแก้ไขข้อบกพร่องแล้ว และรถใช้ Wi-Fi เดียวกับคอมพิวเตอร์นี้'
  W_where_ip='หาได้ที่: ในรถ ตั้งค่า > Wi-Fi แตะเครือข่ายที่เชื่อมต่ออยู่ จะเห็นที่อยู่ IP (หน้าตาแบบ 192.168.1.50)'
  W_again_or_addr='กด Enter เพื่อหาอีกครั้ง หรือพิมพ์ที่อยู่ของรถ (เช่น 192.168.1.50):'
  W_no_answer='ไม่มีอะไรตอบที่ %s เปิดการแก้ไขข้อบกพร่องในรถแล้วหรือยัง และรถใช้ Wi-Fi นี้หรือไม่'
  W_allow='หน้าจอรถจะถามว่า "อนุญาตการแก้ไขข้อบกพร่อง USB หรือไม่" (Allow USB debugging?) ติ๊ก "อนุญาตเสมอ" (Always allow) แล้วแตะ อนุญาต'
  W_allow_wait='แตะ อนุญาต แล้ว? รอตรงนี้ได้เลย'
  W_allow_look='ดูที่หน้าจอรถ: เมื่อถามว่า "อนุญาตการแก้ไขข้อบกพร่อง USB หรือไม่" ติ๊ก "อนุญาตเสมอ" แล้วแตะ อนุญาต'
  W_not_allowed='รถไม่อนุญาตการเชื่อมต่อ เรียกใช้อีกครั้งแล้วแตะ อนุญาต บนหน้าจอรถ'
  W_not_byd='อุปกรณ์ที่ %s ("%s") ดูไม่เหมือนหน้าจอรถ BYD'
  W_install_anyway='ติดตั้งต่อไหม? พิมพ์ yes เพื่อทำต่อ:'
  W_nothing_installed='ไม่ได้ติดตั้งอะไร'
  W_installing='กำลังติดตั้ง Nag Killer ในรถ...'
  W_newer_back='รถมีเวอร์ชันใหม่กว่ารุ่นล่าสุด กำลังติดตั้งเวอร์ชันนั้นกลับ (%s)...'
  W_err_downgrade='รถมีเวอร์ชันที่ใหม่กว่า หรือการตั้งค่าที่เก็บไว้จากเวอร์ชันนั้น ถ้าจะกลับมาใช้เวอร์ชันนี้ ให้ลบทั้งหมดก่อน: เรียกใช้ %s (อยู่ข้างตัวติดตั้งนี้บน GitHub) แล้วเลือก 2 ซึ่งจะล้างการตั้งค่า จากนั้นเรียกใช้ตัวนี้อีกครั้ง'
  W_err_signature='รถมีแอปที่มาจากแหล่งอื่น ลบออกก่อน:  %s  แล้วเรียกใช้อีกครั้ง'
  W_err_failed='ติดตั้งไม่สำเร็จ (ข้อความอยู่ด้านบน)'
  W_note_listener='หมายเหตุ: ตั้งสิทธิ์การเริ่มใหม่ไม่ได้ แอปจะขอสิทธิ์นี้ในรถ'
  W_note_overlay='หมายเหตุ: ตั้งสิทธิ์ปุ่มลอยไม่ได้'
  W_finished='เสร็จแล้ว Nag Killer %s ติดตั้งแล้วและเปิดอยู่บนหน้าจอรถ'
  W_done2='เลือกการแจ้งเตือนที่ต้องการปิดไว้ในรถ ไม่ต้องใช้คอมพิวเตอร์นี้อีกแล้ว'
  W_done3='ลบโฟลเดอร์ "nag-killer-install" ได้เลย'
  W_done_tip='Nag Killer ใช้ฟรี ถ้าคุ้มค่ากาแฟสักแก้ว: jasoisjaso.github.io/byd-nag-killer/#coffee'
  W_close='กด Enter เพื่อปิด'
  W_stopped='หยุดแล้ว: %s'
  W_send1='ต้องการความช่วยเหลือ? ส่งสิ่งที่แสดงในหน้าต่างนี้ไปให้ผู้พัฒนา Nag Killer ได้'
  W_send2='มีแค่ขั้นตอนด้านบน: ที่อยู่ Wi-Fi ที่ลอง และสิ่งที่รถตอบ'
  W_send3='ไม่มีชื่อหรือโฟลเดอร์ของคุณ สำเนาเก็บไว้ที่: %s'
  W_send_q='ส่งไหม? พิมพ์ y แล้วกด Enter หรือกด Enter อย่างเดียวเพื่อข้าม:'
  W_sent='ส่งแล้ว รหัสของคุณคือ  %s'
  W_sent2='โพสต์รหัสนี้ใน issue ใหม่ (%s) หรือตอบกลับในที่ที่คุณขอความช่วยเหลือ'
  W_send_fail='ส่งไม่ได้ (%s) แนบไฟล์บันทึกด้านบนไปกับ issue แทนได้'
  W_restore_q='พบการตั้งค่า Nag Killer ที่บันทึกไว้เมื่อ %s (การตั้งค่า ผู้ขับ การเดินทาง) จะใส่กลับไหม? กด Enter เพื่อตกลง หรือพิมพ์ ไม่'
  W_restoring='กำลังใส่การตั้งค่ากลับ...'
  W_restored='การตั้งค่า ผู้ขับ และการเดินทางกลับมาแล้ว'
  W_restore_old='Nag Killer เวอร์ชันนี้รับการตั้งค่าที่บันทึกไว้ไม่ได้ (ต้องเป็น 0.10.17-exp5 ขึ้นไป) สำเนายังอยู่ในโฟลเดอร์ nag-killer-backup'
  W_restore_failed='ใส่การตั้งค่ากลับไม่สำเร็จ (%s) สำเนายังอยู่ในโฟลเดอร์ nag-killer-backup'
}
# ---- end of words
nk_lang() {
  local l="${NAGKILLER_LANG:-}"
  if [ -z "$l" ] && [ "$(uname -s)" = Darwin ]; then
    l="$(defaults read -g AppleLanguages 2>/dev/null | tr -d ' "(),\n' | cut -c1-2)"
  fi
  [ -n "$l" ] || l="${LANGUAGE:-${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}}"
  l="$(printf '%s' "$l" | cut -c1-2 | tr '[:upper:]' '[:lower:]')"
  case "$l" in de|pl|fr|es|it|ms|th) printf '%s' "$l" ;; *) printf en ;; esac
}
NK_LANG="$(nk_lang)"
nk_words_en
[ "$NK_LANG" = en ] || "nk_words_$NK_LANG"
# t name [values...]: the words for name, with %s filled in
t() { local v="W_$1"; shift; # shellcheck disable=SC2059  # the words are the format
  printf "${!v}" "$@"; }

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
LOG="$WORK/install-log.txt"
exec > >(tee "$LOG") 2>&1
echo "($(date '+%Y-%m-%d %H:%M %z'), $(uname -sm), $( (sw_vers -productVersion || uname -r) 2>/dev/null | head -1), install mac, $NK_LANG)"
send_log() {
  [ -s "$LOG" ] || return 0
  t send1; echo
  t send2; echo
  t send3 "$LOG"; echo
  case "$(ask "$(t send_q)")" in y|Y|yes|Yes|YES|j|ja|Ja|t|tak|o|oui|s|si|sí|sì|ya|Ya|ใช่) ;; *) return 0 ;; esac
  local body reply code
  # progress bars and colours out, your home folder as ~, then JSON by hand (no jq or python
  # on a stock Mac)
  body="$(tail -c 60000 "$LOG" | tr '\r' '\n' | grep -v -E '^[#=O~ -]+[0-9.]*%?$' \
    | awk -v h="$HOME" 'BEGIN { ORS = ""; bs = sprintf("%c", 92); q = sprintf("%c", 34); esc = sprintf("%c", 27) }
      { s = $0
        if (h != "") while ((i = index(s, h)) > 0) s = substr(s, 1, i - 1) "~" substr(s, i + length(h))
        out = ""; skip = 0
        for (i = 1; i <= length(s); i++) {
          c = substr(s, i, 1)
          if (c == esc) { skip = 1; continue }                       # colour codes: ESC [ ... letter
          if (skip) { if (c ~ /[A-Za-z]/) skip = 0; continue }
          if (c == bs || c == q) out = out bs c
          else if (c == "\t") out = out bs "t"
          else if (c >= " " || c > "~") out = out c
        }
        print out bs "n" }')"
  reply="$(printf '{"report":"Nag Killer car report (installer log: install mac)\\n%s","app":"installer-mac","build":"","car":""}' "$body" \
    | curl -fsS -m 30 -H 'Content-Type: application/json' --data-binary @- https://nag-killer.tbsonline.workers.dev/v1/report 2>&1)"
  code="$(printf '%s' "$reply" | sed -n 's/.*"code":"\([A-Z0-9]*\)".*/\1/p')"
  if [ -n "$code" ]; then
    printf '\n%s\n%s\n\n' "$(t sent "$code")" "$(t sent2 "https://github.com/$REPO/issues")"
  else
    t send_fail "$reply"; echo
  fi
}

note() { printf '\n%s\n' "$*"; }   # not "say": that is the Mac's talking command
die() { printf '\n%s\n\n' "$(t stopped "$*")"; send_log; read -r -p "$(t close) " _; exit 1; }
ask() { local a; read -r -p "$1 " a; printf '%s' "$a"; }

t title; echo
echo "===================="
for k in before before1 before2 before3; do t "$k"; echo; done

# ---- 1. adb (Google's platform-tools)
case "$(uname -s)" in
  Darwin) OS=darwin ;;
  Linux)  OS=linux ;;
  *) die "$(t need_unix)" ;;
esac
ADB="$(command -v adb || true)"
if [ -z "$ADB" ]; then
  ADB="$WORK/platform-tools/adb"
  if [ ! -x "$ADB" ]; then
    note "$(t dl_adb)"
    curl -fL --progress-bar -o "$WORK/platform-tools.zip" \
      "https://dl.google.com/android/repository/platform-tools-latest-$OS.zip" \
      || die "$(t no_adb_dl)"
    (cd "$WORK" && unzip -q -o platform-tools.zip) || die "$(t no_unzip)"
    xattr -dr com.apple.quarantine "$WORK/platform-tools" 2>/dev/null || true
  fi
fi
[ -x "$ADB" ] || die "$(t adb_missing)"

# ---- 2. the app
APK="${NAGKILLER_APK:-}"
if [ -z "$APK" ] && [ -f "$HERE/naglab.apk" ]; then APK="$HERE/naglab.apk"; fi
if [ -z "$APK" ]; then
  APK="$WORK/naglab.apk"
  note "$(t dl_app)"
  curl -fL --progress-bar -o "$APK" "https://github.com/$REPO/releases/latest/download/naglab.apk" \
    || die "$(t no_app_dl)"
fi
[ -s "$APK" ] || die "$(t apk_empty "$APK")"
WD="$WORK/naglab_watchdog.sh"
if [ -f "$HERE/naglab_watchdog.sh" ]; then WD="$HERE/naglab_watchdog.sh"
else curl -fsL -o "$WD" "https://github.com/$REPO/releases/latest/download/naglab_watchdog.sh" || WD=""; fi

# ---- 3. find the car: anything on this Wi-Fi answering on the debugging port
# -G (give up connecting after a second) is the Mac's nc; elsewhere it is -w. Trying one and
# then the other made every address with nothing on it wait out a 75 second connect on a Mac
# (13 Nov 2026: the search took 76 s per network instead of a couple).
if [ "$OS" = darwin ]; then probe() { nc -z -G 1 "$1" 5555 >/dev/null 2>&1; }
else probe() { nc -z -w 1 "$1" 5555 >/dev/null 2>&1; }; fi
find_cars() {
  local ip base i
  # ifconfig on a Mac; ip on Linux, where ifconfig often isn't installed
  for ip in $( { ifconfig 2>/dev/null | awk '/inet / {sub(/^addr:/, "", $2); print $2}'
                 ip -4 -o addr show 2>/dev/null | awk '{split($4, a, "/"); print a[1]}'; } \
               | grep -E '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' | grep -v -E '^(127|169\.254)\.' | sort -u); do
    base="${ip%.*}"
    for i in $(seq 1 254); do
      ( probe "$base.$i" && echo "$base.$i" ) &
    done
    wait
  done | sort -u
}
IP="${NAGKILLER_IP:-}"
while [ -z "$IP" ]; do
  note "$(t looking)"
  FOUND="$(find_cars)"
  N=$(printf '%s\n' "$FOUND" | grep -c . || true)
  if [ "$N" = 1 ]; then
    IP="$FOUND"; t found "$IP"; echo
  elif [ "$N" -gt 1 ]; then
    t many; echo
    # shellcheck disable=SC2086  # one address per line
    printf '  %s\n' $FOUND
    t where_ip; echo
    IP="$(ask "$(t type_addr)")"
  else
    t not_found; echo
    t where_ip; echo
    IP="$(ask "$(t again_or_addr)")"
  fi
done
SER="$IP:5555"
probe "$IP" || die "$(t no_answer "$IP")"

# ---- 4. connect, and wait for "Allow USB debugging?" on the car
# Said BEFORE connecting: the car's question pops up straight away, and said after it an owner
# who had already tapped Allow went looking for a box that was gone (issue #37).
note "$(t allow)"
t allow_wait; echo
"$ADB" disconnect "$SER" >/dev/null 2>&1
"$ADB" connect "$SER" >/dev/null 2>&1
TOLD=1
KICKED=0
for TRY in $(seq 1 60); do
  STATE="$("$ADB" -s "$SER" get-state 2>&1 | tr -d '\r')"
  [ "$STATE" = device ] && break
  if [ "$TOLD" = 0 ]; then
    note "$(t allow_look)"
    TOLD=1
  fi
  # Not even asking after a while: adb on this computer can get stuck while the car answers
  # fine. Restarting it once is what fixes that.
  case "$STATE" in
    *unauthorized*) ;;
    *) if [ "$TRY" -ge 8 ] && [ "$KICKED" = 0 ]; then "$ADB" kill-server >/dev/null 2>&1; KICKED=1; fi ;;
  esac
  sleep 2
  "$ADB" connect "$SER" >/dev/null 2>&1
done
[ "${STATE:-}" = device ] || die "$(t not_allowed)"
A() { "$ADB" -s "$SER" "$@" </dev/null; }   # (adb must not swallow what is typed at the questions)

# ---- 5. make sure it's a BYD screen before installing anything
if ! A shell pm list packages 2>/dev/null | grep -q -i "byd"; then
  MODEL="$(A shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  t not_byd "$IP" "$MODEL"; echo
  case "$(ask "$(t install_anyway)")" in yes|Yes|YES|ja|Ja|tak|Tak|oui|Oui|sí|Sí|sì|Sì|si|Si|ya|Ya|ใช่) ;; *) die "$(t nothing_installed)" ;; esac
fi

# ---- 6. install and set up
# Nothing of Nag Killer on the car (a service visit wiped it, or it was removed with everything),
# but the remover saved the settings on this computer: offer to put them back after installing.
RESTORE=""
listed() { A shell pm list packages "$@" 2>/dev/null | tr -d '\r' | grep -q "^package:$PKG\$"; }
if ! listed -u "$PKG"; then
  for f in "$HERE/nag-killer-backup/settings-backup.txt" \
           "$HOME/Downloads/nag-killer/nag-killer-backup/settings-backup.txt" \
           "$HOME/nag-killer/nag-killer-backup/settings-backup.txt"; do
    [ -s "$f" ] || continue
    head -1 "$f" | grep -q '^nag-killer-settings ' || continue
    if [ -z "$RESTORE" ] || [ "$f" -nt "$RESTORE" ]; then RESTORE="$f"; fi
  done
fi
if [ -n "$RESTORE" ]; then
  MADE="$(awk -F'\t' '$1 == "made" {print int($2 / 1000); exit}' "$RESTORE")"
  WHEN="$(date -r "${MADE:-0}" '+%Y-%m-%d %H:%M' 2>/dev/null || date -d "@${MADE:-0}" '+%Y-%m-%d %H:%M' 2>/dev/null)"
  echo
  case "$(ask "$(t restore_q "${WHEN:-?}")")" in n*|N*|tidak*|Tidak*|ไม่*) RESTORE="" ;; esac
fi
note "$(t installing)"
OUT="$(A install -r "$APK" 2>&1)"
# The car has a newer version than the latest release (a test version), or the kept settings
# of one: put back the copy uninstall-mac.command saved when it took the app off.
case "$OUT" in *VERSION_DOWNGRADE*)
  SAVED=""
  for f in "$HERE"/nag-killer-backup/naglab-*.apk; do
    [ -f "$f" ] || continue
    if [ -z "$SAVED" ] || [ "$f" -nt "$SAVED" ]; then SAVED="$f"; fi
  done
  if [ -n "$SAVED" ]; then
    t newer_back "$(basename "$SAVED")"; echo
    OUT="$(A install -r "$SAVED" 2>&1)"
  fi ;;
esac
if ! printf '%s' "$OUT" | grep -q Success; then
  printf '%s\n' "$OUT" | tail -3
  case "$OUT" in
    *VERSION_DOWNGRADE*) die "$(t err_downgrade uninstall-mac.command)" ;;
    *UPDATE_INCOMPATIBLE*|*SIGNATURES*) die "$(t err_signature "\"$ADB\" -s $SER uninstall $PKG")" ;;
    *) die "$(t err_failed)" ;;
  esac
fi
# lets the system bring the app back after the car shuts it down
A shell cmd notification allow_listener "$PKG/$PKG.NagListener" >/dev/null 2>&1 \
  || { t note_listener; echo; }
# lets the floating button show over other apps
A shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 \
  || { t note_overlay; echo; }
# lets the mini Live window show on the home screen only (0.10.17); without it, it shows everywhere
A shell appops set "$PKG" GET_USAGE_STATS allow >/dev/null 2>&1 || true
# lets the app switch debugging back on when the car turns it off (Keep debugging on)
A shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
# background helper (brings the app back within seconds of a restart)
if [ -n "$WD" ] && [ -s "$WD" ]; then
  # /data/local/tmp, or shared storage where the car locks it (Shark 6, #22)
  # shellcheck disable=SC2016  # runs on the car
  DIR=$(A shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do mkdir -p "$d" 2>/dev/null; if ( : > "$d/.naglab_w" ) 2>/dev/null; then rm -f "$d/.naglab_w"; echo "$d"; exit 0; fi; done; echo /data/local/tmp' | tr -d '\r')
  A push "$WD" "$DIR/naglab_watchdog.sh" >/dev/null 2>&1
  # shellcheck disable=SC2016  # runs on the car
  A shell "D=$DIR; "'S=$D/naglab_watchdog.sh; chmod 755 $S; rm -f $D/naglab_watchdog.disabled;
    P=$(cat $D/naglab_watchdog.pid 2>/dev/null);
    if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q naglab_watchdog /proc/$P/cmdline 2>/dev/null; then
      kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi;
    rm -f $D/naglab_watchdog.pid;
    case "$D" in /data/local/tmp) setsid nohup sh "$S" >/dev/null 2>&1 </dev/null & ;;
    *) setsid nohup sh -c "$(cat "$S")" "$S" >/dev/null 2>&1 </dev/null & ;; esac' >/dev/null 2>&1
  # (shared storage: run from memory, any app can write the file there)
fi
A shell am start -n "$PKG/.MainActivity" >/dev/null 2>&1
if [ -n "$RESTORE" ]; then
  # The saved copy goes to the app as base64 in broadcasts, a piece at a time (Android 11
  # keeps adb out of the app's own folders); it answers "got N" and, after the last piece,
  # "restored ..." or "failed ...", then restarts itself. No answer = a version without it.
  note "$(t restoring)"
  B64="$(base64 < "$RESTORE" | tr -d '\r\n')"
  PARTS=$(( (${#B64} + 19999) / 20000 ))
  send_settings() {   # leaves the app's last answer in GOT
    PART=0; GOT=""
    while [ "$PART" -lt "$PARTS" ]; do
      GOT="$(A shell am broadcast -f 32 -n "$PKG/.SettingsBackup" -a "$PKG.RESTORE_SETTINGS" --ei part "$PART" \
        --ei parts "$PARTS" --es data "${B64:$((PART * 20000)):20000}" 2>/dev/null | tr -d '\r' | sed -n 's/.*data="\([^"]*\)".*/\1/p')"
      [ "$GOT" = "got $PART" ] || break
      PART=$((PART + 1))
    done
  }
  send_settings
  if [ -z "$GOT" ]; then
    # No answer: the latest release is older than the version that made this copy (a test
    # version) and can't take it. The remover saved that version's app file next to the copy:
    # put it on over the release (same key, newer, so it installs as an update) and ask again.
    # Without this a wiped car could never get a test version's settings back: the next run
    # finds the app installed and doesn't offer them.
    # (The file of the very version named in the copy; failing that, the newest one saved.)
    SAVED=""
    MADE_BY="$(awk -F'\t' '$1 == "app" {print $2; exit}' "$RESTORE" | tr -cd '0-9A-Za-z._-')"
    if [ -n "$MADE_BY" ] && [ -f "$(dirname "$RESTORE")/naglab-$MADE_BY.apk" ]; then
      SAVED="$(dirname "$RESTORE")/naglab-$MADE_BY.apk"
    else
      for f in "$(dirname "$RESTORE")"/naglab-*.apk; do
        [ -f "$f" ] || continue
        if [ -z "$SAVED" ] || [ "$f" -nt "$SAVED" ]; then SAVED="$f"; fi
      done
    fi
    if [ -n "$SAVED" ]; then
      t newer_back "$(basename "$SAVED")"; echo
      if A install -r "$SAVED" 2>&1 | grep -q Success; then
        A shell am start -n "$PKG/.MainActivity" >/dev/null 2>&1
        send_settings
      fi
    fi
  fi
  case "$GOT" in
    restored*) t restored; echo
      sleep 2
      A shell am start -n "$PKG/.MainActivity" >/dev/null 2>&1 ;;
    "") t restore_old; echo ;;
    *) t restore_failed "${GOT#failed }"; echo ;;
  esac
fi
VER="$(A shell dumpsys package "$PKG" 2>/dev/null | awk -F= '/versionName/ {print $2; exit}' | tr -d '\r')"

note "$(t finished "${VER:-}")"
t done2; echo
t done3; echo
echo
t done_tip; echo
echo
read -r -p "$(t close) " _
