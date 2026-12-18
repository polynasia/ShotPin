# ShotPin — Specification

ShotPin saves photo spots fast: open the app, tap once, the spot is stored at the
current position. Details (description, category, photos) can be added right away
or later.

Status markers: **[done]** implemented, **[open]** planned for the MVP.

## Map
- [done] Starts at the last viewed area and then glides to the current location at zoom
  level 19 (once per app start). First start: last known device position, else an overview of Germany.
  Location permission is requested on first start.
- [done] A crosshair (fixed red) always marks the map center, and one button "Pin" saves a
  spot at once, then opens it for details; going back right away keeps it as it is.
- [done] Following: after the start centering and "My location" the map keeps the user's
  position under the crosshair, gliding over about a second (it moves only for changes
  over 2 m, so GPS jitter does not make it twitch). "Pin" saves a fresh fix unless the user
  picked a place; that needs precise location and the system location switch on, otherwise
  a hint offers "Allow" or "Turn on" and nothing is saved. Picking a place: panning, a long
  press (glides the map to the pressed point, same zoom), tapping a marker (its label would
  slide away) or a jump from the list. It ends following (and a centering still waiting for
  its fix), and "Pin" then saves the map center (no location permission needed). Right
  after the start, before the first fix, nothing is picked yet, so "Pin" waits for a fix
  instead of saving the old view. Zoom gestures (pinch, double tap) keep following and put
  the map back on the user; tilting is off, the map is always seen from straight above.
  Start and end of following (except the first start) give a short vibration. Without
  location permission the map never follows. "My location" shows a filled icon while
  following and an empty one otherwise. When "Pin" would save the center, a small label
  under the crosshair gives the distance from the user's position ("140 m", "1.2 km"); it
  hides while the map moves and when no position is known.
- [done] North button: shown on top of the map buttons only while the map is rotated (on
  top, so the other buttons do not move when it comes and goes); its
  needle turns with the map (red tip to north). A tap turns the map back to north up,
  keeping center, zoom and following. The system compass is off (its place is under the
  filter chips).
- [done] "My location" re-centers the map at zoom level 19; zoom +/- buttons; layer button cycles road map
  (dark style), satellite, satellite with labels (remembered).
- [done] Markers for all spots, colored by category (uncategorized: red). A tap shows the
  label: a card in the app's look with a dot in the category color, the title (first line
  of the description, or the save time for undescribed spots), below it the address (or
  the save time), and a chevron; tapping the label opens the spot.
- [done] From zoom level 15 on, each pin shows its title (first line of the description,
  shortened after 24 characters; for a spot without description its save time, e.g.
  "2026-12-18 07:40") in a small pill below it; tapping the pill acts like
  tapping the pin. Titles of spots very close together can overlap.
- [done] Without a Maps API key the app still runs; the map stays empty and a hint is shown.
- The map is used only through `MapRenderer`; Google Maps is the first implementation,
  further providers can be added without touching screens or data.

## Quick access
- [done] "Pin spot here" as an app shortcut (long press on the app icon, can be placed on
  the home screen) and as a Quick Settings tile (also on the lock screen).
- [done] Opens a small window instead of the map: "Saving spot here…" (cannot be closed
  meanwhile, at most about 10 seconds), then "Spot saved" with "Add description" (opens the
  editor) and "Done"; closes by itself after 5 seconds. On the lock screen, actions that
  leave the window ask to unlock first. Same rules as "Pin" while following (precise location,
  location switch on, no stale position); on failure the window says why and offers
  "Allow", "Turn on" or "Try again".

## Spot
- [done] Fields: position, description, notes, address, category (optional),
  GPS accuracy and viewing direction (optional), created/updated time.
  The first line of the description is the spot's title (map label, list); notes are
  free text that is not shown there.
- [done] Address: looked up once from the position (Android geocoder, needs network)
  and stored, short form "Street 1, 12345 Town". A spot saved offline gets it when the
  device is online again or the app is opened again. Shown above the photos in the editor (selectable)
  and as a line in the list.
- [done] GPS accuracy: stored for spots pinned at a fix and shown in the editor
  ("GPS accuracy ±8 m"). From ±25 m on, a hint "Weak GPS (±30 m)" follows the pin (once, in
  the editor it opens; in the quick access window under "Spot saved").
