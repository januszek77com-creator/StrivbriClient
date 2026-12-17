# Strivbri Client
Budowanie: otwórz folder w Android Studio (Koala+), poczekaj na sync Gradle,
Build > Build APK(s). APK: app/build/outputs/apk/debug/app-debug.apk

Użycie: Launch -> zezwól na "wyświetlanie nad innymi aplikacjami" -> Launch jeszcze raz.
Po starcie Minecrafta pojawia się ikona "S" (przeciągalna); klik otwiera menu modułów.

Co działa od razu: FPS (liczone z odświeżania ekranu), CPS (liczone z dotknięć ekranu).
Keystrokes / Tablist / Air Swing: UI jest gotowe, dane muszą dostarczyć hooki w grze
przez obiekt GameBridge (Modules.kt).
- 50 dodatkowych modułów (Extras.kt): info, bateria, system, sieć, gra, celowniki, wygląd.
