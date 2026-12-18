# ShotPin — Status

Current technical state. Behaviour and scope: `docs/SPEC.md`.

## Environment
- JDK 21 (the sandbox has it preinstalled; Android Studio brings its own).
  Bytecode target is Java 17.
- Android SDK: platform `android-37.2`, build-tools `36.0.0`, platform-tools.
- Gradle via wrapper (`gradle/wrapper/gradle-wrapper.properties`, checksum pinned).
- Network: Google Maven, Maven Central, `services.gradle.org` and `downloads.gradle.org`
  must be reachable; in the sandbox also `maven-central.storage-download.googleapis.com`
  (allowed in the owner's claude.ai settings). The Gradle Plugin Portal is not needed and
  not used.

### Sandbox setup
```
./tools/setup-sandbox.sh
```
Installs the SDK to `/opt/android-sdk` (or `$ANDROID_HOME`) and adds `sdk.dir` and an
empty `MAPS_API_KEY` to `local.properties` if missing. Safe to repeat.
Maven Central throttles the sandbox with HTTP 429, at times for hours, so the script also
puts Google's Maven Central mirror first, in user-level files only:
`~/.gradle/init.d/maven-central-mirror.gradle` (plugins and dependencies; Maven Central
stays as fallback for anything not mirrored yet) and `robolectricRepoUrl` in
`~/.gradle/gradle.properties` (Robolectric's runtime jars). A blocked mirror would fail
the build, not be skipped.

## Commands
Build, lint and unit tests in one run (repo root):
```
./gradlew --no-daemon --max-workers=1 assembleDebug lintDebug testDebugUnitTest
```
- `--max-workers=1` keeps parallel downloads low. If a run still fails with "429 Too Many
  Requests", check that the mirror from the setup is in place (`repo1.maven.org` is
  throttled the same way as `repo.maven.apache.org`).
- Warnings are errors: Kotlin `allWarningsAsErrors`, lint `warningsAsErrors`. Lint checks
  that only report newer versions or API levels are disabled in `app/build.gradle.kts`.
- APK: `app/build/outputs/apk/debug/app-debug.apk`.
- `ksp.incremental=false` (gradle.properties): KSP's incremental cache failed with
  "Number of loaded files in snapshots differs" after source changes.
- Build cache and configuration cache are on (gradle.properties). Gradle tracks
  `local.properties` as a configuration input: changing the Maps key recalculates the
  configuration (checked in 0.1.12). The configuration cache speeds up builds and runs,
  not the Android Studio Gradle sync.

## Not runnable in the sandbox
- Instrumented tests (`androidTest`) and anything on a real device or emulator: map
  display, GPS fix, voice input, camera, sharing to other apps, Auto Backup.
  These are tested by the owner on his phone and reported as "not tested" here.
- Unit tests use Robolectric for Room (in-memory database) and plain JUnit for logic.
  On first run Robolectric downloads its Android runtime jar (~220 MB) into
  `~/.m2/repository`, from the Gradle property `robolectricRepoUrl` (sandbox: the mirror),
  else `repo.maven.apache.org`.

## Versions and dependencies
- Version source: `app/build.gradle.kts`, `defaultConfig` (`versionName`, `versionCode`).
  Every delivery bumps the patch number and `versionCode` by 1.
- All dependency and plugin versions: `gradle/libs.versions.toml`.
- AGP 9 compiles Kotlin itself; the root `build.gradle.kts` declares the Kotlin plugin
  with `apply false` only to pin the Kotlin version used by AGP, Compose and KSP.
- `compileSdk` 37.2 (`release(37) { minorApiLevel = 2 }`) because current AndroidX and
  maps-compose 10 require at least 37.1; `targetSdk` 36, `minSdk` 29.
- Room schema exports: `app/schemas/` (committed; needed for future migrations).

## Maps API key
- Read from `MAPS_API_KEY` in the untracked `local.properties` (repo root) into the
  manifest placeholder and `BuildConfig.HAS_MAPS_API_KEY`. Empty key: the build works,
  the map stays empty and the app shows a hint.
- The key is restricted to package `com.polynasia.shotpin` plus the debug SHA-1 of each of
  the owner's PCs. Read a PC's SHA-1 with `gradlew signingReport` (variant `debug`,
  line `SHA1`); details in `README.md`.

## Code map
- `map/MapRenderer.kt`: provider-neutral map API (`MapMarker`, `CameraRequest` move/zoom/
  follow, `CameraView`, `MapViewType`, `LabelRequest`, long press, marker and label click,
  gesture start, camera idle with `CameraGesture` none/pan/zoom); `map/google/GoogleMapRenderer.kt`
  is the only Google Maps code. Pan vs. zoom: the zoom when the move reason turns GESTURE
  against the zoom at idle (a gesture stopping an animation may never let `isMoving` drop).
  `Follow` keeps the zoom the camera has or is heading to (pending animation). Provider
  choice: `AppContainer.mapRenderer`.
- `ui/map/MapViewModel.kt`: following (`LocationSource.locationUpdates`, collected by the
  screen only while started; see `CameraGesture` above), "place chosen" (pan, long press,
  marker, list focus: only then "Pin" saves the center, else a fresh fix; choosing also
  cancels a start or "My location" centering still waiting for its fix), start centering
  (once; "no saved view" decided at creation because the map saves its first idle view at
  once), list focus via `ui/map/MapFocus` (app-wide conflated channel), zoom, map type.
  `GoogleMapRenderer` keeps the target of a running animation (`PendingMove`; not cleared
  when a newer request cancels the effect, since that one reads it right after) so quick
  zoom taps add up and following keeps a fly-in's zoom; applied camera and label request
  ids are saved so they are not replayed when the map is shown again. Tilt gestures are
  off (a tilt would end following without moving the center). Camera moves use
  `newLatLngZoom`, which keeps the rotation; only `CameraRequest.NorthUp` resets it
  (`PendingMove.bearing`: a request cutting into that turn finishes it). The
  system compass is off; the screen draws its own north button from `onBearingChanged`.
  Viewing cones: one bitmap per pin hue, hidden below `DIRECTIONS_MIN_ZOOM` (16).
  `location/LocationSource` is the interface the ViewModel uses (faked in tests).
  `AppSettings` also stores the map type and the last camera view (doubles as raw bits).
- `data/db/`: Room entities `spots`, `categories`, `photos` (file names only), DAOs,
  database with default-category seeding. `data/SpotRepository.kt` on top. Schema
  version 4 (`spots.notes` by `AutoMigration(1, 2)`, `spots.address` by
  `AutoMigration(2, 3)`, `spots.accuracyMeters` and `spots.headingDegrees` by
  `AutoMigration(3, 4)`). Every schema change needs a
  migration and a commit of the exported `app/schemas/.../<n>.json`; `MigrationTest`
  builds a database from an old exported schema and opens it with the current Room setup.
  Never use destructive migration: the phone's database holds the only copy of the spots.
- `location/LocationProvider.kt`: fused location, fresh fix with timeout, falls back to
  the last known location; `pinLocation` returns a `Fix` with accuracy. `location/PinHere.kt`:
  the shared rules for pinning at a fix (permission, location switch, precise, recent fix;
  stores accuracy and true heading, flags accuracy from 25 m) used by the map and the quick
  access window. `location/Compass.kt`: `HeadingSource` (rotation vector sensor; upright =
  back camera direction, flat = phone top; declination via `GeomagneticField`),
  `compassPoint`; faked in tests by `FakeHeading` (test sources).
- `location/AddressLookup.kt` (Android `Geocoder`, async API on 33+, 20 s timeout; before
  33 the blocking call may never return offline and keeps its thread, so at most one may
  be pending, `blockingCallOnce`) and
  `location/AddressResolver.kt`: fill `spots.address` where it is null (null = not looked
  up, "" = nothing found). Triggered by the spots flow (new or restored spots), and
  `retry()` on every activity `onStart` and on `ConnectivityManager` default-network
  `onAvailable` (needs ACCESS_NETWORK_STATE); a failed (offline) spot is skipped until the
  next retry. Any exception of a lookup counts as "unavailable": the resolver runs in
  `appScope` without a handler, so it would crash the app on every start. Started by
  `AppContainer.startAddressLookup()` from the activities, not `Application.onCreate`:
  that also runs in Robolectric tests and would open the real database file there.
- `ui/quickpin/QuickPinActivity.kt`: quick access window (translucent activity, own task
  via `taskAffinity=""`, not exported, shows on the lock screen). Location works there only
  because a visible activity counts as "in use"; a background save would need "allow all
  the time". Started by the static shortcut (`res/xml/shortcuts.xml`, target is a
  non-exported activity, which launchers start as the app) and by
  `service/QuickPinTileService.kt` (`startActivityAndCollapse` with a PendingIntent on
  Android 14+, the Intent variant before; `showWhenLocked` must be in the manifest for
  SystemUI to launch it over the lock screen). The window cannot be closed while saving:
  location access ends when it is gone. "Add description" calls `MainActivity.openSpot`:
  the spot id goes through `AppContainer.openSpotRequests` (in-process, not an intent
  extra) and the app is started with a launcher intent, which brings its task up
  unchanged. `CLEAR_TOP` would finish a camera opened from the editor and lose the photo.
  `MainActivity` collects the requests only while resumed and opens the editor on top of
  the current screen.
