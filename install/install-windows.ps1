# Nag Killer installer for Windows. Run it by double-clicking install-windows.bat.
# It downloads Google's adb and the latest Nag Killer, finds the car on your Wi-Fi, installs
# the app and sets it up. Everything it downloads goes in a "nag-killer-install" folder next to
# this file, which you can delete afterwards.
#
#   $env:NAGKILLER_APK = "C:\path\naglab.apk"   install this file instead of the latest release
#   $env:NAGKILLER_IP  = "192.168.1.50"         skip the search and use this address
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$Repo = "jasoisjaso/byd-nag-killer"
$Pkg = "au.jaso.naglab"
# Where its files go: next to this file, or, when it's run with the one line from the install
# page (no file: irm | iex), a "nag-killer" folder in Downloads. Installer and remover use the
# same place, so the remover's saved copy is found again.
if ($MyInvocation.MyCommand.Path) { $Here = Split-Path -Parent $MyInvocation.MyCommand.Path }
else {
    $Here = Join-Path $env:USERPROFILE "Downloads\nag-killer"
    if (-not (Test-Path (Join-Path $env:USERPROFILE "Downloads"))) { $Here = Join-Path $env:USERPROFILE "nag-killer" }
    New-Item -ItemType Directory -Force -Path $Here | Out-Null
}
$Work = Join-Path $Here "nag-killer-install"
New-Item -ItemType Directory -Force -Path $Work | Out-Null

