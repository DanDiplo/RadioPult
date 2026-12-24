# RadioPult – UNDOK alternative for Android

[![Download APK](https://img.shields.io/github/v/release/CSchoch/RadioPult?label=Download%20APK&logo=android)](https://github.com/CSchoch/RadioPult/releases/latest)

**RadioPult is a free Android remote control for Wi-Fi / internet radios with a Frontier Silicon module, the radios that are normally controlled with the UNDOK app.** If UNDOK no longer works for you or is no longer available, RadioPult controls the same radios over your home Wi-Fi.

*Deutsch: RadioPult ist eine kostenlose UNDOK-Alternative für Android. Die deutsche Beschreibung steht [weiter unten](#deutsch).*

**Download:** the latest APK is on the [Releases page](https://github.com/CSchoch/RadioPult/releases/latest). Download `RadioPult-….apk` on your phone, open it and allow installing from this source. New versions install as updates over the old one.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Remote with now playing, sources and presets">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="Station list">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Editing presets">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="Equalizer">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="200" alt="Radios on the network">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" width="200" alt="Radio settings">
</p>

## Which radios work?

Any radio that works with **UNDOK** should work with RadioPult. These radios use a Frontier Silicon module (for example Venice 6.5 / Venice X) and its network remote interface (FSAPI / "NetRemote"). They are sold by many brands, for example **Hama, Medion, Roberts, Technisat, Sangean, Silvercrest, Blaupunkt, Auna** and others. If your radio has a menu item like *Network › NetRemote PIN Setup*, it is very likely supported.

Did RadioPult work (or not work) with your radio? Please [open an issue](https://github.com/CSchoch/RadioPult/issues) with the model name, so others can find it. If something doesn't work, a [diagnostic log](#reporting-a-problem) helps a lot.

## Features

- First-time setup: bring a new radio from its setup Wi-Fi into your home Wi-Fi and name it (like "Set up audio system" in UNDOK), also via the WPS button, with a network cable or with a fixed IP address
- Finds radios on the network automatically (or enter the IP address)
- Power on / standby, source (internet radio, DAB, FM, Bluetooth, AUX …), volume and mute; the phone's volume buttons control the radio
- Play / stop, next / previous, shuffle, repeat and a seek bar where the source supports them; station name, track info, more details and station logo
- Radio stations use one line of text in turn for songs and other messages: the player keeps the current song (for up to three minutes) and the latest message visible side by side, **ⓘ** lists the recent texts in full
- FM: frequency display, tuning slider and steps, station search up / down
- Presets (favorites): recall, see which one is playing, save the current station or any station from the list, rename, change the stream address, delete, reorder. Some radios can't delete or move favorites over the network (for example the DAB 9000CDi with older firmware): there the app hides those buttons and explains how to overwrite a slot instead
- See the favorites of another source without stopping the music: tap the source, and the radio only switches when you choose a favorite or **Switch to …**. The app shows the favorites it last saw there, so a source has to be opened once first. Before playing, it checks that the favorite is still on the radio
- Station list for internet radio and DAB (with search, DAB scan with live count), CD track list, USB / music browsing, context menus and sign-in forms of the radio's services
- Multiroom groups (create, add and remove radios, volume of all and of each) and stereo pairs
- Play music from the phone on the radio (UPnP)
- Bluetooth: make the radio visible for pairing, see paired devices
- Optional media notification with lock-screen controls (off by default, *Settings › Controls in notification*)
- Equalizer presets, custom bass / treble and loudness
- Settings: device and network info, rename radio, language, sleep timer, date and time (time zone, daylight saving time, phone time), internet radio quality, delay for external speakers, find radio (plays a tone), factory reset, share a diagnostic log for bug reports
- Remembers the last radio and its PIN and reconnects on start
- App in English and German (follows the phone language), with selectable colors and light or dark mode
- No account, no ads, no tracking. The app controls the radio directly over the local network.

### Appearance and artwork in the 1.8.0 development build

Tap the palette on the device list or open **Settings › Appearance**. Android 12 and later use system colors by default. Older phones start with Ocean. You can also choose Classic orange. Light and dark mode follow the phone unless you override them. The player takes a light tint from the current cover or logo.

The player uses images hosted by the radio and artwork embedded in music on your phone. **External artwork** is off by default. Turn it on to fetch images from other websites specified by the radio, including for notifications. Those sites can see your IP address.

With External artwork on, RadioPult also keeps the logos of your Internet radio favorites. Play a favorite for a few seconds and its logo stays in the favorites list. This works if the radio supplies a logo from Frontier Silicon's station directory (`assets.wifiradiofrontier.com`). Images from other addresses are shown but not kept, as they may be song covers. The logos stay on this phone, are left out of backups and are deleted when you turn the option off. A logo you chose yourself takes priority. Changing the stream address of a favorite means its logo has to be learned again.

**Settings › Appearance › Automatic album artwork** is off by default. If enabled, RadioPult sends the playing artist and title to [MusicBrainz](https://musicbrainz.org/) for matching, including while playback controls are active in the background. For music on your phone, it searches only the playing track and only if it has no readable embedded cover. The album name stays on your phone. MusicBrainz is often busy, so a cover may appear late or not at all. [Cover Art Archive](https://coverartarchive.org/) and [Internet Archive](https://archive.org/) receive image requests using release identifiers. These services can see your IP address and infer what you listen to. Artwork belongs to its respective rights holders.

The app reads separate fields or a broadcast line such as “Artist – Title”. It checks any known album locally. Otherwise it checks up to 100 recordings and prefers the artist’s own releases, albums before singles and the earliest first. The artist’s own single takes priority over another artist’s album. Compilations are excluded, and live versions and remixes only count if the title names them. The cover may differ from the release on air. If a cover is missing it can try one other matching release group. Searches are spaced at least a second apart. If a service is busy or unavailable, the usual artwork or initials remain. While the same track is playing, the app tries again up to six times, with pauses that grow from a few seconds to about a minute. If a service asks this phone to slow down, lookups pause for at least two minutes. Covers and missed searches are cached in memory only. Turning the option off clears this cache.

For official DAB+ logos, turn on **Settings › Appearance › Logos from DAB broadcasters**. The app loads the public [RadioDNS](https://radiodns.org/) station lists of large broadcasters in your phone's country (UK: BBC, Global, Bauer, News Broadcasting; Germany: ARD, Deutschlandradio). It matches station names against them on your phone, for the station list, favorites and player. If the radio reports the broadcast ID of the playing station, the app also uses it to find the exact logo, including from other broadcasters. This lookup goes through your phone's DNS service and needs Android 10. Broadcasters can see your IP address. To see whether your radio reports the ID, play a DAB station and tap **ⓘ** in the player.

For other missing DAB+ and Internet radio logos, turn on **Settings › Appearance › Automatic station logos**. It searches [Radio Browser](https://www.radio-browser.info/) for the names of your favorites and the stations you view in the DAB list, and loads matching images from other sites. DAB searches also send the country your phone is in, to rule out stations of the same name elsewhere. Matches are cached for a week. Both options are separate and off by default. A broadcaster's logo takes priority.

Logo searches try up to three spellings of the station name. For example, the app can find “Capital Dance” from “CapitalDance” and check “BBC R5L” against “BBC Radio 5 Live”. DAB names are limited to 16 characters, so some drop vowels. If nothing matches, the app also searches without the last word and compares the results.

With broadcaster logos on, the app also shows full DAB names such as “BBC Radio 1 Anthems” from the same lists. Otherwise it only separates joined words (“Capital Dance”). The names saved on the radio stay unchanged. It keeps service numbers and regional names distinct. If an abbreviation could mean several stations or a name matches multiple countries, the app leaves the initials in place. Your saved station names stay unchanged.

To choose a logo yourself, open **Favorites › Edit › ⋮ › Station logo**. Pick a local image (up to 5 MB), or choose **Find a logo online** and press **Search** to send the search term to Radio Browser and load previews. Tap a result to keep a copy on this phone. Manual logos take priority over automatic matches. Removing a manual logo restores automatic matching if enabled.

Not included (compared to UNDOK): alarms, firmware updates, Spotify Connect and other streaming apps. RadioPult is Android only (Android 8.0 or newer); there is no iPhone version.

## Connecting

- Phone and radio must be on the **same Wi-Fi**.
- The **PIN** is `1234` on most radios. You can find it on the radio under *Settings › Network › NetRemote PIN Setup*. Saved PINs stay on the phone and are left out of Android backups, so a new phone may ask for them again.
- **New radio:** tap *New radio* in the device list. The radio must be in setup mode (new or after a factory reset, or on the radio *Network › Network wizard*). From Android 10 the app connects to the radio's setup Wi-Fi itself; on older phones connect to "Setup …" once in the Wi-Fi settings.
- If the radio is not found automatically, look up its IP address on the radio (*Network › View settings*) or in your router and enter it manually.
- If the radio stops answering, the app shows “Reconnecting…” and locks the controls until it is back. If connecting takes too long, tap **Cancel** in the device list.
- Long lists load in groups of up to 200 entries. Scroll to the end of the list to load the next group. The filter searches only loaded entries. Where supported, the counter shows how many entries the radio reports for this folder. Numbers in category names can differ from that count.
- When you revisit an Internet radio folder, the first group of entries can appear immediately. Wait for the progress bar to disappear before selecting a station. The app checks the live list because station numbers can change. It keeps up to eight folder previews in memory for two minutes. Leaving the browser or reloading clears them.

## Reporting a problem

If something doesn't work with your radio, please [open an issue](https://github.com/CSchoch/RadioPult/issues) with the radio's model name and attach a diagnostic log:

1. Reproduce the issue, for example by trying to connect or opening a folder.
2. Within a day, tap *Share diagnostic log* on the device list, in the PIN dialog after an error, or in *Settings*. This works even if the radio is unreachable or you had to force-stop the app.
3. Choose where to send it, for example e-mail, a messenger or Save to Drive, and attach the text to the issue.

The log shows what the app asked the radio and what the radio answered, so the problem can be found without a USB cable or developer tools. It holds:

- the RadioPult version, the Android version and the phone model, and the radio's model and firmware version
- up to 600 recent log entries, including request times, commands, response times, errors and the number of items returned per page. Requests from the media service are marked `media`.
- a condensed copy of the last 24 hours: commands, slow answers, errors and the requests just before an error, plus a summary of routine requests once a minute
- folder depth when available and whether the radio returned the same list again. If the folder change cannot be confirmed after a second read, use **Reload** to return to the top.
- names the app sends or reads, such as favorites and a new name for the radio

It does **not** contain the PIN, the Wi-Fi name and password you enter during setup, or the data of sign-in forms. The full entries are only kept in memory. The condensed copy is saved on the phone (up to about 150 KB) so that it survives a force stop. It is left out of backups, and entries older than 24 hours are removed when the app starts. To remove everything at once, tap *Clear diagnostic log*. Nothing leaves the phone until you share it.

Developers can see the same lines live with `adb logcat -s RadioPult`.

If all remote apps lose contact, share the log the same day. On Windows, run [Test-RadioConnection.ps1](tools/Test-RadioConnection.ps1) with `-Address` followed by the radio's IPv4 address before restarting the radio and again afterwards. It checks ping, discovery and the radio's web server once, without a PIN.

## Building the app

1. Install **Android Studio**: https://developer.android.com/studio
2. Unpack the `RadioPult` folder and open it in Android Studio with **File › Open**.
3. Wait until the "Gradle sync" has finished (it downloads quite a lot the first time). If Android Studio suggests upgrading the Android Gradle plugin, you can decline.
4. Either:
   - **Straight to the phone:** turn on developer options and USB debugging on the phone, connect it by USB, choose the device at the top and tap ▶ **Run**.
   - **As an APK file:** **Build › Build App Bundle(s) / APK(s) › Build APK(s)**. The file is then at `app/build/outputs/apk/debug/app-debug.apk` (it installs as "RadioPult Test" next to the release app). Copy it to the phone and open it (allow installing from unknown sources).

## Technology

- Kotlin, Jetpack Compose, Material 3, minSdk 26 (Android 8.0)
- Radios are found via SSDP and controlled through their HTTP interface (`/fsapi/GET|SET|LIST_GET_NEXT/...`), with no extra libraries
- Code: `app/src/main/java/de/radiopult/app/`
  - `fsapi/FsApiClient.kt`: interface to the radio
  - `fsapi/Discovery.kt`: finding radios
  - `fsapi/DebugLog.kt`: the diagnostic log (without PIN, passwords or form data); `fsapi/LogHistory.kt` condenses and saves it
  - `fsapi/RadioSetup.kt`: first-time setup (Wi-Fi scan, password encryption)
  - `setup/`: setup Wi-Fi and the setup flow
  - `RadioViewModel.kt`: state and commands
  - `PresetTracker.kt`: reads the favorites list again after a change until it is stable
  - `RadioName.kt`: keeps saved radio names when discovery only returns a placeholder
  - `Multiroom.kt`: multiroom groups and stereo pairs
  - `RadioService.kt`: media notification (optional) and background for music from the phone
  - `localmusic/`: music from the phone: media library, small HTTP server, UPnP control of the radio
  - `fsapi/Values.kt`: makes the radio's raw values readable (IP address, languages, time sources)
  - `ui/`: screens (`EqualizerSheet.kt` equalizer, `SettingsScreens.kt` settings, `FavoritesScreen.kt` editing favorites, `BrowseScreen.kt` station / track list, `DevicesScreen.kt` device list, `RemoteScreen.kt` remote, `SetupScreen.kt` first-time setup, `MultiroomScreen.kt` multiroom, `BluetoothScreen.kt` Bluetooth, `LocalMusicScreen.kt` music from the phone)

## Releases (building the APK automatically)

The workflow `.github/workflows/release.yml` builds a release APK for every tag `v*`/`V*` and attaches it to a GitHub release.

1. In `app/build.gradle.kts`, raise `versionCode` by 1 and set `versionName` to the new version (for example `1.8.0`). F-Droid builds the app from the tag's source code and reads the version from there.
2. Optional: write the changes for the store pages in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` and `de-DE/changelogs/<versionCode>.txt`, at most 500 characters per file (the store pages' limit).
3. Commit, then tag:

```
git tag V1.8.0
git push origin V1.8.0
```

Or enter a tag under **Actions › Release APK › Run workflow**. If the tag does not match `versionName`, the workflow stops.

For later versions to install as updates over an installed app, a fixed signing key is needed. Create it once and store it as repository secrets (**Settings › Secrets and variables › Actions**):

```
keytool -genkeypair -v -keystore radiopult.jks -alias radiopult -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 radiopult.jks   # output -> RADIOPULT_KEYSTORE_BASE64
```

| Secret | Content |
|---|---|
| `RADIOPULT_KEYSTORE_BASE64` | keystore file, base64-encoded |
| `RADIOPULT_KEYSTORE_PASSWORD` | keystore password |
| `RADIOPULT_KEY_ALIAS` | alias, for example `radiopult` |
| `RADIOPULT_KEY_PASSWORD` | key password |

Without these secrets the workflow stops instead of publishing an APK with a changing key that would not install as an update over the installed app. Keep the keystore file and the passwords safe: with a new key the app has to be uninstalled once (which loses the saved PINs).

Test builds (`assembleDebug`) are signed with the checked-in `app/debug.keystore` and install as a separate app "RadioPult Test" (`de.radiopult.app.debug`). They update each other wherever they were built and don't get in the way of the release app.

## License

RadioPult is free software under the [GNU General Public License v3.0](LICENSE).

---

<a id="deutsch"></a>

## Deutsch

Eigene Android-Fernbedienung für WLAN-Radios mit Frontier-Silicon-Modul (die Geräte, die sonst mit UNDOK gesteuert werden, z. B. viele Modelle von Hama, Medion, Roberts, Technisat, Sangean, Silvercrest u. a.). Kostenlose UNDOK-Alternative, wenn die UNDOK-App nicht mehr funktioniert oder nicht mehr verfügbar ist.

**Download:** Das aktuelle APK gibt es auf der [Releases-Seite](https://github.com/CSchoch/RadioPult/releases/latest). Am Handy `RadioPult-….apk` herunterladen, öffnen und die Installation aus dieser Quelle erlauben.

<p>
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png" width="200" alt="Fernbedienung mit aktuellem Sender, Quellen und Favoriten">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png" width="200" alt="Senderliste">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png" width="200" alt="Favoriten bearbeiten">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png" width="200" alt="Equalizer">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/5.png" width="200" alt="Radios im WLAN">
  <img src="fastlane/metadata/android/de-DE/images/phoneScreenshots/6.png" width="200" alt="Einstellungen des Radios">
</p>

### Was die App kann

- Ersteinrichtung: neues Radio über sein Setup-WLAN ins Heim-WLAN bringen und benennen (wie „Audiosystem einrichten“ in UNDOK), auch per WPS-Taste, Netzwerkkabel oder mit fester IP-Adresse
- Radios im WLAN automatisch finden (oder IP-Adresse manuell eingeben)
- Ein/Aus (Standby)
- Quelle wählen (Internetradio, DAB, UKW, Bluetooth, AUX …, je nach Gerät)
- Lautstärke und Stummschaltung, auch mit den Lautstärketasten des Handys
- Abspielen/Stopp, Vor/Zurück, Zufall, Wiederholen und Spulen, wo die Quelle das kann
- Anzeige von Sender, Titel/Info-Text, mehr Infos zum Titel und Senderlogo
- Radiosender zeigen Titel und andere Meldungen abwechselnd in einer Textzeile: Der Player behält den laufenden Titel (bis zu drei Minuten) und die letzte Meldung gleichzeitig im Blick, **ⓘ** listet die letzten Texte vollständig auf
- UKW: Frequenz anzeigen, per Schieber oder schrittweise einstellen, Sendersuche auf/ab
- Favoriten (Presets) der aktuellen Quelle anzeigen und abrufen, der laufende ist markiert
- Favoriten einer anderen Quelle ansehen, ohne die Musik zu unterbrechen: Quelle antippen, das Radio wechselt erst, wenn du einen Favoriten oder **Zu … wechseln** wählst. Die App zeigt die Favoriten, die sie dort zuletzt gesehen hat, deshalb muss jede Quelle einmal geöffnet worden sein. Vor dem Abspielen prüft sie, ob der Favorit noch im Radio gespeichert ist
- Favoriten bearbeiten: aktuellen Sender oder direkt einen Sender aus der Senderliste (☆) auf einem Platz speichern, umbenennen, Stream-Adresse ändern, löschen, Reihenfolge ändern. Manche Radios können Favoriten nicht übers Netzwerk löschen oder verschieben (z. B. das DAB 9000CDi mit älterer Firmware): Dort blendet die App diese Knöpfe aus und erklärt, wie man einen Platz stattdessen überschreibt
- Senderliste für Internetradio und DAB (inkl. Suche und DAB-Sendersuchlauf mit Zähler), Titelliste für CD, Durchsuchen von USB/Musik, Kontextmenüs und Anmeldeformulare der Dienste im Radio
- Multiroom-Gruppen (anlegen, Radios hinzufügen/entfernen, Lautstärke aller und einzeln) und Stereopaare
- Musik vom Handy auf dem Radio abspielen (UPnP)
- Bluetooth: Radio zum Koppeln sichtbar machen, gekoppelte Geräte sehen
- Auf Wunsch Medien-Benachrichtigung mit Steuerung auf dem Sperrbildschirm (ab Werk aus, *Einstellungen › Steuerung in der Benachrichtigung*)
- Einstellungen: Geräte- und Netzwerkinfos (Modell, Firmware, IP, DHCP, Gateway, DNS, MAC, WLAN und Signalstärke), Radio umbenennen, Sprache, Sleep-Timer, Datum & Uhrzeit (12/24 Stunden, Zeitquelle, Zeitzone, Sommerzeit, Uhrzeit vom Handy), Qualität Internetradio, Verzögerung externer Lautsprecher, Radio finden (Suchton), Werkseinstellungen, Diagnoseprotokoll für Fehlerberichte teilen
- Equalizer: Klang-Preset wählen (Normal, Jazz, Rock …), im eigenen Preset („My EQ“) Bass/Höhen und Loudness einstellen
- Merkt sich das zuletzt genutzte Radio und die PIN: beim Start verbindet die App sich direkt mit dem letzten Radio, bekannte Radios verbinden per Antippen ohne PIN-Abfrage (PIN ändern: Radio lange gedrückt halten)
- App auf Deutsch und Englisch (richtet sich nach der Sprache des Handys), mit wählbaren Farben und hellem oder dunklem Design

### Darstellung und Bilder in der Entwicklungsversion 1.8.0

Tippe in der Geräteliste auf die Palette oder öffne **Einstellungen › Darstellung**. Ab Android 12 sind die Systemfarben voreingestellt, auf älteren Geräten „Ozean“. Auch das klassische Orange bleibt verfügbar. Das helle oder dunkle Design folgt auf Wunsch dem System. Der Player nimmt einen leichten Farbton des aktuellen Covers oder Logos an.

Die App zeigt Bilder direkt vom Radio und eingebettete Cover der Musik auf dem Handy. **Externe Bilder** sind standardmäßig ausgeschaltet. Wenn du sie einschaltest, lädt die App auch Bilder von den Websites, die das Radio angibt, auch für die Benachrichtigung. Diese Websites sehen deine IP-Adresse.

Mit eingeschalteten externen Bildern merkt sich RadioPult auch die Logos deiner Internetradio-Favoriten. Spiele einen Favoriten ein paar Sekunden lang ab, dann bleibt sein Logo in der Favoritenliste. Das klappt, wenn das Radio ein Logo aus dem Senderverzeichnis von Frontier Silicon liefert (`assets.wifiradiofrontier.com`). Bilder von anderen Adressen zeigt die App an, speichert sie aber nicht, denn es können Albumcover sein. Die Logos bleiben auf diesem Handy, fehlen in Backups und werden beim Ausschalten der Option gelöscht. Ein selbst gewähltes Logo hat Vorrang. Wenn du die Stream-Adresse eines Favoriten änderst, muss die App sein Logo neu lernen.

**Einstellungen › Darstellung › Automatische Albumcover** ist standardmäßig ausgeschaltet. Wenn du die Option aktivierst, sendet RadioPult Künstler und Titel des laufenden Songs an [MusicBrainz](https://musicbrainz.org/), auch bei aktiver Wiedergabesteuerung im Hintergrund. Bei Musik vom Handy sucht die App nur für den laufenden Titel und nur dann, wenn sie kein eingebettetes Cover lesen kann. Der Albumname bleibt auf deinem Handy. MusicBrainz ist oft ausgelastet, deshalb erscheint ein Cover manchmal verspätet oder gar nicht. [Cover Art Archive](https://coverartarchive.org/) und [Internet Archive](https://archive.org/) erhalten Bildanfragen anhand der Kennung der Veröffentlichung. Die Dienste können deine IP-Adresse sehen und auf deine Hörgewohnheiten schließen. Die Bildrechte liegen bei den jeweiligen Rechteinhabern.

Die App erkennt getrennte Felder und Sendertexte wie „Künstler – Titel“. Einen bekannten Albumnamen prüft sie lokal. Sonst prüft sie bis zu 100 Aufnahmen und bevorzugt Veröffentlichungen der beteiligten Künstler, Alben vor Singles und die früheste zuerst. Eine eigene Single hat Vorrang vor einem Album anderer Künstler. Sampler schließt die App aus. Live-Versionen und Remixe zählen nur, wenn der Titel sie nennt. Das Cover kann von der gespielten Veröffentlichung abweichen. Fehlt das Cover, kann sie eine weitere passende Veröffentlichung prüfen. Zwischen Suchanfragen liegt mindestens eine Sekunde. Ist ein Dienst überlastet oder nicht erreichbar, bleiben das gewohnte Bild oder die Initialen sichtbar. Solange derselbe Titel läuft, versucht es die App bis zu sechsmal erneut. Die Pausen wachsen dabei von wenigen Sekunden auf etwa eine Minute. Bittet ein Dienst dieses Handy, langsamer zu sein, pausiert die Suche mindestens zwei Minuten. Treffer und erfolglose Suchen bleiben nur im Arbeitsspeicher. Beim Ausschalten der Option wird dieser Cache geleert.

Offizielle DAB+-Logos bekommst du mit **Einstellungen › Darstellung › Logos der DAB-Sender**. Die App lädt die öffentlichen [RadioDNS](https://radiodns.org/)-Senderlisten großer Anbieter im Land deines Handys (Deutschland: ARD, Deutschlandradio; Großbritannien: BBC, Global, Bauer, News Broadcasting). Die Sendernamen vergleicht sie auf dem Handy, für Senderliste, Favoriten und Player. Meldet das Radio die Kennung des laufenden Senders, findet die App damit das genaue Logo, auch bei anderen Anbietern. Diese Abfrage läuft über den DNS-Dienst deines Handys und braucht Android 10. Anbieter sehen deine IP-Adresse. Ob dein Radio die Kennung meldet, siehst du bei laufendem DAB-Sender über **ⓘ** im Player.

Weitere fehlende Logos für DAB+ und Internetradio lädst du mit **Einstellungen › Darstellung › Automatische Senderlogos**. Die App sucht bei [Radio Browser](https://www.radio-browser.info/) nach den Namen deiner Favoriten und der Sender, die du in der DAB-Liste ansiehst, und lädt passende Bilder von anderen Websites. Bei DAB sendet sie auch das Land, in dem sich dein Handy befindet, um gleichnamige Sender anderswo auszuschließen. Treffer bleiben eine Woche im Cache. Beide Optionen sind getrennt und standardmäßig ausgeschaltet. Das Logo des Anbieters hat Vorrang.

Die Logosuche probiert bis zu drei Schreibweisen des Sendernamens aus. So findet sie etwa „Capital Dance“ über „CapitalDance“ und kann „BBC R5L“ mit „BBC Radio 5 Live“ abgleichen. DAB-Namen haben höchstens 16 Zeichen, deshalb fehlen manchmal Vokale. Ohne Treffer sucht die App auch ohne das letzte Wort und vergleicht die Ergebnisse.

Sind die Logos der DAB-Sender eingeschaltet, zeigt die App aus denselben Listen auch volle DAB-Namen wie „BBC Radio 1 Anthems“. Sonst trennt sie nur zusammengeschriebene Wörter („Capital Dance“). Die im Radio gespeicherten Namen bleiben unverändert. Sendernummern und Regionen bleiben bei der Suche erhalten. Wenn mehrere Sender zu einem Kürzel passen oder ein Name in mehreren Ländern vorkommt, bleiben die Initialen sichtbar. Gespeicherte Sendernamen ändern sich nicht.

Unter **Favoriten › Bearbeiten › ⋮ › Senderlogo** kannst du ein Bild vom Handy auswählen (bis 5 MB) oder **Logo online suchen** wählen. Mit **Suchen** wird der Suchtext an Radio Browser geschickt und die Vorschau von Bildanbietern geladen. Tippe auf ein Ergebnis, um es auf diesem Handy zu speichern. Manuell gewählte Logos haben Vorrang. Wenn du ein Logo entfernst, greift wieder die automatische Suche, sofern sie eingeschaltet ist.

Nicht enthalten (im Vergleich zu UNDOK): Wecker, Firmware-Updates, Spotify Connect und andere Streaming-Apps.

Funktioniert etwas nicht mit deinem Radio? Bitte [ein Issue anlegen](https://github.com/CSchoch/RadioPult/issues) mit dem Modellnamen und ein [Diagnoseprotokoll](#problem-melden) anhängen.

### Problem melden

Funktioniert etwas mit deinem Radio nicht, hilft ein Diagnoseprotokoll beim Issue sehr:

1. Den Fehler nachstellen, z. B. beim Verbindungsversuch oder beim Öffnen eines Ordners.
2. Innerhalb eines Tages auf *Diagnoseprotokoll teilen* tippen. Das geht in der Geräteliste, nach einem Fehler im PIN-Dialog oder in den *Einstellungen*, auch wenn das Radio nicht erreichbar ist oder du die App zwangsweise beenden musstest.
3. Auswählen, wohin es gehen soll, z. B. Mail, Messenger oder in Drive speichern, und den Text an das Issue anhängen.

Das Protokoll zeigt, was die App das Radio gefragt und was das Radio geantwortet hat. So lässt sich der Fehler finden, ohne USB-Kabel oder Entwicklerwerkzeuge. Es enthält:

- die Version von RadioPult, die Android-Version und das Handymodell, dazu Modell und Firmware-Version des Radios
- bis zu 600 aktuelle Protokolleinträge mit Uhrzeit, Befehl, Antwortzeit, Fehlern und Anzahl der Einträge pro Listenseite. Anfragen des Mediendienstes sind mit `media` gekennzeichnet.
- eine gekürzte Kopie der letzten 24 Stunden: Befehle, langsame Antworten, Fehler und die Anfragen kurz vor einem Fehler, dazu jede Minute eine Zusammenfassung der regelmäßigen Anfragen
- die Ordnertiefe, sofern verfügbar, und ob das Radio dieselbe Liste erneut geliefert hat. Wenn sich der Ordnerwechsel auch beim zweiten Lesen nicht bestätigen lässt, gelangst du mit **Neu laden** zurück zur obersten Ebene.
- Namen, die die App sendet oder liest, z. B. Favoritennamen oder einen neuen Namen für das Radio

Es enthält **nicht** die PIN, den bei der Einrichtung eingegebenen WLAN-Namen samt Passwort oder die Daten von Anmeldeformularen. Die vollständigen Einträge liegen nur im Speicher. Die gekürzte Kopie wird auf dem Handy gespeichert (bis etwa 150 KB), damit sie ein erzwungenes Beenden übersteht. Sie ist von Backups ausgenommen, und Einträge, die älter als 24 Stunden sind, werden beim Start der App entfernt. Mit *Diagnoseprotokoll löschen* entfernst du alles sofort. Das Protokoll verlässt das Handy erst, wenn du es teilst.

Entwickler sehen dieselben Zeilen live mit `adb logcat -s RadioPult`.

Wenn alle Fernbedienungs-Apps die Verbindung verlieren, teile das Protokoll noch am selben Tag. Unter Windows kannst du [Test-RadioConnection.ps1](tools/Test-RadioConnection.ps1) mit `-Address` und der IPv4-Adresse des Radios vor und nach dem Neustart des Radios ausführen. Das Skript prüft einmalig und ohne PIN, ob das Radio auf Ping, Gerätesuche und Webanfragen antwortet.

### So baust du die App

1. **Android Studio** installieren: https://developer.android.com/studio
2. Den Ordner `RadioPult` entpacken und in Android Studio mit **File › Open** öffnen.
3. Warten, bis der „Gradle Sync“ fertig ist (lädt beim ersten Mal einiges herunter). Falls Android Studio ein Upgrade des Android-Gradle-Plugins vorschlägt, kannst du das ablehnen.
4. Entweder:
   - **Direkt aufs Handy:** Am Handy die Entwickleroptionen und USB-Debugging aktivieren, per USB verbinden, oben das Gerät wählen und auf ▶ **Run** tippen.
   - **Als APK-Datei:** **Build › Build App Bundle(s) / APK(s) › Build APK(s)**. Die Datei liegt danach unter `app/build/outputs/apk/debug/app-debug.apk` (installiert sich als „RadioPult Test“ neben der Release-App). Aufs Handy kopieren und öffnen (Installation aus unbekannten Quellen erlauben).

### Verbinden

- Handy und Radio müssen im **selben WLAN** sein.
- Die **PIN** ist bei den meisten Geräten `1234`. Am Radio steht sie meist unter *Einstellungen › Netzwerk › NetRemote PIN-Einstellungen*. Gespeicherte PINs bleiben auf dem Handy und fehlen in Android-Backups. Ein neues Handy fragt deshalb eventuell noch einmal danach.
- **Neues Radio:** In der Geräteliste auf „Neues Radio“ tippen. Das Radio muss im Setup-Modus sein (neu bzw. nach dem Zurücksetzen, oder am Radio *Netzwerk › Netzwerkassistent*). Ab Android 10 verbindet sich die App selbst mit dem Setup-WLAN, sonst einmal in den WLAN-Einstellungen mit „Setup …“ verbinden.
- Wird das Radio nicht automatisch gefunden: IP-Adresse am Radio nachsehen (*Netzwerk › Einstellungen anzeigen*) oder im Router und manuell eingeben.
- Antwortet das Radio nicht mehr, zeigt die App „Verbindung wird wiederhergestellt…“ und sperrt die Bedienung, bis es wieder da ist. Dauert das Verbinden zu lange, tippe in der Geräteliste auf **Abbrechen**.
- Lange Listen lädt die App in Teilen von bis zu 200 Einträgen. Beim Scrollen ans Ende der Liste lädt der nächste Teil. Der Filter durchsucht nur geladene Einträge. Wenn das Radio die Anzahl der Einträge im aktuellen Ordner meldet, zeigt die App sie an. Zahlen im Kategorienamen können davon abweichen.
- Wenn du einen Internetradio-Ordner erneut öffnest, kann die App die ersten Einträge sofort anzeigen. Warte mit der Senderauswahl, bis der Ladebalken verschwindet. Die App prüft die aktuelle Liste, weil sich Sendernummern ändern können. Sie behält bis zu acht Ordnervorschauen für zwei Minuten im Arbeitsspeicher. Beim Verlassen oder Neuladen der Senderliste werden sie gelöscht.

### Technik

- Kotlin, Jetpack Compose, Material 3, minSdk 26 (Android 8.0)
- Gerätesuche per SSDP, Steuerung über die HTTP-Schnittstelle der Radios (`/fsapi/GET|SET|LIST_GET_NEXT/...`) – keine zusätzlichen Bibliotheken
- Code: `app/src/main/java/de/radiopult/app/`
  - `fsapi/FsApiClient.kt` – Schnittstelle zum Radio
  - `fsapi/Discovery.kt` – Gerätesuche
  - `fsapi/DebugLog.kt` – das Diagnoseprotokoll (ohne PIN, Passwörter und Formulardaten); `fsapi/LogHistory.kt` kürzt und speichert es
  - `fsapi/RadioSetup.kt` – Ersteinrichtung (WLAN-Suche, Passwort-Verschlüsselung)
  - `setup/` – Setup-WLAN und Ablauf der Einrichtung
  - `RadioViewModel.kt` – Zustand und Befehle
  - `PresetTracker.kt` – Favoritenliste nach Änderungen neu einlesen, bis sie stabil ist
  - `RadioName.kt` – gespeicherte Radionamen behalten, wenn die Suche nur einen Platzhalter liefert
  - `Multiroom.kt` – Multiroom-Gruppen und Stereopaare
  - `RadioService.kt` – Medien-Benachrichtigung (optional) und Hintergrund für Musik vom Handy
  - `localmusic/` – Musik vom Handy: Medienbibliothek, kleiner HTTP-Server, UPnP-Steuerung des Radios
  - `fsapi/Values.kt` – Rohwerte des Radios lesbar machen (IP-Adresse, Sprachen, Zeitquellen)
  - `ui/` – Bildschirme (`EqualizerSheet.kt` – Equalizer, `SettingsScreens.kt` – Einstellungen, `FavoritesScreen.kt` – Favoriten bearbeiten, `BrowseScreen.kt` – Sender-/Titelliste, `DevicesScreen.kt` – Geräteliste, `RemoteScreen.kt` – Fernbedienung, `SetupScreen.kt` – Ersteinrichtung, `MultiroomScreen.kt` – Multiroom, `BluetoothScreen.kt` – Bluetooth, `LocalMusicScreen.kt` – Musik vom Handy)

### Releases (APK automatisch bauen)

Der Workflow `.github/workflows/release.yml` baut bei jedem Tag `v*`/`V*` ein Release-APK und hängt es an ein GitHub-Release.

1. In `app/build.gradle.kts` `versionCode` um 1 erhöhen und `versionName` auf die neue Version setzen (z. B. `1.8.0`). F-Droid baut die App aus dem Quellcode des Tags und liest die Version von dort.
2. Optional: Änderungen für die Store-Seiten in `fastlane/metadata/android/de-DE/changelogs/<versionCode>.txt` und `en-US/changelogs/<versionCode>.txt` eintragen, je Datei höchstens 500 Zeichen (Grenze der Store-Seiten).
3. Committen, dann taggen:

```
git tag V1.8.0
git push origin V1.8.0
```

Alternativ unter **Actions › Release APK › Run workflow** einen Tag eingeben. Passt der Tag nicht zu `versionName`, bricht der Workflow ab.

Damit spätere Versionen sich über eine installierte App aktualisieren lassen, braucht es einen festen Signaturschlüssel. Einmalig erzeugen und als Repository-Secrets (**Settings › Secrets and variables › Actions**) hinterlegen:

```
keytool -genkeypair -v -keystore radiopult.jks -alias radiopult -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 radiopult.jks   # Ausgabe -> RADIOPULT_KEYSTORE_BASE64
```

| Secret | Inhalt |
|---|---|
| `RADIOPULT_KEYSTORE_BASE64` | Keystore-Datei, base64-kodiert |
| `RADIOPULT_KEYSTORE_PASSWORD` | Keystore-Passwort |
| `RADIOPULT_KEY_ALIAS` | Alias, z. B. `radiopult` |
| `RADIOPULT_KEY_PASSWORD` | Schlüssel-Passwort |

Ohne diese Secrets bricht der Workflow ab, statt ein APK mit wechselndem Schlüssel zu veröffentlichen, das sich nicht über die installierte App aktualisieren lässt. Die Keystore-Datei und die Passwörter gut aufbewahren: Mit einem neuen Schlüssel muss die App einmal deinstalliert werden (dabei gehen die gespeicherten PINs verloren).

Test-Builds (`assembleDebug`) werden mit dem eingecheckten `app/debug.keystore` signiert und als eigene App „RadioPult Test“ (`de.radiopult.app.debug`) installiert. Sie lassen sich untereinander aktualisieren, egal wo sie gebaut wurden, und kommen der Release-App nicht in die Quere.

### Lizenz

RadioPult ist freie Software unter der [GNU General Public License v3.0](LICENSE).
