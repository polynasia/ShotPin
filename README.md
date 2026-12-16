# ShotPin

Android app for saving photo spots fast: map on the current location, one tap pins a
spot, description by voice or text, photos, categories, list and map markers, export
for Google Maps. Behaviour and scope: [docs/SPEC.md](docs/SPEC.md).

## Building in Android Studio

1. Clone the repo and open the folder in Android Studio.
2. Let the Gradle sync finish. Android Studio uses the Gradle wrapper and installs
   missing SDK parts itself.
3. Add the Maps API key (below). Without it the app builds and runs, but the map
   stays empty.
4. Run the `app` configuration on a device (Android 10 or newer).

After every update: `git pull`, then Gradle sync in Android Studio.

## Google Maps API key

The key is never committed. Each PC keeps it in its own `local.properties` in the
repo root (Android Studio creates the file with `sdk.dir`):

```
MAPS_API_KEY=AIza...
```

The key is restricted in the Google Cloud console to Android apps with package
`com.polynasia.shotpin` and the debug SHA-1 of each PC you build on. To read the
SHA-1 of a PC, open the Terminal in Android Studio (repo root) and run:

```
.\gradlew signingReport
```

(`./gradlew signingReport` on macOS/Linux.) Copy the `SHA1` line of variant `debug`.
Without a terminal: in the Gradle tool window use "Execute Gradle Task" (or press Ctrl
twice) and enter `gradle signingReport`. Add that SHA-1 to the key's Android restriction
for every new PC.

## Data safety

Android's cloud Auto Backup keeps the spots, but not the photos (they would exceed the
25 MB limit). Use "Create backup" in the spot list menu now and then and keep the ZIP
somewhere safe (e.g. Google Drive). "Restore backup" merges it into the current data
and also brings back photos after a reinstall; restoring the same file twice is harmless.

## Command line

```
./gradlew assembleDebug        # APK in app/build/outputs/apk/debug/
./gradlew lintDebug            # lint, warnings are errors
./gradlew testDebugUnitTest    # unit tests
```