- `share/MapsLinks.kt`: Google Maps URL and `geo:` URI, locale-independent formatting.
- `ui/`: Compose screens `map/`, `list/` and `spot/` (editor), navigation in `MainActivity`.
  One-shot ViewModel events are collected with `ui/common/CollectWhenResumed` (only while
  RESUMED, so a leaving or backgrounded screen never swallows them). Handlers launch
  snackbars instead of awaiting them: an awaited snackbar blocks the collector for seconds
  and held back navigation events (`PinSaved`). Results of export, backup, restore and
  failed photo imports go through `AppContainer.backgroundResults`; `MainActivity` shows
  them in the snackbar host of the screen on display (screens with their own host call
  `ShowResultsIn`, see `ui/common/ResultHost.kt`), else in its own fallback host. A fixed
  app-wide position covered the map's "My location" button. A screen host leaves
  composition with its screen, so results are launched, not awaited, and a result still
  showing there is dismissed when the screen goes. The map centers on the user
  once per `MapViewModel`; `GoogleMapRenderer` saves the last applied camera request id so
  returning to the map keeps the user's position. A permanently denied permission offers
  the app settings. "Pin" while following refuses with a hint when the system location switch is off
  or only approximate location is granted (Android 12+ blurs it by kilometers; "Allow"
  re-requests and Android offers the upgrade to precise). Without a fresh fix it uses the
  system's last known location only if it is at most 2 minutes old
  (`LocationSource.pinLocation`); centering accepts any age.
  Navigation runs only from the top back-stack entry (`currentBackStackEntry`): screens
  stay tappable while animating out, and a double tap would otherwise pop the start
  destination (blank app) or stack two editors for one spot (the stale one overwrites
  newer text). Not a RESUMED check: entries become RESUMED only after the enter animation,
  which dropped taps right after opening a screen.
  Transitions: forward is a 150 ms fade, back is instant (also the predictive back
  gesture, which has its own pop transitions in `NavHost`). On pop, Navigation Compose
  draws the leaving screen above the one returned to while it animates out, and its
  Scaffold swallows all taps; the default 700 ms pop fade made buttons dead after "back".