- [done] Viewing direction (degrees from true north): measured by the compass when pinning
  at a fix (held upright: where the back camera looks; flat: where the phone's top points).
  In the editor: shown as "NE, 47°", set by one of the eight compass points or "None" (a
  measured value stays until one is picked), or "Measure direction" (with a compass) takes
  where the phone points now. On the map a translucent viewing cone (about 50° wide) in
  the pin's color shows it from zoom 16 on; it turns with the map.
- [done] Edit screen: description and notes, each by text or by voice with its own mic
  (a round button in the accent color: tinted at rest, filled with a stop symbol and the
  field outlined while listening; Android `SpeechRecognizer`, German, on-device if the
  device supports it; dictated text goes into that field at the cursor, or at the end
  when the field is not focused; the cursor ends after it); category;
  delete with confirmation. Changes save automatically (text after a short typing
  pause, everything else at once; leaving the screen saves pending text).
- [done] Photos per spot: take with the camera or pick several from the gallery (photo
  picker). Files are copied to app-specific storage (`files/photos/`); the database stores
  only file names. Thumbnails in the editor, tap for full screen with delete;
  with several photos, swipe left and right between them ("2 / 5" at the top; deleting
  shows the next one, or the previous one at the end; deleting the only photo closes the
  view). Deleting a spot deletes its photo files.

## Categories
- [done] Default set on first start: Landscape, Macro, Urban, Wildlife, Other.
- [done] Add, rename, recolor (palette), reorder, delete (screen reached from the list).
  Names must be unique (case-insensitive). Deleting a category keeps its spots as
  uncategorized.

## List
- [done] All spots, newest first, with description, category and age.
- [done] Tap shows the spot on the map (zoomed in, label open). The pencil icon opens the
  spot.
- [done] Long press starts selecting: checkboxes appear on the left, a tap ticks or
  unticks, the top bar shows the count with "Select all" (everything the filter shows)
  and Delete (with confirmation; photos are deleted too). X, Back or unticking the last
  one ends it. Spots hidden by the filter drop out of the selection and are never deleted.
- [done] Filter by category: chips for each category plus "Uncategorized", several at
  once; no selection shows all. An "All" chip stays fixed at the start while the category
  chips beside it sit in two rows (first half on top) that scroll sideways together.
  Compact: chips 28 dp high without extra touch area, 4 dp between the rows. The
  same filter applies to the map and stays for the app session.

## Sharing and export
- [done] Share a single spot as description, notes (after a blank line), address and
  Google Maps link (list row, editor).
- [done] Open a single spot via `geo:` intent in a map app (editor).
- [done] Export the spots the current filter shows (list menu), saved through the system
  file dialog (e.g. to Google Drive):
  - KML: one folder and one icon color per category, name = first line of the description
    (or creation time), description with the notes after a blank line, address, time
    stamp. For Google My Maps (Import into a layer) and Google Earth.
  - CSV (UTF-8, comma): Name, Description, Notes, Address, Category, Latitude, Longitude,
    Created, Direction ("NE 47"), Accuracy (m). In
    My Maps, import into a layer and use "Style by: Category" for category colors; also
    for Google Sheets. German Excel needs Data > From Text/CSV (it expects semicolons).
  - My Maps imports at most 2,000 rows per file.

## Data safety
- [done] Android Auto Backup covers the database only (photos would exceed the 25 MB
  quota). Device-to-device transfer also includes photos.
- [done] Own backup (list menu): ZIP with `backup.json` (categories, spots, photo names)
  and all photos, saved through the system file dialog. Restore merges into the current
  data: categories by name, spots with the same creation time and position count as
  present, photos already there are skipped, missing photo files of present spots are
  written (the state after a cloud Auto Backup restore). Restoring twice changes nothing;
  an interrupted restore is completed by running it again.
- [done] Backup and restore keep running when the user leaves the app (foreground service
  with a progress notification); a failed backup leaves no partial file behind.

## Appearance
- [done] Dark only. Fixed base colors (background #121417, surfaces #1C1F24, cards
  #2A2F36, lines #3A414C, text #ECEEF1 / #C3C8CF / #9AA1AB / #8B939E, error #E88A80);
  dialogs and menus use #1C1F24.
- [done] Accent color in Settings (gear on the map): 12 colors in a 3 x 4 grid, one color
  family per row, taken over from ReelSeek; default Tropical teal; unknown keys fall back
  to it. Plus "System (wallpaper)" on Android 12+ (Material You colors, still dark).
  Applies at once; stored as `ui.accent` and included in Auto Backup.
- [done] Settings show the app version ("Version <name> (<code>)") at the bottom.
- [done] Launcher icon and splash: Neon coral 2 background with a white pin and a Neon
  coral 2 ring; the "Pin spot here" shortcut icon is Neon coral 2 on dark. Text cursor
  and selection handles stay Tropical teal whatever accent is chosen.
- [done] Dark map style.
- [open] Light mode (and a light map style): needs a light set of base colors and light
  variants of the 12 accents (all fail 4.5:1 as text on white).

## Later (not in the MVP)
- More map providers (e.g. MapLibre / OpenStreetMap).
- Offline maps.
