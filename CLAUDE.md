# CLAUDE.md — ShotPin

Project-specific working rules for Claude. The general rules come from the
project instruction in Claude; this file only adds what is specific to this
repo. Technical state (environment, commands, versions, test counts,
interfaces) lives in the state file, not here. Keep this file short: it is
read in full at every session start.

## State file
- State file: `docs/STATUS.md`. Read it first.
- Other docs: `docs/SPEC.md` (behaviour and MVP scope, with done/open markers),
  `README.md` (owner docs: building in Android Studio, Maps key setup).

## Session start
- Run the sandbox setup from the state file, then build, lint and unit tests once
  and compare with the test counts there; report deviations before changing anything.

## Project rules
- Map SDKs are used only behind `map/MapRenderer`; screens and data never import a
  map SDK.
- Never commit a Maps API key or `local.properties`; the build must keep working
  with an empty key.
- Photos stay out of the database (file names only); data that would be lost on
  reinstall must be covered by Auto Backup or the app's own backup export.
- Map, GPS, voice input and camera cannot run in the sandbox: implement, build and
  unit-test the logic, then mark them "not tested" for the owner's device test.

## Model choice
- Reviews: every delivery package is reviewed before its commit by a review agent on
  Opus (owner's standing request); a second agent checks its findings against the code
  to drop false alarms. Report the outcome in the delivery summary.

## Delivery additions
- Fixed closing line of every delivery message to the owner:
  "git pull, then Gradle sync in Android Studio".