# ---- words: in Windows' language when the installer has it (install/words.tsv).
# $env:NAGKILLER_LANG = "fr" picks one.
# ---- words: made by tools/installer-words.py from install/words.tsv. Edit them there.
$NkWords = @{
  'en' = @{
    'title' = 'Nag Killer installer'
    'before' = 'Before you start, in the car (parked, on the same Wi-Fi as this computer):'
    'before1' = '  Settings > System > Version. Tap the white words "Factory reset" 7 times'
    'before2' = '  (NOT the blue Reset button), turn the screen upright, and tap'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". The README has this step in full.'
    'need_unix' = 'This installer is for Mac and Linux. On Windows use install-windows.bat.'
    'dl_adb' = 'Downloading Google''s adb tool...'
    'no_adb_dl' = 'Couldn''t download adb. Check this computer''s internet connection.'
    'no_unzip' = 'Couldn''t unzip adb.'
    'adb_missing' = 'adb is missing.'
    'dl_app' = 'Downloading the latest Nag Killer...'
    'no_app_dl' = 'Couldn''t download Nag Killer from GitHub.'
    'apk_empty' = 'The app file is missing or empty: {0}'
    'looking' = 'Looking for the car on your Wi-Fi (a few seconds)...'
    'found' = 'Found it at {0}.'
    'many' = 'More than one device answered:'
    'type_addr' = 'Type the car''s address (Settings > Wi-Fi > your network on the car):'
    'not_found' = 'Didn''t find the car. Check debugging is on and the car is on the same Wi-Fi as this computer.'
    'where_ip' = 'Where to find it: on the car, Settings > Wi-Fi, tap the network it''s connected to. Its IP address shows there (looks like 192.168.1.50).'
    'again_or_addr' = 'Press Enter to look again, or type the car''s address (e.g. 192.168.1.50):'
    'no_answer' = 'Nothing is answering at {0}. Is debugging on in the car, and is it on this Wi-Fi?'
    'allow' = 'The car''s screen will ask "Allow USB debugging?". Tick "Always allow" and tap Allow.'
    'allow_wait' = 'Already tapped Allow? Then just wait here.'
    'allow_look' = 'Look at the car''s screen: when it asks "Allow USB debugging?", tick "Always allow" and tap Allow.'
    'not_allowed' = 'The car didn''t allow the connection. Run this again and tap Allow on the car''s screen.'
    'not_byd' = 'The device at {0} ("{1}") doesn''t look like a BYD car screen.'
    'install_anyway' = 'Install anyway? Type yes to go on:'
    'nothing_installed' = 'Nothing was installed.'
    'installing' = 'Installing Nag Killer on the car...'
    'newer_back' = 'The car had a newer version than the latest release. Putting that one back ({0})...'
    'err_downgrade' = 'The car has a newer version than this one, or the kept settings of one. To go back to this version, remove everything first: run {0} (next to this installer on GitHub) and pick 2. That clears its settings. Then run this again.'
    'err_signature' = 'The car has a copy from a different source. Remove it first:  {0}  then run this again.'
    'err_failed' = 'The install failed (the message is above).'
    'note_listener' = 'Note: couldn''t set the restart permission. The app will ask in the car.'
    'note_overlay' = 'Note: couldn''t set the floating button permission.'
    'finished' = 'Done. Nag Killer {0} is installed and open on the car''s screen.'
    'done2' = 'Pick the nags you want kept off in the car. You don''t need this computer again.'
    'done3' = 'You can delete the "nag-killer-install" folder.'
    'done_tip' = 'Nag Killer is free. If it''s worth a coffee to you: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Press Enter to close.'
    'stopped' = 'STOPPED: {0}'
    'send1' = 'Want help? This can send what this window shows to the Nag Killer developer.'
    'send2' = 'It''s only the steps above: the Wi-Fi addresses it tried and what the car answered.'
    'send3' = 'Your name and folders aren''t in it. A copy stays in: {0}'
    'send_q' = 'Send it? Type y and press Enter, or just press Enter to skip:'
    'sent' = 'Sent. Your code is  {0}'
    'sent2' = 'Post it in a new issue ({0}) or reply with it where you asked for help.'
    'send_fail' = 'Couldn''t send it ({0}). You can attach the log file above to an issue instead.'
    'restore_q' = 'Found your saved Nag Killer settings from {0} (settings, drivers, trips). Put them back? Press Enter for yes, or type no:'
    'restoring' = 'Putting your settings back...'
    'restored' = 'Your settings, drivers and trips are back.'
    'restore_old' = 'This version of Nag Killer can''t take saved settings (0.10.17-exp5 or newer can). Your copy is still in the nag-killer-backup folder.'
    'restore_failed' = 'Your settings couldn''t be put back ({0}). Your copy is still in the nag-killer-backup folder.'
  }
  'de' = @{
    'title' = 'Nag Killer Installer'
    'before' = 'Bevor es losgeht, im Auto (geparkt, im selben WLAN wie dieser Computer):'
    'before1' = '  Einstellungen > System > Version. Tippe 7-mal auf die wei\u00dfe Schrift "Factory reset"'
    'before2' = '  (Werkseinstellungen, NICHT der blaue Knopf), dreh den Bildschirm hochkant und tippe auf'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". Genauer: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Dieser Installer ist f\u00fcr Mac und Linux. Unter Windows install-windows.bat verwenden.'
    'dl_adb' = 'Lade Googles adb-Werkzeug herunter...'
    'no_adb_dl' = 'adb lie\u00df sich nicht herunterladen. Pr\u00fcfe die Internetverbindung dieses Computers.'
    'no_unzip' = 'adb lie\u00df sich nicht entpacken.'
    'adb_missing' = 'adb fehlt.'
    'dl_app' = 'Lade das neueste Nag Killer herunter...'
    'no_app_dl' = 'Nag Killer lie\u00df sich nicht von GitHub herunterladen.'
    'apk_empty' = 'Die App-Datei fehlt oder ist leer: {0}'
    'looking' = 'Suche das Auto im WLAN (ein paar Sekunden)...'
    'found' = 'Gefunden unter {0}.'
    'many' = 'Mehr als ein Ger\u00e4t hat geantwortet:'
    'type_addr' = 'Tippe die Adresse des Autos ein (im Auto: Einstellungen > WLAN > dein Netz):'
    'not_found' = 'Auto nicht gefunden. Pr\u00fcfe, ob Debugging an ist und das Auto im selben WLAN ist wie dieser Computer.'
    'where_ip' = 'So findest du sie: im Auto Einstellungen > WLAN, auf das verbundene Netz tippen. Dort steht die IP-Adresse (sieht aus wie 192.168.1.50).'
    'again_or_addr' = 'Enter dr\u00fccken, um noch einmal zu suchen, oder die Adresse des Autos eintippen (z. B. 192.168.1.50):'
    'no_answer' = 'Unter {0} antwortet nichts. Ist Debugging im Auto an, und ist es in diesem WLAN?'
    'allow' = 'Der Bildschirm des Autos fragt "USB-Debugging zulassen?". Haken bei "Immer zulassen" setzen und Zulassen tippen.'
    'allow_wait' = 'Schon auf Zulassen getippt? Dann einfach hier warten.'
    'allow_look' = 'Schau auf den Bildschirm des Autos: wenn er "USB-Debugging zulassen?" fragt, Haken bei "Immer zulassen" setzen und Zulassen tippen.'
    'not_allowed' = 'Das Auto hat die Verbindung nicht zugelassen. Starte das hier noch einmal und tippe im Auto auf Zulassen.'
    'not_byd' = 'Das Ger\u00e4t unter {0} ("{1}") sieht nicht wie ein BYD-Bildschirm aus.'
    'install_anyway' = 'Trotzdem installieren? Zum Weitermachen ja tippen:'
    'nothing_installed' = 'Es wurde nichts installiert.'
    'installing' = 'Installiere Nag Killer im Auto...'
    'newer_back' = 'Im Auto war eine neuere Version als die aktuelle. Sie wird wiederhergestellt ({0})...'
    'err_downgrade' = 'Im Auto ist eine neuere Version oder deren aufbewahrte Einstellungen. Um zu dieser Version zur\u00fcckzugehen, zuerst alles entfernen: {0} ausf\u00fchren (neben diesem Installer auf GitHub) und 2 w\u00e4hlen. Das l\u00f6scht die Einstellungen. Danach das hier noch einmal starten.'
    'err_signature' = 'Im Auto ist eine Kopie aus einer anderen Quelle. Zuerst entfernen:  {0}  dann das hier noch einmal starten.'
    'err_failed' = 'Die Installation ist fehlgeschlagen (die Meldung steht oben).'
    'note_listener' = 'Hinweis: die Neustart-Berechtigung lie\u00df sich nicht setzen. Die App fragt im Auto danach.'
    'note_overlay' = 'Hinweis: die Berechtigung f\u00fcr den schwebenden Knopf lie\u00df sich nicht setzen.'
    'finished' = 'Fertig. Nag Killer {0} ist installiert und auf dem Bildschirm des Autos offen.'
    'done2' = 'W\u00e4hle im Auto die Warnungen, die aus bleiben sollen. Den Computer brauchst du nicht mehr.'
    'done3' = 'Den Ordner "nag-killer-install" kannst du l\u00f6schen.'
    'done_tip' = 'Nag Killer ist kostenlos. Wenn es dir einen Kaffee wert ist: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Enter dr\u00fccken zum Schlie\u00dfen.'
    'stopped' = 'ANGEHALTEN: {0}'
    'send1' = 'Hilfe gew\u00fcnscht? Das hier kann den Inhalt dieses Fensters an den Nag-Killer-Entwickler schicken.'
    'send2' = 'Es sind nur die Schritte oben: die WLAN-Adressen, die es probiert hat, und was das Auto geantwortet hat.'
    'send3' = 'Dein Name und deine Ordner sind nicht dabei. Eine Kopie bleibt in: {0}'
    'send_q' = 'Schicken? y tippen und Enter dr\u00fccken, oder nur Enter zum \u00dcberspringen:'
    'sent' = 'Geschickt. Dein Code:  {0}'
    'sent2' = 'Poste ihn in einem neuen Issue ({0}) oder dort, wo du um Hilfe gefragt hast.'
    'send_fail' = 'Schicken ging nicht ({0}). Du kannst die Log-Datei oben stattdessen an ein Issue h\u00e4ngen.'
    'restore_q' = 'Gespeicherte Nag-Killer-Einstellungen vom {0} gefunden (Einstellungen, Fahrer, Fahrten). Wiederherstellen? Enter f\u00fcr ja, oder nein eingeben:'
    'restoring' = 'Einstellungen werden wiederhergestellt...'
    'restored' = 'Ihre Einstellungen, Fahrer und Fahrten sind wieder da.'
    'restore_old' = 'Diese Nag-Killer-Version kann keine gespeicherten Einstellungen \u00fcbernehmen (ab 0.10.17-exp5). Ihre Kopie liegt weiter im Ordner nag-killer-backup.'
    'restore_failed' = 'Die Einstellungen konnten nicht wiederhergestellt werden ({0}). Ihre Kopie liegt weiter im Ordner nag-killer-backup.'
  }
  'pl' = @{
    'title' = 'Instalator Nag Killera'
    'before' = 'Zanim zaczniesz, w samochodzie (na postoju, w tej samej sieci Wi-Fi co ten komputer):'
    'before1' = '  Ustawienia > System > Wersja. Stuknij 7 razy w bia\u0142y napis "Factory reset"'
    'before2' = '  (ustawienia fabryczne, NIE niebieski przycisk), obr\u00f3\u0107 ekran pionowo i stuknij'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". Dok\u0142adniej: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Ten instalator jest dla Maca i Linuksa. Na Windows u\u017cyj install-windows.bat.'
    'dl_adb' = 'Pobieram narz\u0119dzie adb od Google...'
    'no_adb_dl' = 'Nie uda\u0142o si\u0119 pobra\u0107 adb. Sprawd\u017a po\u0142\u0105czenie internetowe tego komputera.'
    'no_unzip' = 'Nie uda\u0142o si\u0119 rozpakowa\u0107 adb.'
    'adb_missing' = 'Brakuje adb.'
    'dl_app' = 'Pobieram najnowszego Nag Killera...'
    'no_app_dl' = 'Nie uda\u0142o si\u0119 pobra\u0107 Nag Killera z GitHuba.'
    'apk_empty' = 'Brakuje pliku aplikacji albo jest pusty: {0}'
    'looking' = 'Szukam samochodu w Wi-Fi (kilka sekund)...'
    'found' = 'Znaleziony pod adresem {0}.'
    'many' = 'Odpowiedzia\u0142o wi\u0119cej ni\u017c jedno urz\u0105dzenie:'
    'type_addr' = 'Wpisz adres samochodu (w samochodzie: Ustawienia > Wi-Fi > Twoja sie\u0107):'
    'not_found' = 'Nie znaleziono samochodu. Sprawd\u017a, czy debugowanie jest w\u0142\u0105czone i samoch\u00f3d jest w tej samej sieci Wi-Fi co komputer.'
    'where_ip' = 'Gdzie go znale\u017a\u0107: w samochodzie Ustawienia > Wi-Fi, stuknij po\u0142\u0105czon\u0105 sie\u0107. Tam jest adres IP (wygl\u0105da jak 192.168.1.50).'
    'again_or_addr' = 'Naci\u015bnij Enter, aby szuka\u0107 ponownie, albo wpisz adres samochodu (np. 192.168.1.50):'
    'no_answer' = 'Pod adresem {0} nic nie odpowiada. Czy debugowanie w samochodzie jest w\u0142\u0105czone i czy jest w tej sieci Wi-Fi?'
    'allow' = 'Ekran samochodu zapyta "Zezwoli\u0107 na debugowanie USB?". Zaznacz "Zawsze zezwalaj" i stuknij Zezw\u00f3l.'
    'allow_wait' = 'Ju\u017c stukni\u0119te Zezw\u00f3l? To po prostu poczekaj.'
    'allow_look' = 'Sp\u00f3jrz na ekran samochodu: gdy zapyta "Zezwoli\u0107 na debugowanie USB?", zaznacz "Zawsze zezwalaj" i stuknij Zezw\u00f3l.'
    'not_allowed' = 'Samoch\u00f3d nie zezwoli\u0142 na po\u0142\u0105czenie. Uruchom to jeszcze raz i stuknij Zezw\u00f3l na ekranie samochodu.'
    'not_byd' = 'Urz\u0105dzenie pod adresem {0} ("{1}") nie wygl\u0105da na ekran samochodu BYD.'
    'install_anyway' = 'Zainstalowa\u0107 mimo to? Wpisz tak, aby kontynuowa\u0107:'
    'nothing_installed' = 'Nic nie zosta\u0142o zainstalowane.'
    'installing' = 'Instaluj\u0119 Nag Killera w samochodzie...'
    'newer_back' = 'W samochodzie by\u0142a nowsza wersja ni\u017c najnowsze wydanie. Przywracam j\u0105 ({0})...'
    'err_downgrade' = 'W samochodzie jest nowsza wersja albo jej zachowane ustawienia. Aby wr\u00f3ci\u0107 do tej wersji, najpierw usu\u0144 wszystko: uruchom {0} (obok tego instalatora na GitHubie) i wybierz 2. To czy\u015bci ustawienia. Potem uruchom to jeszcze raz.'
    'err_signature' = 'W samochodzie jest kopia z innego \u017ar\u00f3d\u0142a. Najpierw j\u0105 usu\u0144:  {0}  potem uruchom to jeszcze raz.'
    'err_failed' = 'Instalacja si\u0119 nie uda\u0142a (komunikat jest powy\u017cej).'
    'note_listener' = 'Uwaga: nie uda\u0142o si\u0119 ustawi\u0107 uprawnienia do ponownego uruchamiania. Aplikacja zapyta w samochodzie.'
    'note_overlay' = 'Uwaga: nie uda\u0142o si\u0119 ustawi\u0107 uprawnienia dla p\u0142ywaj\u0105cego przycisku.'
    'finished' = 'Gotowe. Nag Killer {0} jest zainstalowany i otwarty na ekranie samochodu.'
    'done2' = 'Wybierz w samochodzie ostrze\u017cenia, kt\u00f3re maj\u0105 zosta\u0107 wy\u0142\u0105czone. Komputer nie b\u0119dzie ju\u017c potrzebny.'
    'done3' = 'Folder "nag-killer-install" mo\u017cesz usun\u0105\u0107.'
    'done_tip' = 'Nag Killer jest darmowy. Je\u015bli jest wart kawy: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Naci\u015bnij Enter, aby zamkn\u0105\u0107.'
    'stopped' = 'ZATRZYMANO: {0}'
    'send1' = 'Potrzebujesz pomocy? Mo\u017cna wys\u0142a\u0107 zawarto\u015b\u0107 tego okna autorowi Nag Killera.'
    'send2' = 'To tylko kroki powy\u017cej: adresy Wi-Fi, kt\u00f3re sprawdza\u0142, i odpowiedzi samochodu.'
    'send3' = 'Nie ma w tym Twojego imienia ani folder\u00f3w. Kopia zostaje w: {0}'
    'send_q' = 'Wys\u0142a\u0107? Wpisz y i naci\u015bnij Enter, albo tylko Enter, aby pomin\u0105\u0107:'
    'sent' = 'Wys\u0142ano. Tw\u00f3j kod:  {0}'
    'sent2' = 'Wklej go w nowym zg\u0142oszeniu ({0}) albo tam, gdzie prosisz o pomoc.'
    'send_fail' = 'Nie uda\u0142o si\u0119 wys\u0142a\u0107 ({0}). Mo\u017cesz zamiast tego do\u0142\u0105czy\u0107 plik logu do zg\u0142oszenia.'
    'restore_q' = 'Znaleziono zapisane ustawienia Nag Killer z {0} (ustawienia, kierowcy, trasy). Przywr\u00f3ci\u0107? Enter = tak, albo wpisz nie:'
    'restoring' = 'Przywracam ustawienia...'
    'restored' = 'Ustawienia, kierowcy i trasy zosta\u0142y przywr\u00f3cone.'
    'restore_old' = 'Ta wersja Nag Killer nie przyjmuje zapisanych ustawie\u0144 (potrafi to 0.10.17-exp5 i nowsze). Kopia jest nadal w folderze nag-killer-backup.'
    'restore_failed' = 'Nie uda\u0142o si\u0119 przywr\u00f3ci\u0107 ustawie\u0144 ({0}). Kopia jest nadal w folderze nag-killer-backup.'
  }
  'fr' = @{
    'title' = 'Installation de Nag Killer'
    'before' = 'Avant de commencer, dans la voiture (\u00e0 l''arr\u00eat, sur le m\u00eame Wi-Fi que cet ordinateur) :'
    'before1' = '  Param\u00e8tres > Syst\u00e8me > Version. Touchez 7 fois les mots blancs "Factory reset"'
    'before2' = '  (r\u00e9initialisation, PAS le bouton bleu), tournez l''\u00e9cran en vertical et touchez'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". En d\u00e9tail : jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Cet installateur est pour Mac et Linux. Sous Windows, utilisez install-windows.bat.'
    'dl_adb' = 'T\u00e9l\u00e9chargement de l''outil adb de Google...'
    'no_adb_dl' = 'Impossible de t\u00e9l\u00e9charger adb. V\u00e9rifiez la connexion internet de cet ordinateur.'
    'no_unzip' = 'Impossible de d\u00e9compresser adb.'
    'adb_missing' = 'adb est introuvable.'
    'dl_app' = 'T\u00e9l\u00e9chargement du dernier Nag Killer...'
    'no_app_dl' = 'Impossible de t\u00e9l\u00e9charger Nag Killer depuis GitHub.'
    'apk_empty' = 'Le fichier de l''app est absent ou vide : {0}'
    'looking' = 'Recherche de la voiture sur votre Wi-Fi (quelques secondes)...'
    'found' = 'Trouv\u00e9e \u00e0 l''adresse {0}.'
    'many' = 'Plus d''un appareil a r\u00e9pondu :'
    'type_addr' = 'Tapez l''adresse de la voiture (dans la voiture : Param\u00e8tres > Wi-Fi > votre r\u00e9seau) :'
    'not_found' = 'Voiture introuvable. V\u00e9rifiez que le d\u00e9bogage est activ\u00e9 et que la voiture est sur le m\u00eame Wi-Fi que cet ordinateur.'
    'where_ip' = 'O\u00f9 la trouver : dans la voiture, Param\u00e8tres > Wi-Fi, touchez le r\u00e9seau connect\u00e9. L''adresse IP s''affiche (du type 192.168.1.50).'
    'again_or_addr' = 'Appuyez sur Entr\u00e9e pour chercher \u00e0 nouveau, ou tapez l''adresse de la voiture (ex. 192.168.1.50) :'
    'no_answer' = 'Rien ne r\u00e9pond \u00e0 l''adresse {0}. Le d\u00e9bogage est-il activ\u00e9 dans la voiture, et est-elle sur ce Wi-Fi ?'
    'allow' = 'L''\u00e9cran de la voiture va demander "Autoriser le d\u00e9bogage USB ?" (Allow USB debugging?). Cochez "Toujours autoriser" (Always allow) et touchez Autoriser.'
    'allow_wait' = 'D\u00e9j\u00e0 touch\u00e9 Autoriser ? Alors patientez ici.'
    'allow_look' = 'Regardez l''\u00e9cran de la voiture : quand il demande "Autoriser le d\u00e9bogage USB ?", cochez "Toujours autoriser" et touchez Autoriser.'
    'not_allowed' = 'La voiture n''a pas autoris\u00e9 la connexion. Relancez ceci et touchez Autoriser sur l''\u00e9cran de la voiture.'
    'not_byd' = 'L''appareil \u00e0 l''adresse {0} ("{1}") ne ressemble pas \u00e0 un \u00e9cran de voiture BYD.'
    'install_anyway' = 'Installer quand m\u00eame ? Tapez oui pour continuer :'
    'nothing_installed' = 'Rien n''a \u00e9t\u00e9 install\u00e9.'
    'installing' = 'Installation de Nag Killer dans la voiture...'
    'newer_back' = 'La voiture avait une version plus r\u00e9cente que la derni\u00e8re sortie. Elle est remise ({0})...'
    'err_downgrade' = 'La voiture a une version plus r\u00e9cente, ou les r\u00e9glages gard\u00e9s d''une version plus r\u00e9cente. Pour revenir \u00e0 celle-ci, retirez d''abord tout : lancez {0} (\u00e0 c\u00f4t\u00e9 de cet installateur sur GitHub) et choisissez 2. Cela efface ses r\u00e9glages. Puis relancez ceci.'
    'err_signature' = 'La voiture a une copie d''une autre source. Retirez-la d''abord :  {0}  puis relancez ceci.'
    'err_failed' = 'L''installation a \u00e9chou\u00e9 (le message est au-dessus).'
    'note_listener' = 'Remarque : impossible de donner la permission de red\u00e9marrage. L''app la demandera dans la voiture.'
    'note_overlay' = 'Remarque : impossible de donner la permission du bouton flottant.'
    'finished' = 'Termin\u00e9. Nag Killer {0} est install\u00e9 et ouvert sur l''\u00e9cran de la voiture.'
    'done2' = 'Choisissez dans la voiture les alertes \u00e0 garder d\u00e9sactiv\u00e9es. Vous n''avez plus besoin de cet ordinateur.'
    'done3' = 'Vous pouvez supprimer le dossier "nag-killer-install".'
    'done_tip' = 'Nag Killer est gratuit. S''il vaut un caf\u00e9 pour vous : jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Appuyez sur Entr\u00e9e pour fermer.'
    'stopped' = 'ARR\u00caT\u00c9 : {0}'
    'send1' = 'Besoin d''aide ? Ceci peut envoyer le contenu de cette fen\u00eatre au d\u00e9veloppeur de Nag Killer.'
    'send2' = 'Ce ne sont que les \u00e9tapes ci-dessus : les adresses Wi-Fi essay\u00e9es et ce que la voiture a r\u00e9pondu.'
    'send3' = 'Votre nom et vos dossiers n''y figurent pas. Une copie reste dans : {0}'
    'send_q' = 'L''envoyer ? Tapez y puis Entr\u00e9e, ou juste Entr\u00e9e pour passer :'
    'sent' = 'Envoy\u00e9. Votre code :  {0}'
    'sent2' = 'Publiez-le dans un nouveau ticket ({0}) ou l\u00e0 o\u00f9 vous avez demand\u00e9 de l''aide.'
    'send_fail' = 'Envoi impossible ({0}). Vous pouvez joindre le fichier journal ci-dessus \u00e0 un ticket.'
    'restore_q' = 'R\u00e9glages Nag Killer sauvegard\u00e9s le {0} trouv\u00e9s (r\u00e9glages, conducteurs, trajets). Les remettre ? Entr\u00e9e pour oui, ou tapez non :'
    'restoring' = 'Remise de vos r\u00e9glages...'
    'restored' = 'Vos r\u00e9glages, conducteurs et trajets sont de retour.'
    'restore_old' = 'Cette version de Nag Killer ne sait pas reprendre des r\u00e9glages sauvegard\u00e9s (0.10.17-exp5 ou plus r\u00e9cente le peut). Votre copie reste dans le dossier nag-killer-backup.'
    'restore_failed' = 'Vos r\u00e9glages n''ont pas pu \u00eatre remis ({0}). Votre copie reste dans le dossier nag-killer-backup.'
  }
  'es' = @{
    'title' = 'Instalador de Nag Killer'
    'before' = 'Antes de empezar, en el coche (aparcado, en el mismo Wi-Fi que este ordenador):'
    'before1' = '  Ajustes > Sistema > Versi\u00f3n. Toca 7 veces las palabras blancas "Factory reset"'
    'before2' = '  (restablecer, NO el bot\u00f3n azul), gira la pantalla en vertical y toca'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". Con detalle: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Este instalador es para Mac y Linux. En Windows usa install-windows.bat.'
    'dl_adb' = 'Descargando la herramienta adb de Google...'
    'no_adb_dl' = 'No se pudo descargar adb. Comprueba la conexi\u00f3n a internet de este ordenador.'
    'no_unzip' = 'No se pudo descomprimir adb.'
    'adb_missing' = 'Falta adb.'
    'dl_app' = 'Descargando el \u00faltimo Nag Killer...'
    'no_app_dl' = 'No se pudo descargar Nag Killer de GitHub.'
    'apk_empty' = 'El archivo de la app falta o est\u00e1 vac\u00edo: {0}'
    'looking' = 'Buscando el coche en tu Wi-Fi (unos segundos)...'
    'found' = 'Encontrado en {0}.'
    'many' = 'Ha respondido m\u00e1s de un dispositivo:'
    'type_addr' = 'Escribe la direcci\u00f3n del coche (en el coche: Ajustes > Wi-Fi > tu red):'
    'not_found' = 'No se encontr\u00f3 el coche. Comprueba que la depuraci\u00f3n est\u00e1 activada y que el coche est\u00e1 en el mismo Wi-Fi que este ordenador.'
    'where_ip' = 'D\u00f3nde encontrarla: en el coche, Ajustes > Wi-Fi, toca la red a la que est\u00e1 conectado. Ah\u00ed aparece la direcci\u00f3n IP (algo como 192.168.1.50).'
    'again_or_addr' = 'Pulsa Intro para buscar otra vez, o escribe la direcci\u00f3n del coche (p. ej. 192.168.1.50):'
    'no_answer' = 'Nada responde en {0}. \u00bfEst\u00e1 activada la depuraci\u00f3n en el coche y est\u00e1 en este Wi-Fi?'
    'allow' = 'La pantalla del coche preguntar\u00e1 "\u00bfPermitir depuraci\u00f3n por USB?" (Allow USB debugging?). Marca "Permitir siempre" (Always allow) y toca Permitir.'
    'allow_wait' = '\u00bfYa has tocado Permitir? Entonces solo espera aqu\u00ed.'
    'allow_look' = 'Mira la pantalla del coche: cuando pregunte "\u00bfPermitir depuraci\u00f3n por USB?", marca "Permitir siempre" y toca Permitir.'
    'not_allowed' = 'El coche no permiti\u00f3 la conexi\u00f3n. Vuelve a ejecutar esto y toca Permitir en la pantalla del coche.'
    'not_byd' = 'El dispositivo en {0} ("{1}") no parece la pantalla de un coche BYD.'
    'install_anyway' = '\u00bfInstalar de todos modos? Escribe s\u00ed para seguir:'
    'nothing_installed' = 'No se ha instalado nada.'
    'installing' = 'Instalando Nag Killer en el coche...'
    'newer_back' = 'El coche ten\u00eda una versi\u00f3n m\u00e1s nueva que la \u00faltima publicada. Se vuelve a poner ({0})...'
    'err_downgrade' = 'El coche tiene una versi\u00f3n m\u00e1s nueva, o los ajustes guardados de una. Para volver a esta, primero quita todo: ejecuta {0} (junto a este instalador en GitHub) y elige 2. Eso borra sus ajustes. Luego vuelve a ejecutar esto.'
    'err_signature' = 'El coche tiene una copia de otro origen. Qu\u00edtala primero:  {0}  y luego vuelve a ejecutar esto.'
    'err_failed' = 'La instalaci\u00f3n ha fallado (el mensaje est\u00e1 arriba).'
    'note_listener' = 'Nota: no se pudo dar el permiso de reinicio. La app lo pedir\u00e1 en el coche.'
    'note_overlay' = 'Nota: no se pudo dar el permiso del bot\u00f3n flotante.'
    'finished' = 'Hecho. Nag Killer {0} est\u00e1 instalado y abierto en la pantalla del coche.'
    'done2' = 'Elige en el coche los avisos que quieres apagados. Ya no necesitas este ordenador.'
    'done3' = 'Puedes borrar la carpeta "nag-killer-install".'
    'done_tip' = 'Nag Killer es gratis. Si para ti vale un caf\u00e9: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Pulsa Intro para cerrar.'
    'stopped' = 'DETENIDO: {0}'
    'send1' = '\u00bfQuieres ayuda? Esto puede enviar lo que muestra esta ventana al desarrollador de Nag Killer.'
    'send2' = 'Son solo los pasos de arriba: las direcciones Wi-Fi que prob\u00f3 y lo que respondi\u00f3 el coche.'
    'send3' = 'No incluye tu nombre ni tus carpetas. Queda una copia en: {0}'
    'send_q' = '\u00bfEnviarlo? Escribe y y pulsa Intro, o solo Intro para saltarlo:'
    'sent' = 'Enviado. Tu c\u00f3digo:  {0}'
    'sent2' = 'Publ\u00edcalo en una nueva incidencia ({0}) o donde pediste ayuda.'
    'send_fail' = 'No se pudo enviar ({0}). Puedes adjuntar el archivo de registro de arriba a una incidencia.'
    'restore_q' = 'Se encontraron los ajustes guardados de Nag Killer del {0} (ajustes, conductores, viajes). \u00bfVolver a ponerlos? Pulse Enter para s\u00ed, o escriba no:'
    'restoring' = 'Volviendo a poner sus ajustes...'
    'restored' = 'Sus ajustes, conductores y viajes han vuelto.'
    'restore_old' = 'Esta versi\u00f3n de Nag Killer no puede recibir ajustes guardados (0.10.17-exp5 o posterior s\u00ed). Su copia sigue en la carpeta nag-killer-backup.'
    'restore_failed' = 'No se pudieron volver a poner sus ajustes ({0}). Su copia sigue en la carpeta nag-killer-backup.'
  }
  'it' = @{
    'title' = 'Installazione di Nag Killer'
    'before' = 'Prima di iniziare, nell''auto (parcheggiata, sullo stesso Wi-Fi di questo computer):'
    'before1' = '  Impostazioni > Sistema > Versione. Tocca 7 volte la scritta bianca "Factory reset"'
    'before2' = '  (ripristino, NON il pulsante blu), gira lo schermo in verticale e tocca'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". Nel dettaglio: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Questa installazione \u00e8 per Mac e Linux. Su Windows usa install-windows.bat.'
    'dl_adb' = 'Scarico lo strumento adb di Google...'
    'no_adb_dl' = 'Impossibile scaricare adb. Controlla la connessione a internet di questo computer.'
    'no_unzip' = 'Impossibile estrarre adb.'
    'adb_missing' = 'Manca adb.'
    'dl_app' = 'Scarico l''ultimo Nag Killer...'
    'no_app_dl' = 'Impossibile scaricare Nag Killer da GitHub.'
    'apk_empty' = 'Il file dell''app manca o \u00e8 vuoto: {0}'
    'looking' = 'Cerco l''auto sul tuo Wi-Fi (qualche secondo)...'
    'found' = 'Trovata su {0}.'
    'many' = 'Ha risposto pi\u00f9 di un dispositivo:'
    'type_addr' = 'Scrivi l''indirizzo dell''auto (nell''auto: Impostazioni > Wi-Fi > la tua rete):'
    'not_found' = 'Auto non trovata. Controlla che il debug sia attivo e che l''auto sia sullo stesso Wi-Fi di questo computer.'
    'where_ip' = 'Dove trovarlo: nell''auto, Impostazioni > Wi-Fi, tocca la rete a cui \u00e8 collegata. L\u00ec c''\u00e8 l''indirizzo IP (tipo 192.168.1.50).'
    'again_or_addr' = 'Premi Invio per cercare di nuovo, o scrivi l''indirizzo dell''auto (per es. 192.168.1.50):'
    'no_answer' = 'Nessuno risponde su {0}. Il debug \u00e8 attivo nell''auto, ed \u00e8 su questo Wi-Fi?'
    'allow' = 'Lo schermo dell''auto chieder\u00e0 "Consentire il debug USB?" (Allow USB debugging?). Spunta "Consenti sempre" (Always allow) e tocca Consenti.'
    'allow_wait' = 'Hai gi\u00e0 toccato Consenti? Allora aspetta qui.'
    'allow_look' = 'Guarda lo schermo dell''auto: quando chiede "Consentire il debug USB?", spunta "Consenti sempre" e tocca Consenti.'
    'not_allowed' = 'L''auto non ha consentito la connessione. Avvia di nuovo questa installazione e tocca Consenti sullo schermo dell''auto.'
    'not_byd' = 'Il dispositivo su {0} ("{1}") non sembra lo schermo di un''auto BYD.'
    'install_anyway' = 'Installare lo stesso? Scrivi s\u00ec per continuare:'
    'nothing_installed' = 'Non \u00e8 stato installato niente.'
    'installing' = 'Installo Nag Killer sull''auto...'
    'newer_back' = 'Sull''auto c''era una versione pi\u00f9 nuova dell''ultima uscita. La rimetto ({0})...'
    'err_downgrade' = 'Sull''auto c''\u00e8 una versione pi\u00f9 nuova di questa, o le impostazioni salvate di una. Per tornare a questa versione, prima togli tutto: avvia {0} (accanto a questa installazione su GitHub) e scegli 2. Cancella le sue impostazioni. Poi avvia di nuovo questa.'
    'err_signature' = 'Sull''auto c''\u00e8 una copia da un''altra fonte. Prima toglila:  {0}  poi avvia di nuovo questa.'
    'err_failed' = 'L''installazione non \u00e8 riuscita (il messaggio \u00e8 qui sopra).'
    'note_listener' = 'Nota: impossibile dare il permesso di riavvio. L''app lo chieder\u00e0 nell''auto.'
    'note_overlay' = 'Nota: impossibile dare il permesso del pulsante flottante.'
    'finished' = 'Fatto. Nag Killer {0} \u00e8 installato e aperto sullo schermo dell''auto.'
    'done2' = 'Scegli nell''auto gli avvisi da tenere spenti. Questo computer non ti serve pi\u00f9.'
    'done3' = 'Puoi cancellare la cartella "nag-killer-install".'
    'done_tip' = 'Nag Killer \u00e8 gratis. Se per te vale un caff\u00e8: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Premi Invio per chiudere.'
    'stopped' = 'FERMATO: {0}'
    'send1' = 'Ti serve aiuto? Si pu\u00f2 inviare quello che mostra questa finestra allo sviluppatore di Nag Killer.'
    'send2' = 'Sono solo i passaggi qui sopra: gli indirizzi Wi-Fi provati e cosa ha risposto l''auto.'
    'send3' = 'Non ci sono il tuo nome n\u00e9 le tue cartelle. Una copia resta in: {0}'
    'send_q' = 'Inviarlo? Scrivi y e premi Invio, o premi solo Invio per saltare:'
    'sent' = 'Inviato. Il tuo codice \u00e8  {0}'
    'sent2' = 'Pubblicalo in una nuova segnalazione ({0}) o rispondi con il codice dove hai chiesto aiuto.'
    'send_fail' = 'Impossibile inviarlo ({0}). Puoi allegare il file di log qui sopra a una segnalazione.'
    'restore_q' = 'Trovate le impostazioni di Nag Killer salvate il {0} (impostazioni, guidatori, viaggi). Rimetterle? Premi Invio per s\u00ec, o scrivi no:'
    'restoring' = 'Rimetto le tue impostazioni...'
    'restored' = 'Impostazioni, guidatori e viaggi sono tornati.'
    'restore_old' = 'Questa versione di Nag Killer non pu\u00f2 ricevere impostazioni salvate (dalla 0.10.17-exp5 in poi s\u00ec). La tua copia \u00e8 ancora nella cartella nag-killer-backup.'
    'restore_failed' = 'Impossibile rimettere le tue impostazioni ({0}). La tua copia \u00e8 ancora nella cartella nag-killer-backup.'
  }
  'ms' = @{
    'title' = 'Pemasang Nag Killer'
    'before' = 'Sebelum mula, dalam kereta (diparkir, dalam Wi-Fi yang sama dengan komputer ini):'
    'before1' = '  Tetapan > Sistem > Versi. Ketik perkataan putih "Factory reset" 7 kali'
    'before2' = '  (tetapan semula kilang, BUKAN butang biru), pusingkan skrin menegak dan ketik'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE". Terperinci: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = 'Pemasang ini untuk Mac dan Linux. Di Windows guna install-windows.bat.'
    'dl_adb' = 'Memuat turun alat adb Google...'
    'no_adb_dl' = 'Tidak dapat memuat turun adb. Semak sambungan internet komputer ini.'
    'no_unzip' = 'Tidak dapat menyahzip adb.'
    'adb_missing' = 'adb tiada.'
    'dl_app' = 'Memuat turun Nag Killer terkini...'
    'no_app_dl' = 'Tidak dapat memuat turun Nag Killer dari GitHub.'
    'apk_empty' = 'Fail aplikasi tiada atau kosong: {0}'
    'looking' = 'Mencari kereta dalam Wi-Fi anda (beberapa saat)...'
    'found' = 'Dijumpai di {0}.'
    'many' = 'Lebih daripada satu peranti menjawab:'
    'type_addr' = 'Taip alamat kereta (dalam kereta: Tetapan > Wi-Fi > rangkaian anda):'
    'not_found' = 'Kereta tidak dijumpai. Pastikan penyahpepijatan hidup dan kereta dalam Wi-Fi yang sama dengan komputer ini.'
    'where_ip' = 'Di mana mencarinya: dalam kereta, Tetapan > Wi-Fi, ketik rangkaian yang disambungkan. Alamat IP ditunjukkan di situ (seperti 192.168.1.50).'
    'again_or_addr' = 'Tekan Enter untuk cari semula, atau taip alamat kereta (cth. 192.168.1.50):'
    'no_answer' = 'Tiada jawapan di {0}. Adakah penyahpepijatan hidup dalam kereta, dan adakah ia dalam Wi-Fi ini?'
    'allow' = 'Skrin kereta akan bertanya "Benarkan penyahpepijatan USB?" (Allow USB debugging?). Tandakan "Sentiasa benarkan" (Always allow) dan ketik Benarkan.'
    'allow_wait' = 'Sudah ketik Benarkan? Tunggu sahaja di sini.'
    'allow_look' = 'Lihat skrin kereta: apabila ia bertanya "Benarkan penyahpepijatan USB?", tandakan "Sentiasa benarkan" dan ketik Benarkan.'
    'not_allowed' = 'Kereta tidak membenarkan sambungan. Jalankan ini semula dan ketik Benarkan pada skrin kereta.'
    'not_byd' = 'Peranti di {0} ("{1}") tidak kelihatan seperti skrin kereta BYD.'
    'install_anyway' = 'Pasang juga? Taip ya untuk teruskan:'
    'nothing_installed' = 'Tiada apa-apa dipasang.'
    'installing' = 'Memasang Nag Killer dalam kereta...'
    'newer_back' = 'Kereta ada versi lebih baharu daripada keluaran terkini. Memasangnya semula ({0})...'
    'err_downgrade' = 'Kereta ada versi lebih baharu, atau tetapan yang disimpan daripadanya. Untuk kembali ke versi ini, buang semuanya dahulu: jalankan {0} (di sebelah pemasang ini di GitHub) dan pilih 2. Itu memadam tetapannya. Kemudian jalankan ini semula.'
    'err_signature' = 'Kereta ada salinan daripada sumber lain. Buang dahulu:  {0}  kemudian jalankan ini semula.'
    'err_failed' = 'Pemasangan gagal (mesejnya di atas).'
    'note_listener' = 'Nota: tidak dapat menetapkan kebenaran mula semula. Aplikasi akan memintanya dalam kereta.'
    'note_overlay' = 'Nota: tidak dapat menetapkan kebenaran butang terapung.'
    'finished' = 'Siap. Nag Killer {0} sudah dipasang dan dibuka pada skrin kereta.'
    'done2' = 'Pilih dalam kereta amaran yang mahu dimatikan. Anda tidak perlukan komputer ini lagi.'
    'done3' = 'Anda boleh padam folder "nag-killer-install".'
    'done_tip' = 'Nag Killer percuma. Jika ia berbaloi secawan kopi: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = 'Tekan Enter untuk tutup.'
    'stopped' = 'BERHENTI: {0}'
    'send1' = 'Perlukan bantuan? Ini boleh menghantar apa yang ditunjukkan tetingkap ini kepada pembangun Nag Killer.'
    'send2' = 'Ia hanya langkah di atas: alamat Wi-Fi yang dicuba dan jawapan kereta.'
    'send3' = 'Nama dan folder anda tiada di dalamnya. Salinan kekal di: {0}'
    'send_q' = 'Hantar? Taip y dan tekan Enter, atau tekan Enter sahaja untuk langkau:'
    'sent' = 'Dihantar. Kod anda:  {0}'
    'sent2' = 'Siarkannya dalam isu baharu ({0}) atau di tempat anda meminta bantuan.'
    'send_fail' = 'Tidak dapat dihantar ({0}). Anda boleh lampirkan fail log di atas pada isu.'
    'restore_q' = 'Tetapan Nag Killer yang disimpan pada {0} dijumpai (tetapan, pemandu, perjalanan). Pulihkan? Tekan Enter untuk ya, atau taip tidak:'
    'restoring' = 'Memulihkan tetapan anda...'
    'restored' = 'Tetapan, pemandu dan perjalanan anda telah dipulihkan.'
    'restore_old' = 'Versi Nag Killer ini tidak boleh menerima tetapan yang disimpan (0.10.17-exp5 atau lebih baharu boleh). Salinan anda masih dalam folder nag-killer-backup.'
    'restore_failed' = 'Tetapan anda tidak dapat dipulihkan ({0}). Salinan anda masih dalam folder nag-killer-backup.'
  }
  'th' = @{
    'title' = '\u0e15\u0e31\u0e27\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07 Nag Killer'
    'before' = '\u0e01\u0e48\u0e2d\u0e19\u0e40\u0e23\u0e34\u0e48\u0e21 \u0e43\u0e19\u0e23\u0e16 (\u0e08\u0e2d\u0e14\u0e2d\u0e22\u0e39\u0e48 \u0e41\u0e25\u0e30\u0e43\u0e0a\u0e49 Wi-Fi \u0e40\u0e14\u0e35\u0e22\u0e27\u0e01\u0e31\u0e1a\u0e04\u0e2d\u0e21\u0e1e\u0e34\u0e27\u0e40\u0e15\u0e2d\u0e23\u0e4c\u0e19\u0e35\u0e49):'
    'before1' = '  \u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 > \u0e23\u0e30\u0e1a\u0e1a > \u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19 \u0e41\u0e15\u0e30\u0e15\u0e31\u0e27\u0e2b\u0e19\u0e31\u0e07\u0e2a\u0e37\u0e2d\u0e2a\u0e35\u0e02\u0e32\u0e27 "Factory reset" 7 \u0e04\u0e23\u0e31\u0e49\u0e07'
    'before2' = '  (\u0e23\u0e35\u0e40\u0e0b\u0e47\u0e15\u0e40\u0e1b\u0e47\u0e19\u0e04\u0e48\u0e32\u0e42\u0e23\u0e07\u0e07\u0e32\u0e19 \u0e44\u0e21\u0e48\u0e43\u0e0a\u0e48\u0e1b\u0e38\u0e48\u0e21\u0e2a\u0e35\u0e19\u0e49\u0e33\u0e40\u0e07\u0e34\u0e19) \u0e2b\u0e21\u0e38\u0e19\u0e08\u0e2d\u0e40\u0e1b\u0e47\u0e19\u0e41\u0e19\u0e27\u0e15\u0e31\u0e49\u0e07 \u0e41\u0e25\u0e49\u0e27\u0e41\u0e15\u0e30'
    'before3' = '  "CONNECT USB TO ENABLE DEBUGGING MODE" \u0e14\u0e39\u0e25\u0e30\u0e40\u0e2d\u0e35\u0e22\u0e14: jasoisjaso.github.io/byd-nag-killer'
    'need_unix' = '\u0e15\u0e31\u0e27\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e19\u0e35\u0e49\u0e2a\u0e33\u0e2b\u0e23\u0e31\u0e1a Mac \u0e41\u0e25\u0e30 Linux \u0e1a\u0e19 Windows \u0e43\u0e2b\u0e49\u0e43\u0e0a\u0e49 install-windows.bat'
    'dl_adb' = '\u0e01\u0e33\u0e25\u0e31\u0e07\u0e14\u0e32\u0e27\u0e19\u0e4c\u0e42\u0e2b\u0e25\u0e14\u0e40\u0e04\u0e23\u0e37\u0e48\u0e2d\u0e07\u0e21\u0e37\u0e2d adb \u0e02\u0e2d\u0e07 Google...'
    'no_adb_dl' = '\u0e14\u0e32\u0e27\u0e19\u0e4c\u0e42\u0e2b\u0e25\u0e14 adb \u0e44\u0e21\u0e48\u0e44\u0e14\u0e49 \u0e15\u0e23\u0e27\u0e08\u0e2a\u0e2d\u0e1a\u0e01\u0e32\u0e23\u0e40\u0e0a\u0e37\u0e48\u0e2d\u0e21\u0e15\u0e48\u0e2d\u0e2d\u0e34\u0e19\u0e40\u0e17\u0e2d\u0e23\u0e4c\u0e40\u0e19\u0e47\u0e15\u0e02\u0e2d\u0e07\u0e04\u0e2d\u0e21\u0e1e\u0e34\u0e27\u0e40\u0e15\u0e2d\u0e23\u0e4c\u0e19\u0e35\u0e49'
    'no_unzip' = '\u0e41\u0e15\u0e01\u0e44\u0e1f\u0e25\u0e4c adb \u0e44\u0e21\u0e48\u0e44\u0e14\u0e49'
    'adb_missing' = '\u0e44\u0e21\u0e48\u0e1e\u0e1a adb'
    'dl_app' = '\u0e01\u0e33\u0e25\u0e31\u0e07\u0e14\u0e32\u0e27\u0e19\u0e4c\u0e42\u0e2b\u0e25\u0e14 Nag Killer \u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e25\u0e48\u0e32\u0e2a\u0e38\u0e14...'
    'no_app_dl' = '\u0e14\u0e32\u0e27\u0e19\u0e4c\u0e42\u0e2b\u0e25\u0e14 Nag Killer \u0e08\u0e32\u0e01 GitHub \u0e44\u0e21\u0e48\u0e44\u0e14\u0e49'
    'apk_empty' = '\u0e44\u0e21\u0e48\u0e1e\u0e1a\u0e44\u0e1f\u0e25\u0e4c\u0e41\u0e2d\u0e1b\u0e2b\u0e23\u0e37\u0e2d\u0e44\u0e1f\u0e25\u0e4c\u0e27\u0e48\u0e32\u0e07\u0e40\u0e1b\u0e25\u0e48\u0e32: {0}'
    'looking' = '\u0e01\u0e33\u0e25\u0e31\u0e07\u0e2b\u0e32\u0e23\u0e16\u0e43\u0e19 Wi-Fi \u0e02\u0e2d\u0e07\u0e04\u0e38\u0e13 (\u0e2a\u0e31\u0e01\u0e04\u0e23\u0e39\u0e48)...'
    'found' = '\u0e1e\u0e1a\u0e23\u0e16\u0e17\u0e35\u0e48 {0}'
    'many' = '\u0e21\u0e35\u0e2d\u0e38\u0e1b\u0e01\u0e23\u0e13\u0e4c\u0e15\u0e2d\u0e1a\u0e01\u0e25\u0e31\u0e1a\u0e21\u0e32\u0e01\u0e01\u0e27\u0e48\u0e32\u0e2b\u0e19\u0e36\u0e48\u0e07\u0e40\u0e04\u0e23\u0e37\u0e48\u0e2d\u0e07:'
    'type_addr' = '\u0e1e\u0e34\u0e21\u0e1e\u0e4c\u0e17\u0e35\u0e48\u0e2d\u0e22\u0e39\u0e48\u0e02\u0e2d\u0e07\u0e23\u0e16 (\u0e43\u0e19\u0e23\u0e16: \u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 > Wi-Fi > \u0e40\u0e04\u0e23\u0e37\u0e2d\u0e02\u0e48\u0e32\u0e22\u0e02\u0e2d\u0e07\u0e04\u0e38\u0e13):'
    'not_found' = '\u0e44\u0e21\u0e48\u0e1e\u0e1a\u0e23\u0e16 \u0e15\u0e23\u0e27\u0e08\u0e2a\u0e2d\u0e1a\u0e27\u0e48\u0e32\u0e40\u0e1b\u0e34\u0e14\u0e01\u0e32\u0e23\u0e41\u0e01\u0e49\u0e44\u0e02\u0e02\u0e49\u0e2d\u0e1a\u0e01\u0e1e\u0e23\u0e48\u0e2d\u0e07\u0e41\u0e25\u0e49\u0e27 \u0e41\u0e25\u0e30\u0e23\u0e16\u0e43\u0e0a\u0e49 Wi-Fi \u0e40\u0e14\u0e35\u0e22\u0e27\u0e01\u0e31\u0e1a\u0e04\u0e2d\u0e21\u0e1e\u0e34\u0e27\u0e40\u0e15\u0e2d\u0e23\u0e4c\u0e19\u0e35\u0e49'
    'where_ip' = '\u0e2b\u0e32\u0e44\u0e14\u0e49\u0e17\u0e35\u0e48: \u0e43\u0e19\u0e23\u0e16 \u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 > Wi-Fi \u0e41\u0e15\u0e30\u0e40\u0e04\u0e23\u0e37\u0e2d\u0e02\u0e48\u0e32\u0e22\u0e17\u0e35\u0e48\u0e40\u0e0a\u0e37\u0e48\u0e2d\u0e21\u0e15\u0e48\u0e2d\u0e2d\u0e22\u0e39\u0e48 \u0e08\u0e30\u0e40\u0e2b\u0e47\u0e19\u0e17\u0e35\u0e48\u0e2d\u0e22\u0e39\u0e48 IP (\u0e2b\u0e19\u0e49\u0e32\u0e15\u0e32\u0e41\u0e1a\u0e1a 192.168.1.50)'
    'again_or_addr' = '\u0e01\u0e14 Enter \u0e40\u0e1e\u0e37\u0e48\u0e2d\u0e2b\u0e32\u0e2d\u0e35\u0e01\u0e04\u0e23\u0e31\u0e49\u0e07 \u0e2b\u0e23\u0e37\u0e2d\u0e1e\u0e34\u0e21\u0e1e\u0e4c\u0e17\u0e35\u0e48\u0e2d\u0e22\u0e39\u0e48\u0e02\u0e2d\u0e07\u0e23\u0e16 (\u0e40\u0e0a\u0e48\u0e19 192.168.1.50):'
    'no_answer' = '\u0e44\u0e21\u0e48\u0e21\u0e35\u0e2d\u0e30\u0e44\u0e23\u0e15\u0e2d\u0e1a\u0e17\u0e35\u0e48 {0} \u0e40\u0e1b\u0e34\u0e14\u0e01\u0e32\u0e23\u0e41\u0e01\u0e49\u0e44\u0e02\u0e02\u0e49\u0e2d\u0e1a\u0e01\u0e1e\u0e23\u0e48\u0e2d\u0e07\u0e43\u0e19\u0e23\u0e16\u0e41\u0e25\u0e49\u0e27\u0e2b\u0e23\u0e37\u0e2d\u0e22\u0e31\u0e07 \u0e41\u0e25\u0e30\u0e23\u0e16\u0e43\u0e0a\u0e49 Wi-Fi \u0e19\u0e35\u0e49\u0e2b\u0e23\u0e37\u0e2d\u0e44\u0e21\u0e48'
    'allow' = '\u0e2b\u0e19\u0e49\u0e32\u0e08\u0e2d\u0e23\u0e16\u0e08\u0e30\u0e16\u0e32\u0e21\u0e27\u0e48\u0e32 "\u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15\u0e01\u0e32\u0e23\u0e41\u0e01\u0e49\u0e44\u0e02\u0e02\u0e49\u0e2d\u0e1a\u0e01\u0e1e\u0e23\u0e48\u0e2d\u0e07 USB \u0e2b\u0e23\u0e37\u0e2d\u0e44\u0e21\u0e48" (Allow USB debugging?) \u0e15\u0e34\u0e4a\u0e01 "\u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15\u0e40\u0e2a\u0e21\u0e2d" (Always allow) \u0e41\u0e25\u0e49\u0e27\u0e41\u0e15\u0e30 \u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15'
    'allow_wait' = '\u0e41\u0e15\u0e30 \u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15 \u0e41\u0e25\u0e49\u0e27? \u0e23\u0e2d\u0e15\u0e23\u0e07\u0e19\u0e35\u0e49\u0e44\u0e14\u0e49\u0e40\u0e25\u0e22'
    'allow_look' = '\u0e14\u0e39\u0e17\u0e35\u0e48\u0e2b\u0e19\u0e49\u0e32\u0e08\u0e2d\u0e23\u0e16: \u0e40\u0e21\u0e37\u0e48\u0e2d\u0e16\u0e32\u0e21\u0e27\u0e48\u0e32 "\u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15\u0e01\u0e32\u0e23\u0e41\u0e01\u0e49\u0e44\u0e02\u0e02\u0e49\u0e2d\u0e1a\u0e01\u0e1e\u0e23\u0e48\u0e2d\u0e07 USB \u0e2b\u0e23\u0e37\u0e2d\u0e44\u0e21\u0e48" \u0e15\u0e34\u0e4a\u0e01 "\u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15\u0e40\u0e2a\u0e21\u0e2d" \u0e41\u0e25\u0e49\u0e27\u0e41\u0e15\u0e30 \u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15'
    'not_allowed' = '\u0e23\u0e16\u0e44\u0e21\u0e48\u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15\u0e01\u0e32\u0e23\u0e40\u0e0a\u0e37\u0e48\u0e2d\u0e21\u0e15\u0e48\u0e2d \u0e40\u0e23\u0e35\u0e22\u0e01\u0e43\u0e0a\u0e49\u0e2d\u0e35\u0e01\u0e04\u0e23\u0e31\u0e49\u0e07\u0e41\u0e25\u0e49\u0e27\u0e41\u0e15\u0e30 \u0e2d\u0e19\u0e38\u0e0d\u0e32\u0e15 \u0e1a\u0e19\u0e2b\u0e19\u0e49\u0e32\u0e08\u0e2d\u0e23\u0e16'
    'not_byd' = '\u0e2d\u0e38\u0e1b\u0e01\u0e23\u0e13\u0e4c\u0e17\u0e35\u0e48 {0} ("{1}") \u0e14\u0e39\u0e44\u0e21\u0e48\u0e40\u0e2b\u0e21\u0e37\u0e2d\u0e19\u0e2b\u0e19\u0e49\u0e32\u0e08\u0e2d\u0e23\u0e16 BYD'
    'install_anyway' = '\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e15\u0e48\u0e2d\u0e44\u0e2b\u0e21? \u0e1e\u0e34\u0e21\u0e1e\u0e4c yes \u0e40\u0e1e\u0e37\u0e48\u0e2d\u0e17\u0e33\u0e15\u0e48\u0e2d:'
    'nothing_installed' = '\u0e44\u0e21\u0e48\u0e44\u0e14\u0e49\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e2d\u0e30\u0e44\u0e23'
    'installing' = '\u0e01\u0e33\u0e25\u0e31\u0e07\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07 Nag Killer \u0e43\u0e19\u0e23\u0e16...'
    'newer_back' = '\u0e23\u0e16\u0e21\u0e35\u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e43\u0e2b\u0e21\u0e48\u0e01\u0e27\u0e48\u0e32\u0e23\u0e38\u0e48\u0e19\u0e25\u0e48\u0e32\u0e2a\u0e38\u0e14 \u0e01\u0e33\u0e25\u0e31\u0e07\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e19\u0e31\u0e49\u0e19\u0e01\u0e25\u0e31\u0e1a ({0})...'
    'err_downgrade' = '\u0e23\u0e16\u0e21\u0e35\u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e17\u0e35\u0e48\u0e43\u0e2b\u0e21\u0e48\u0e01\u0e27\u0e48\u0e32 \u0e2b\u0e23\u0e37\u0e2d\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32\u0e17\u0e35\u0e48\u0e40\u0e01\u0e47\u0e1a\u0e44\u0e27\u0e49\u0e08\u0e32\u0e01\u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e19\u0e31\u0e49\u0e19 \u0e16\u0e49\u0e32\u0e08\u0e30\u0e01\u0e25\u0e31\u0e1a\u0e21\u0e32\u0e43\u0e0a\u0e49\u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e19\u0e35\u0e49 \u0e43\u0e2b\u0e49\u0e25\u0e1a\u0e17\u0e31\u0e49\u0e07\u0e2b\u0e21\u0e14\u0e01\u0e48\u0e2d\u0e19: \u0e40\u0e23\u0e35\u0e22\u0e01\u0e43\u0e0a\u0e49 {0} (\u0e2d\u0e22\u0e39\u0e48\u0e02\u0e49\u0e32\u0e07\u0e15\u0e31\u0e27\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e19\u0e35\u0e49\u0e1a\u0e19 GitHub) \u0e41\u0e25\u0e49\u0e27\u0e40\u0e25\u0e37\u0e2d\u0e01 2 \u0e0b\u0e36\u0e48\u0e07\u0e08\u0e30\u0e25\u0e49\u0e32\u0e07\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 \u0e08\u0e32\u0e01\u0e19\u0e31\u0e49\u0e19\u0e40\u0e23\u0e35\u0e22\u0e01\u0e43\u0e0a\u0e49\u0e15\u0e31\u0e27\u0e19\u0e35\u0e49\u0e2d\u0e35\u0e01\u0e04\u0e23\u0e31\u0e49\u0e07'
    'err_signature' = '\u0e23\u0e16\u0e21\u0e35\u0e41\u0e2d\u0e1b\u0e17\u0e35\u0e48\u0e21\u0e32\u0e08\u0e32\u0e01\u0e41\u0e2b\u0e25\u0e48\u0e07\u0e2d\u0e37\u0e48\u0e19 \u0e25\u0e1a\u0e2d\u0e2d\u0e01\u0e01\u0e48\u0e2d\u0e19:  {0}  \u0e41\u0e25\u0e49\u0e27\u0e40\u0e23\u0e35\u0e22\u0e01\u0e43\u0e0a\u0e49\u0e2d\u0e35\u0e01\u0e04\u0e23\u0e31\u0e49\u0e07'
    'err_failed' = '\u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e44\u0e21\u0e48\u0e2a\u0e33\u0e40\u0e23\u0e47\u0e08 (\u0e02\u0e49\u0e2d\u0e04\u0e27\u0e32\u0e21\u0e2d\u0e22\u0e39\u0e48\u0e14\u0e49\u0e32\u0e19\u0e1a\u0e19)'
    'note_listener' = '\u0e2b\u0e21\u0e32\u0e22\u0e40\u0e2b\u0e15\u0e38: \u0e15\u0e31\u0e49\u0e07\u0e2a\u0e34\u0e17\u0e18\u0e34\u0e4c\u0e01\u0e32\u0e23\u0e40\u0e23\u0e34\u0e48\u0e21\u0e43\u0e2b\u0e21\u0e48\u0e44\u0e21\u0e48\u0e44\u0e14\u0e49 \u0e41\u0e2d\u0e1b\u0e08\u0e30\u0e02\u0e2d\u0e2a\u0e34\u0e17\u0e18\u0e34\u0e4c\u0e19\u0e35\u0e49\u0e43\u0e19\u0e23\u0e16'
    'note_overlay' = '\u0e2b\u0e21\u0e32\u0e22\u0e40\u0e2b\u0e15\u0e38: \u0e15\u0e31\u0e49\u0e07\u0e2a\u0e34\u0e17\u0e18\u0e34\u0e4c\u0e1b\u0e38\u0e48\u0e21\u0e25\u0e2d\u0e22\u0e44\u0e21\u0e48\u0e44\u0e14\u0e49'
    'finished' = '\u0e40\u0e2a\u0e23\u0e47\u0e08\u0e41\u0e25\u0e49\u0e27 Nag Killer {0} \u0e15\u0e34\u0e14\u0e15\u0e31\u0e49\u0e07\u0e41\u0e25\u0e49\u0e27\u0e41\u0e25\u0e30\u0e40\u0e1b\u0e34\u0e14\u0e2d\u0e22\u0e39\u0e48\u0e1a\u0e19\u0e2b\u0e19\u0e49\u0e32\u0e08\u0e2d\u0e23\u0e16'
    'done2' = '\u0e40\u0e25\u0e37\u0e2d\u0e01\u0e01\u0e32\u0e23\u0e41\u0e08\u0e49\u0e07\u0e40\u0e15\u0e37\u0e2d\u0e19\u0e17\u0e35\u0e48\u0e15\u0e49\u0e2d\u0e07\u0e01\u0e32\u0e23\u0e1b\u0e34\u0e14\u0e44\u0e27\u0e49\u0e43\u0e19\u0e23\u0e16 \u0e44\u0e21\u0e48\u0e15\u0e49\u0e2d\u0e07\u0e43\u0e0a\u0e49\u0e04\u0e2d\u0e21\u0e1e\u0e34\u0e27\u0e40\u0e15\u0e2d\u0e23\u0e4c\u0e19\u0e35\u0e49\u0e2d\u0e35\u0e01\u0e41\u0e25\u0e49\u0e27'
    'done3' = '\u0e25\u0e1a\u0e42\u0e1f\u0e25\u0e40\u0e14\u0e2d\u0e23\u0e4c "nag-killer-install" \u0e44\u0e14\u0e49\u0e40\u0e25\u0e22'
    'done_tip' = 'Nag Killer \u0e43\u0e0a\u0e49\u0e1f\u0e23\u0e35 \u0e16\u0e49\u0e32\u0e04\u0e38\u0e49\u0e21\u0e04\u0e48\u0e32\u0e01\u0e32\u0e41\u0e1f\u0e2a\u0e31\u0e01\u0e41\u0e01\u0e49\u0e27: jasoisjaso.github.io/byd-nag-killer/#coffee'
    'close' = '\u0e01\u0e14 Enter \u0e40\u0e1e\u0e37\u0e48\u0e2d\u0e1b\u0e34\u0e14'
    'stopped' = '\u0e2b\u0e22\u0e38\u0e14\u0e41\u0e25\u0e49\u0e27: {0}'
    'send1' = '\u0e15\u0e49\u0e2d\u0e07\u0e01\u0e32\u0e23\u0e04\u0e27\u0e32\u0e21\u0e0a\u0e48\u0e27\u0e22\u0e40\u0e2b\u0e25\u0e37\u0e2d? \u0e2a\u0e48\u0e07\u0e2a\u0e34\u0e48\u0e07\u0e17\u0e35\u0e48\u0e41\u0e2a\u0e14\u0e07\u0e43\u0e19\u0e2b\u0e19\u0e49\u0e32\u0e15\u0e48\u0e32\u0e07\u0e19\u0e35\u0e49\u0e44\u0e1b\u0e43\u0e2b\u0e49\u0e1c\u0e39\u0e49\u0e1e\u0e31\u0e12\u0e19\u0e32 Nag Killer \u0e44\u0e14\u0e49'
    'send2' = '\u0e21\u0e35\u0e41\u0e04\u0e48\u0e02\u0e31\u0e49\u0e19\u0e15\u0e2d\u0e19\u0e14\u0e49\u0e32\u0e19\u0e1a\u0e19: \u0e17\u0e35\u0e48\u0e2d\u0e22\u0e39\u0e48 Wi-Fi \u0e17\u0e35\u0e48\u0e25\u0e2d\u0e07 \u0e41\u0e25\u0e30\u0e2a\u0e34\u0e48\u0e07\u0e17\u0e35\u0e48\u0e23\u0e16\u0e15\u0e2d\u0e1a'
    'send3' = '\u0e44\u0e21\u0e48\u0e21\u0e35\u0e0a\u0e37\u0e48\u0e2d\u0e2b\u0e23\u0e37\u0e2d\u0e42\u0e1f\u0e25\u0e40\u0e14\u0e2d\u0e23\u0e4c\u0e02\u0e2d\u0e07\u0e04\u0e38\u0e13 \u0e2a\u0e33\u0e40\u0e19\u0e32\u0e40\u0e01\u0e47\u0e1a\u0e44\u0e27\u0e49\u0e17\u0e35\u0e48: {0}'
    'send_q' = '\u0e2a\u0e48\u0e07\u0e44\u0e2b\u0e21? \u0e1e\u0e34\u0e21\u0e1e\u0e4c y \u0e41\u0e25\u0e49\u0e27\u0e01\u0e14 Enter \u0e2b\u0e23\u0e37\u0e2d\u0e01\u0e14 Enter \u0e2d\u0e22\u0e48\u0e32\u0e07\u0e40\u0e14\u0e35\u0e22\u0e27\u0e40\u0e1e\u0e37\u0e48\u0e2d\u0e02\u0e49\u0e32\u0e21:'
    'sent' = '\u0e2a\u0e48\u0e07\u0e41\u0e25\u0e49\u0e27 \u0e23\u0e2b\u0e31\u0e2a\u0e02\u0e2d\u0e07\u0e04\u0e38\u0e13\u0e04\u0e37\u0e2d  {0}'
    'sent2' = '\u0e42\u0e1e\u0e2a\u0e15\u0e4c\u0e23\u0e2b\u0e31\u0e2a\u0e19\u0e35\u0e49\u0e43\u0e19 issue \u0e43\u0e2b\u0e21\u0e48 ({0}) \u0e2b\u0e23\u0e37\u0e2d\u0e15\u0e2d\u0e1a\u0e01\u0e25\u0e31\u0e1a\u0e43\u0e19\u0e17\u0e35\u0e48\u0e17\u0e35\u0e48\u0e04\u0e38\u0e13\u0e02\u0e2d\u0e04\u0e27\u0e32\u0e21\u0e0a\u0e48\u0e27\u0e22\u0e40\u0e2b\u0e25\u0e37\u0e2d'
    'send_fail' = '\u0e2a\u0e48\u0e07\u0e44\u0e21\u0e48\u0e44\u0e14\u0e49 ({0}) \u0e41\u0e19\u0e1a\u0e44\u0e1f\u0e25\u0e4c\u0e1a\u0e31\u0e19\u0e17\u0e36\u0e01\u0e14\u0e49\u0e32\u0e19\u0e1a\u0e19\u0e44\u0e1b\u0e01\u0e31\u0e1a issue \u0e41\u0e17\u0e19\u0e44\u0e14\u0e49'
    'restore_q' = '\u0e1e\u0e1a\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 Nag Killer \u0e17\u0e35\u0e48\u0e1a\u0e31\u0e19\u0e17\u0e36\u0e01\u0e44\u0e27\u0e49\u0e40\u0e21\u0e37\u0e48\u0e2d {0} (\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 \u0e1c\u0e39\u0e49\u0e02\u0e31\u0e1a \u0e01\u0e32\u0e23\u0e40\u0e14\u0e34\u0e19\u0e17\u0e32\u0e07) \u0e08\u0e30\u0e43\u0e2a\u0e48\u0e01\u0e25\u0e31\u0e1a\u0e44\u0e2b\u0e21? \u0e01\u0e14 Enter \u0e40\u0e1e\u0e37\u0e48\u0e2d\u0e15\u0e01\u0e25\u0e07 \u0e2b\u0e23\u0e37\u0e2d\u0e1e\u0e34\u0e21\u0e1e\u0e4c \u0e44\u0e21\u0e48'
    'restoring' = '\u0e01\u0e33\u0e25\u0e31\u0e07\u0e43\u0e2a\u0e48\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32\u0e01\u0e25\u0e31\u0e1a...'
    'restored' = '\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32 \u0e1c\u0e39\u0e49\u0e02\u0e31\u0e1a \u0e41\u0e25\u0e30\u0e01\u0e32\u0e23\u0e40\u0e14\u0e34\u0e19\u0e17\u0e32\u0e07\u0e01\u0e25\u0e31\u0e1a\u0e21\u0e32\u0e41\u0e25\u0e49\u0e27'
    'restore_old' = 'Nag Killer \u0e40\u0e27\u0e2d\u0e23\u0e4c\u0e0a\u0e31\u0e19\u0e19\u0e35\u0e49\u0e23\u0e31\u0e1a\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32\u0e17\u0e35\u0e48\u0e1a\u0e31\u0e19\u0e17\u0e36\u0e01\u0e44\u0e27\u0e49\u0e44\u0e21\u0e48\u0e44\u0e14\u0e49 (\u0e15\u0e49\u0e2d\u0e07\u0e40\u0e1b\u0e47\u0e19 0.10.17-exp5 \u0e02\u0e36\u0e49\u0e19\u0e44\u0e1b) \u0e2a\u0e33\u0e40\u0e19\u0e32\u0e22\u0e31\u0e07\u0e2d\u0e22\u0e39\u0e48\u0e43\u0e19\u0e42\u0e1f\u0e25\u0e40\u0e14\u0e2d\u0e23\u0e4c nag-killer-backup'
    'restore_failed' = '\u0e43\u0e2a\u0e48\u0e01\u0e32\u0e23\u0e15\u0e31\u0e49\u0e07\u0e04\u0e48\u0e32\u0e01\u0e25\u0e31\u0e1a\u0e44\u0e21\u0e48\u0e2a\u0e33\u0e40\u0e23\u0e47\u0e08 ({0}) \u0e2a\u0e33\u0e40\u0e19\u0e32\u0e22\u0e31\u0e07\u0e2d\u0e22\u0e39\u0e48\u0e43\u0e19\u0e42\u0e1f\u0e25\u0e40\u0e14\u0e2d\u0e23\u0e4c nag-killer-backup'
  }
}
# ---- end of words
$NkLang = "$env:NAGKILLER_LANG"
if (-not $NkWords.ContainsKey($NkLang)) { try { $NkLang = (Get-UICulture).TwoLetterISOLanguageName } catch { } }
if (-not $NkWords.ContainsKey($NkLang)) { try { $NkLang = (Get-Culture).TwoLetterISOLanguageName } catch { } }
if (-not $NkWords.ContainsKey($NkLang)) { $NkLang = "en" }
# The old console window (Windows 10) has no Thai letters and shows boxes; Windows Terminal does.
if ($NkLang -eq "th" -and -not $env:WT_SESSION -and $Host.Name -eq "ConsoleHost") { $NkLang = "en" }
# T name [values...]: the words for name, with the values filled in
function T([string]$k) {
    $w = $NkWords[$NkLang][$k]
    if (-not $w) { $w = $NkWords["en"][$k] }
    return ([regex]::Unescape($w) -f $args)
}
# y or yes in any of the installer's languages (si, oui, tak, ...); Thai: chai
$NkY = '^(y|yes|j|ja|t|tak|o|oui|s|si|s\u00ed|s\u00ec|ya|\u0e43\u0e0a\u0e48)$'
$NkYes = '^(yes|ja|tak|oui|si|s\u00ed|s\u00ec|ya|\u0e43\u0e0a\u0e48)$'