- `ui/spot/SpotEditorViewModel.kt`: autosave (description debounced 500 ms, other fields
  at once, `flush()` on leaving). Saves run in `AppContainer.appScope` so they survive the
  screen; a mutex plus reading state under it keeps the newest value and blocks writes
  after delete.
- `ui/theme/`: `AccentPalette.kt` is plain Kotlin (accents, `BaseColors.DARK`,
  `contrastRatio`, key resolution incl. "system"); `Theme.kt` builds the M3 scheme
  (`fixedScheme` sets every role standard components read, so nothing is Material purple)
  and provides `LocalShotPinColors` (accentText, extra text grays). A light mode later adds
  `BaseColors.LIGHT` and light accent values. Selection handles are provided inside
  `MaterialTheme` (it overrides them otherwise); the cursor color is passed per text field.
- `data/settings/AppSettings.kt`: SharedPreferences file `settings` (in the backup rules),
  key `ui.accent`, read synchronously at start, exposed as StateFlow to `MainActivity`.
- `ui/filter/CategoryFilter.kt`: session-wide filter (`AppContainer.categoryFilter`) used
  by list and map; `UNCATEGORIZED` = -1 is the key for spots without category;
  `effective()` drops deleted categories so a filter cannot get stuck hiding everything.
- `ui/categories/`: category management. `SpotRepository.moveCategory` renumbers all
  sort orders in one transaction. The screen's category list is null until loaded so a
  dialog restored after process death is not closed as "deleted".
