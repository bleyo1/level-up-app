# Level Up: plan dnia, treningi i XP

Aplikacja działa w całości na telefonie, bez serwera i bez konta. Dane zapisują się na urządzeniu.

## Sposób 1: najszybszy, iPhone i Android (bez budowania)
1. Wrzuć folder `www` na darmowy hosting, np. https://app.netlify.com/drop (przeciągnij folder) albo GitHub Pages.
2. Otwórz otrzymany link: na iPhonie w Safari, na Androidzie w Chrome.
3. iPhone: Udostępnij → „Do ekranu początkowego”. Android: menu ⋮ → „Zainstaluj aplikację”.
Działa offline po pierwszym otwarciu i ma własną ikonę.

## Sposób 2: plik APK na Androida (budowany w chmurze, za darmo)
1. Załóż konto na github.com i utwórz nowe repozytorium.
2. Wgraj do niego całą zawartość tego folderu (razem z ukrytym folderem `.github`).
3. Zakładka Actions → „Build Android APK” → Run workflow. Po kilku minutach pobierz artefakt „LevelUp-android-apk”.
4. Rozpakuj, wgraj `app-debug.apk` na telefon i zainstaluj (Android poprosi o zgodę na instalację z nieznanych źródeł).

## Sposób 3: iPhone jako prawdziwa aplikacja
Apple nie pozwala zainstalować aplikacji bez podpisu, więc wybierz jedno:
- **Mac z Xcode:** `npm install && npx cap add ios && npx cap open ios`, wybierz iPhone i Run. Z darmowym Apple ID aplikacja działa 7 dni, potem trzeba ją zainstalować ponownie.
- **Bez Maca:** workflow „Build iOS (unsigned IPA)” tworzy niepodpisany .ipa, który podpiszesz własnym Apple ID programem Sideloadly lub AltStore (też 7 dni).
- **Na stałe:** płatne konto Apple Developer (99 USD rocznie) i TestFlight albo App Store.

## Dane
Dane aplikacji w przeglądarce, w APK i w iOS są osobne. Przenosisz je przez Ustawienia → Dane (kopia zapasowa).
