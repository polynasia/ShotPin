# ShotPin — Specification

ShotPin saves photo spots fast: open the app, tap once, the spot is stored at the
current position. Details (description, category, photos) can be added right away
or later.

Status markers: **[done]** implemented, **[open]** planned for the MVP.

## Map
- [done] Opens on the current location (location permission requested on first start).
- [done] "Pin here" saves a spot at the current position immediately; no dialog blocks it.
- [done] "My location" re-centers the map.
- [done] Markers for all spots, colored by category (uncategorized: red).
- [open] Tapping a marker opens the spot.
- [done] Without a Maps API key the app still runs; the map stays empty and a hint is shown.
- The map is used only through `MapRenderer`; Google Maps is the first implementation,
  further providers can be added without touching screens or data.

## Spot
- [done] Fields: position, description, category (optional), created/updated time.
- [open] Edit screen: description by text or by voice (Android `SpeechRecognizer`,
  German, offline if the device supports it); category; delete.
- [open] Photos per spot: take with the camera or pick from the gallery. Files are copied
  to app-specific storage (`files/photos/`); the database stores only file names.
  Deleting a spot deletes its photo files.

## Categories
- [done] Default set on first start: Landscape, Macro, Urban, Wildlife, Other.
- [open] Add, rename, recolor, reorder, delete. Deleting a category keeps its spots
  as uncategorized.

## List
- [done] All spots, newest first, with description, category and age.
- [open] Filter by category; tap opens the spot.

## Sharing and export
- [done] Share a single spot as a Google Maps link (list row).
- [open] Open a single spot via `geo:` intent in another map app.
- [open] Export all (or filtered) spots as KML with one folder per category, for import
  into Google My Maps (layers = categories). CSV as a simpler alternative.

## Data safety
- [done] Android Auto Backup covers the database only (photos would exceed the 25 MB
  quota). Device-to-device transfer also includes photos.
- [open] Own backup export: ZIP with database contents (JSON) and photos, written via
  the system file picker; the app can re-import it (merge, no duplicates of identical spots).

## Later (not in the MVP)
- App shortcut and Quick Settings tile for "pin here" without opening the map.
- More map providers (e.g. MapLibre / OpenStreetMap).
- Offline maps.