- `export/`: `SpotExporter` (KML/CSV text, locale-independent numbers, XML escaping),
  `DocumentIo` (reads/writes SAF URIs; "wt" with "w" fallback; returns false/null instead
  of throwing provider errors). Export, backup and restore run in `appScope` from
  `SpotListViewModel`; `AppContainer.backupProgress` (non-null while running) blocks
  parallel backup/restore. A backup that fails after its document was opened deletes it
  (`DocumentIo.write(deleteOnFailure)`); a failed open leaves an existing file alone.
- `service/BackupService.kt`: foreground service (type `dataSync`) started for each
  backup/restore. Without it Android freezes or kills the cached process once the user
  leaves the app, leaving a truncated ZIP. The work stays in `appScope`; the service only
  shows `backupProgress` as a notification (photos done/total) and stops when it turns
  null. It calls `startForeground` before checking that state, so a job that finished
  before the service started cannot cause the "did not call startForeground" crash.
  POST_NOTIFICATIONS is requested on Android 13+ before the backup/restore file dialog;
  without it the service still runs, only the notification is hidden.
- `data/backup/BackupManager.kt`: backup format v1 (`backup.json` must be the first ZIP
  entry, then `photos/<name>`; photos stored uncompressed). Spot `notes` is optional and
  read with a default, `address` may be missing or null (then it is looked up),
  `accuracyMeters` and `headingDegrees` may be missing or null: the
  version stays 1, so older app versions still restore new backups (without both). Restore streams the ZIP:
  merges records in one transaction, then writes photos via `.part` + rename. Photo
  names from the ZIP must match `SAFE_NAME` (no paths). A `ZipException` after the
  manifest becomes an `IOException` ("Restore failed", records already merged), before
  it means "not a backup".
- `data/PhotoStore.kt`: photo files in `files/photos/` (UUID names), camera targets via
  `FileProvider` (`${applicationId}.fileprovider`, `res/xml/file_paths.xml`), import from
  picker URIs. `SpotRepository.deleteSpot` lists and deletes in one Room transaction and
  removes the files afterwards; a photo added for a deleted spot fails the foreign key and
  its file is removed. Imports, camera results and deletes run in `appScope`.
- Images are loaded with Coil 3 (`File` model; handles EXIF rotation and downsampling).
- `voice/SpeechInput.kt`: `SpeechRecognizer`, `de-DE`, `EXTRA_PREFER_OFFLINE`. Needs
  `RECORD_AUDIO` (asked at first use) and the `<queries>` entry for `RecognitionService`
  in the manifest (Android 11+ package visibility).
- Backup rules: `res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml`.

## Tests
Last updated in 0.1.42: 147 unit tests (9 `AccentPaletteTest`, 5 `AppSettingsTest`, 46 `MapViewModelTest`, 3 `CompassTest`,
3 `MapsLinksTest`, 3 `MarkerColorsTest`, 4 `MapTitlesTest`,
4 `ShotPinDatabaseTest`, 5 `PhotoRepositoryTest`, 4 `CategoryRepositoryTest`,
14 `BackupManagerTest`, 4 `CategoryFilterTest`, 7 `SpotExporterTest`,
7 `DescriptionTextTest`, 12 `SpotEditorViewModelTest`, 4 `QuickPinViewModelTest`, 3 `MigrationTest`, 4 `SpotListViewModelTest`, 5 `AddressResolverTest`, 1 `BlockingCallOnceTest`),
all green.
`SpotEditorViewModelTest` waits for Room by polling in real time, never by suspending:
a suspended test lets `runTest` jump virtual time and run the debounced save, which would
hide a broken `flush()`.