# Everything this window shows also goes to a log. If it stops, the owner can send that log to
# the developer and gets a code to post (the same collector as the app's car report).
$Log = Join-Path $Work "install-log.txt"
try { Start-Transcript -Path $Log -Force | Out-Null } catch { $Log = $null }
Write-Host "($(Get-Date -Format 'yyyy-MM-dd HH:mm zzz'), Windows $([Environment]::OSVersion.Version), PowerShell $($PSVersionTable.PSVersion), install windows, $NkLang)"

function Send-Log {
    if (-not $Log) { return }
    try { Stop-Transcript | Out-Null } catch { }
    if (-not (Test-Path $Log)) { return }
    Write-Host (T send1)
    Write-Host (T send2)
    Write-Host (T send3 $Log)
    $a = ("" + (Read-Host (T send_q).TrimEnd(":", " "))).Trim()
    if ($a -notmatch $NkY) { return }
    # The transcript's own header and footer name this computer and its user: left out. Your
    # home folder becomes ~.
    $lines = Get-Content -Path $Log -Encoding UTF8 | Where-Object {
        $_ -notmatch '^\*{10,}$' -and
        $_ -notmatch '^(Windows PowerShell transcript|PowerShell transcript|Start time|End time|Username|RunAs User|Configuration Name|Machine|Host Application|Process ID|PSVersion|PSEdition|GitCommitId|PSCompatibleVersions|BuildVersion|CLRVersion|WSManStackVersion|PSRemotingProtocolVersion|SerializationVersion|OS|Platform|Transcript started)\b'
    }
    $text = ($lines -join "`n").Replace($env:USERPROFILE, "~")
    if ($text.Length -gt 60000) { $text = $text.Substring($text.Length - 60000) }
    $body = @{ report = "Nag Killer car report (installer log: install windows)`n" + $text; app = "installer-windows"; build = ""; car = "" } | ConvertTo-Json -Compress
    try {
        $r = Invoke-RestMethod -Method Post -Uri "https://nag-killer.tbsonline.workers.dev/v1/report" `
            -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 30
        if ($r.ok -and $r.code) {
            Write-Host ""
            Write-Host (T sent $r.code) -ForegroundColor Green
            Write-Host (T sent2 "https://github.com/$Repo/issues")
            Write-Host ""
        } else { Write-Host (T send_fail ($r | ConvertTo-Json -Compress)) }
    } catch { Write-Host (T send_fail $_.Exception.Message) }
}

function Stop-Install($msg) {
    Write-Host ""
    Write-Host (T stopped $msg) -ForegroundColor Yellow
    Write-Host ""
    Send-Log
    Read-Host (T close).TrimEnd(".", " ") | Out-Null
    exit 1
}

Write-Host (T title)
Write-Host "===================="
foreach ($k in "before", "before1", "before2", "before3") { Write-Host (T $k) }

# ---- 1. adb (Google's platform-tools)
$Adb = Join-Path $Work "platform-tools\adb.exe"
$onPath = Get-Command adb.exe -ErrorAction SilentlyContinue
if ($onPath) { $Adb = $onPath.Source }
elseif (-not (Test-Path $Adb)) {
    Write-Host ""
    Write-Host (T dl_adb)
    $zip = Join-Path $Work "platform-tools.zip"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://dl.google.com/android/repository/platform-tools-latest-windows.zip" -OutFile $zip }
    catch { Stop-Install (T no_adb_dl) }
    Expand-Archive -Force -Path $zip -DestinationPath $Work
}
if (-not (Test-Path $Adb)) { Stop-Install (T adb_missing) }

# ---- 2. the app
$Apk = $env:NAGKILLER_APK
if (-not $Apk -and (Test-Path (Join-Path $Here "naglab.apk"))) { $Apk = Join-Path $Here "naglab.apk" }
if (-not $Apk) {
    $Apk = Join-Path $Work "naglab.apk"
    Write-Host ""
    Write-Host (T dl_app)
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$Repo/releases/latest/download/naglab.apk" -OutFile $Apk }
    catch { Stop-Install (T no_app_dl) }
}
if (-not (Test-Path $Apk) -or (Get-Item $Apk).Length -eq 0) { Stop-Install (T apk_empty $Apk) }
$Wd = Join-Path $Here "naglab_watchdog.sh"
if (-not (Test-Path $Wd)) {
    $Wd = Join-Path $Work "naglab_watchdog.sh"
    try { Invoke-WebRequest -UseBasicParsing -Uri "https://github.com/$Repo/releases/latest/download/naglab_watchdog.sh" -OutFile $Wd }
    catch { $Wd = $null }
}

# ---- 3. find the car: anything on this Wi-Fi answering on the debugging port
function Test-Port($ip) {
    $c = New-Object Net.Sockets.TcpClient
    try {
        $r = $c.BeginConnect($ip, 5555, $null, $null)
        if ($r.AsyncWaitHandle.WaitOne(2000) -and $c.Connected) { return $true }
        return $false
    } catch { return $false } finally { $c.Close() }
}
function Find-Cars {
    $found = @()
    $mine = [Net.Dns]::GetHostAddresses([Net.Dns]::GetHostName()) |
        Where-Object { $_.AddressFamily -eq "InterNetwork" -and -not $_.ToString().StartsWith("127.") -and -not $_.ToString().StartsWith("169.254.") }
    foreach ($a in $mine) {
        $parts = $a.ToString().Split(".")
        $base = "$($parts[0]).$($parts[1]).$($parts[2])"
        # start all 254 connections at once, then see which ones opened
        $tries = @()
        foreach ($i in 1..254) {
            $c = New-Object Net.Sockets.TcpClient
            try { $tries += ,@("$base.$i", $c, $c.BeginConnect("$base.$i", 5555, $null, $null)) } catch { $c.Close() }
        }
        # wait up to 4 s (1.5 s missed a car on some Wi-Fi, issue #26)
        $deadline = (Get-Date).AddMilliseconds(4000)
        while ((Get-Date) -lt $deadline) {
            if (@($tries | Where-Object { $_[2].IsCompleted -and $_[1].Connected }).Count -gt 0) { Start-Sleep -Milliseconds 500; break }
            Start-Sleep -Milliseconds 250
        }
        foreach ($t in $tries) {
            if ($t[2].IsCompleted -and $t[1].Connected) { $found += $t[0] }
            $t[1].Close()
        }
    }
    # Nothing yet: try every device this computer has talked to recently (any subnet), slower.
    if ($found.Count -eq 0) {
        $seen = @()
        if (Get-Command arp -ErrorAction SilentlyContinue) { $seen = arp -a | ForEach-Object { if ($_ -match '^\s+(\d+\.\d+\.\d+\.\d+)\s+[0-9a-f-]{17}\s+dynamic') { $Matches[1] } } }
        foreach ($ip in $seen) { if (Test-Port $ip) { $found += $ip } }
    }
    return $found | Sort-Object -Unique
}
$Ip = $env:NAGKILLER_IP
while (-not $Ip) {
    Write-Host ""
    Write-Host (T looking)
    $found = @(Find-Cars)
    if ($found.Count -eq 1) { $Ip = $found[0]; Write-Host (T found $Ip) }
    elseif ($found.Count -gt 1) {
        Write-Host (T many)
        $found | ForEach-Object { Write-Host "  $_" }
        Write-Host (T where_ip)
        $Ip = Read-Host (T type_addr).TrimEnd(":", " ")
    } else {
        Write-Host (T not_found)
        Write-Host (T where_ip)
        $Ip = Read-Host (T again_or_addr).TrimEnd(":", " ")
    }
}
$Ser = "${Ip}:5555"
if (-not (Test-Port $Ip)) { Stop-Install (T no_answer $Ip) }

# adb writes ordinary messages to stderr; don't let that stop the script
$ErrorActionPreference = "Continue"
function Adb { & $Adb -s $Ser @args 2>&1 | ForEach-Object { "$_" } }

# ---- 4. connect, and wait for "Allow USB debugging?" on the car
# Said BEFORE connecting: the car's question pops up straight away, and said after it an owner
# who had already tapped Allow went looking for a box that was gone (issue #37).
Write-Host ""
Write-Host (T allow)
Write-Host (T allow_wait)
& $Adb disconnect $Ser 2>&1 | Out-Null
& $Adb connect $Ser 2>&1 | Out-Null
$told = $true
$state = ""
foreach ($n in 1..60) {
    $state = (Adb get-state | Select-Object -First 1)
    if ($state -eq "device") { break }
    if (-not $told) {
        Write-Host ""
        Write-Host (T allow_look)
        $told = $true
    }
    Start-Sleep -Seconds 2
    & $Adb connect $Ser 2>&1 | Out-Null
}
if ($state -ne "device") { Stop-Install (T not_allowed) }

# ---- 5. make sure it's a BYD screen before installing anything
$pkgs = (Adb shell pm list packages) -join "`n"
if ($pkgs -notmatch "(?i)byd") {
    $model = (Adb shell getprop ro.product.model | Select-Object -First 1)
    Write-Host (T not_byd $Ip $model)
    if (("" + (Read-Host (T install_anyway).TrimEnd(":", " "))).Trim() -notmatch $NkYes) { Stop-Install (T nothing_installed) }
}

# ---- 6. install and set up
# Nothing of Nag Killer on the car (a service visit wiped it, or it was removed with everything),
# but the remover saved the settings on this computer: offer to put them back after installing.
$restore = $null
if (-not (@(Adb shell pm list packages -u $Pkg) | Where-Object { $_.Trim() -eq "package:$Pkg" })) {
    $cands = @((Join-Path $Here "nag-killer-backup"))
    if ($env:USERPROFILE) {
        $cands += (Join-Path $env:USERPROFILE "Downloads\nag-killer\nag-killer-backup")
        $cands += (Join-Path $env:USERPROFILE "nag-killer\nag-killer-backup")
    }
    $restore = $cands | ForEach-Object { Join-Path $_ "settings-backup.txt" } |
        Where-Object { (Test-Path $_) -and ((Get-Content -Path $_ -TotalCount 1 -Encoding UTF8) -match '^nag-killer-settings ') } |
        ForEach-Object { Get-Item $_ } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
}
if ($restore) {
    $when = "?"
    $made = Get-Content -Path $restore.FullName -Encoding UTF8 | Where-Object { $_ -match '^made\t(\d+)' } | Select-Object -First 1
    if ($made -match '^made\t(\d+)') {
        $when = [DateTimeOffset]::FromUnixTimeMilliseconds([long]$Matches[1]).ToLocalTime().ToString("yyyy-MM-dd HH:mm")
    }
    Write-Host ""
    $a = ("" + (Read-Host (T restore_q $when).TrimEnd(":", " "))).Trim()
    if ($a -match '^(n|tidak|\u0e44\u0e21\u0e48)') { $restore = $null }
}
Write-Host ""
Write-Host (T installing)
$out = (Adb install -r $Apk) -join "`n"
# The car has a newer version than the latest release (a test version), or the kept settings
# of one: put back the copy uninstall-windows.bat saved when it took the app off.
if ($out -match "VERSION_DOWNGRADE") {
    $savedApk = Get-ChildItem -Path (Join-Path $Here "nag-killer-backup") -Filter "naglab-*.apk" -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($savedApk) {
        Write-Host (T newer_back $savedApk.Name)
        $out = (Adb install -r $savedApk.FullName) -join "`n"
    }
}
if ($out -notmatch "Success") {
    Write-Host $out
    if ($out -match "VERSION_DOWNGRADE") { Stop-Install (T err_downgrade "uninstall-windows.bat") }
    elseif ($out -match "UPDATE_INCOMPATIBLE|SIGNATURES") { Stop-Install (T err_signature "`"$Adb`" -s $Ser uninstall $Pkg") }
    else { Stop-Install (T err_failed) }
}
# lets the system bring the app back after the car shuts it down
Adb shell cmd notification allow_listener "$Pkg/$Pkg.NagListener" | Out-Null
# lets the floating button show over other apps
Adb shell appops set $Pkg SYSTEM_ALERT_WINDOW allow | Out-Null
# lets the mini Live window show on the home screen only (0.10.17); without it, it shows everywhere
Adb shell appops set $Pkg GET_USAGE_STATS allow | Out-Null
# lets the app switch debugging back on when the car turns it off (Keep debugging on)
Adb shell pm grant $Pkg android.permission.WRITE_SECURE_SETTINGS | Out-Null
# background helper (brings the app back within seconds of a restart)
if ($Wd -and (Test-Path $Wd)) {
    # /data/local/tmp, or shared storage where the car locks it (Shark 6, #22)
    $dir = ((Adb shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do mkdir -p "$d" 2>/dev/null; if ( : > "$d/.naglab_w" ) 2>/dev/null; then rm -f "$d/.naglab_w"; echo "$d"; exit 0; fi; done; echo /data/local/tmp') | Select-Object -Last 1).Trim()
    if (-not $dir.StartsWith("/")) { $dir = "/data/local/tmp" }
    Adb push $Wd "$dir/naglab_watchdog.sh" | Out-Null
    # In shared storage the script is run from memory: any app can write the file there.
    $remote = "D=$dir; " + 'S=$D/naglab_watchdog.sh; chmod 755 $S; rm -f $D/naglab_watchdog.disabled; ' +
        'P=$(cat $D/naglab_watchdog.pid 2>/dev/null); ' +
        'if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q naglab_watchdog /proc/$P/cmdline 2>/dev/null; then ' +
        'kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi; ' +
        'rm -f $D/naglab_watchdog.pid; ' +
        'case $D in /data/local/tmp) setsid nohup sh $S >/dev/null 2>&1 </dev/null & ;; ' +
        '*) setsid nohup sh -c "$(cat $S)" $S >/dev/null 2>&1 </dev/null & ;; esac'
    Adb shell $remote | Out-Null
}
Adb shell am start -n "$Pkg/.MainActivity" | Out-Null
if ($restore) {
    # The saved copy goes to the app as base64 in broadcasts, a piece at a time (Android 11
    # keeps adb out of the app's own folders); it answers "got N" and, after the last piece,
    # "restored ..." or "failed ...", then restarts itself. No answer = a version without it.
    Write-Host ""
    Write-Host (T restoring)
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($restore.FullName))
    $parts = [int][Math]::Max(1, [Math]::Ceiling($b64.Length / 20000))
    # (the app's last answer)
    function Send-Settings {
        $got = ""
        for ($p = 0; $p -lt $parts; $p++) {
            $piece = $b64.Substring($p * 20000, [Math]::Min(20000, $b64.Length - $p * 20000))
            $r = @(Adb shell am broadcast -f 32 -n "$Pkg/.SettingsBackup" -a "$Pkg.RESTORE_SETTINGS" --ei part $p --ei parts $parts --es data $piece) -join ""
            $got = ""
            if ($r -match 'data="([^"]*)"') { $got = $Matches[1] }
            if ($got -ne "got $p") { break }
        }
        return $got
    }
    $got = Send-Settings
    if (-not $got) {
        # No answer: the latest release is older than the version that made this copy (a test
        # version) and can't take it. The remover saved that version's app file next to the copy:
        # put it on over the release (same key, newer, so it installs as an update) and ask again.
        # Without this a wiped car could never get a test version's settings back: the next run
        # finds the app installed and doesn't offer them.
        # (The file of the very version named in the copy; failing that, the newest one saved.)
        $savedApk = $null
        $madeBy = Get-Content -Path $restore.FullName -Encoding UTF8 | Where-Object { $_ -match '^app\t([0-9A-Za-z._-]+)$' } | Select-Object -First 1
        if ($madeBy -match '^app\t([0-9A-Za-z._-]+)$') {
            $exact = Join-Path $restore.DirectoryName ("naglab-" + $Matches[1] + ".apk")
            if (Test-Path $exact) { $savedApk = Get-Item $exact }
        }
        if (-not $savedApk) {
            $savedApk = Get-ChildItem -Path $restore.DirectoryName -Filter "naglab-*.apk" -ErrorAction SilentlyContinue |
                Sort-Object LastWriteTime -Descending | Select-Object -First 1
        }
        if ($savedApk) {
            Write-Host (T newer_back $savedApk.Name)
            if (((Adb install -r $savedApk.FullName) -join "`n") -match "Success") {
                Adb shell am start -n "$Pkg/.MainActivity" | Out-Null
                $got = Send-Settings
            }
        }
    }
    if ($got.StartsWith("restored")) {
        Write-Host (T restored)
        Start-Sleep -Seconds 2
        Adb shell am start -n "$Pkg/.MainActivity" | Out-Null
    } elseif (-not $got) {
        Write-Host (T restore_old)
    } else {
        Write-Host (T restore_failed ($got -replace '^failed ', ''))
    }
}
$ver = ""
$line = (Adb shell dumpsys package $Pkg) | Where-Object { $_ -match "versionName=" } | Select-Object -First 1
if ($line) { $ver = ($line -split "=")[1].Trim() }

Write-Host ""
Write-Host (T finished $ver) -ForegroundColor Green
Write-Host (T done2)
Write-Host (T done3)
Write-Host ""
Write-Host (T done_tip)
Write-Host ""
try { Stop-Transcript | Out-Null } catch { }
Read-Host (T close).TrimEnd(".", " ") | Out-Null