## Version history
- 0.1.42: own label card (category dot, title, address or save time, chevron).
- 0.1.41: viewing cone in the pin's color instead of the arrow, from zoom 16 on.
- 0.1.40: own north button (map rotated only); the system compass is off.
- 0.1.39: review fixes: "Pin" before any chosen place saves a fix; a chosen place cancels
  pending centering (the location provider no longer swallows the cancel); camera
  animations add up again; distance label kept on pill taps; tilt off; one shared arrow
  bitmap.
- 0.1.38: GPS accuracy and viewing direction per spot (database schema 4): weak-GPS hint,
  editor display, direction picker and compass measuring, arrow on the map, backup, CSV.
- 0.1.37: "My location" shows whether the map follows; distance label under the crosshair.
- 0.1.36: "Stop following" button removed again; following from 2 m, gliding over 1 s.
- 0.1.35: "Stop following" button next to "My location".
- 0.1.34: the map follows the user until they pan; one "Pin" button; red crosshair.
- 0.1.33: zoom gestures no longer switch between "Pin here" and "Pin point".
- 0.1.32: crosshair always visible in fixed magenta; "Pin point" as soon as the own dot is
  outside it.
- 0.1.31: sandbox builds use Google's Maven Central mirror.
- 0.1.30: crosshair pick mode replaces the long-press ring.
- 0.1.29: at most one hung address lookup on Android 10 to 12.
- 0.1.28: address lookup retried whenever the app is opened and hardened against
  unexpected errors; "Add description" no longer closes an open camera.
- 0.1.27: compact filter chips, save time in pills of undescribed spots, results shown
  in the current screen's snackbar host, quick window closes again after a cancelled
  unlock.
- 0.1.26: address per spot (database schema 3), in editor, list, sharing, export, backup.
- 0.1.25: round mic button in the accent color (tinted, filled while listening).
- 0.1.24: swipe between a spot's photos in the full-screen view.
- 0.1.23: spot titles under the pins from zoom level 15.
- 0.1.22: select several spots in the list (long press) and delete them together.
- 0.1.21: category filter chips in two rows.
- 0.1.20: launcher and shortcut icons in Neon coral 2.
- 0.1.19: "All" filter chip fixed at the start of the chip row (map and list).
- 0.1.18: app start and "My location" use zoom level 19.
- 0.1.17: app start and "My location" zoom in as far as the map allows.
- 0.1.16: notes field beside the description (database schema 2), in sharing, export
  and backup.
- 0.1.15: quick access "Pin spot here": app shortcut and Quick Settings tile open a small
  window that saves at the current position.
- 0.1.14: backup and restore run under a foreground service with a progress
  notification; a failed backup deletes its partial file.
- 0.1.13: review fixes: "Pin here" needs precise location and the location switch, photo
  viewer survives rotation, snackbars no longer delay navigation, camera double tap,
  failed imports reported app-wide, photos in Android 10/11 device transfer.
- 0.1.12: Gradle configuration cache enabled.
- 0.1.11: back switches screens instantly, forward fades in 150 ms; buttons work at
  once after going back.
- 0.1.10: app version shown in Settings.
- 0.1.9: list and other screens react to the first tap right after opening.
- 0.1.8: pick a point by long press, zoom and map type buttons, map starts at last view,
  list tap shows the spot on the map, marker label opens the editor, dictation at cursor.
- 0.1.7: dark theme with 12 accent colors plus System, settings screen, coral icon, dark
  map style.
- 0.1.6: fixes from the overall review (lost navigation events, map re-centering, denied
  permissions, result messages after leaving the list, restore leftovers, README).
- 0.1.5: own backup (ZIP with photos) and restore with merge.
- 0.1.4: export of filtered spots as KML or CSV.
- 0.1.3: category management; category filter for list and map.
- 0.1.2: photos per spot (camera, photo picker, thumbnails, viewer, delete).
- 0.1.1: spot editor (text, dictation, category, delete, share, open in map app); marker
  tap, list tap and "pin here" open it.
- 0.1.0: project skeleton; map with location and "pin here", markers by category,
  spot list with sharing, Room data model, Auto Backup rules.
