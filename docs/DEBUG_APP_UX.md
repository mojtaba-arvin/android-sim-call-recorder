# Standalone Debug App — Minimal UX

## Product intent

The standalone debug build is a focused call-recorder test app, not a diagnostics dashboard. Its default experience should require almost no learning: open the app, enable Automatic recording, then return to the recordings list to play or delete a saved call.

## Primary screen

- One title: **Recordings**.
- One prominent **Automatic recording** switch.
- A short status: Off, Needs setup, On / waiting for a call, or Recording in progress.
- A newest-first list of local call recordings.
- Each row exposes only **Play** and **Delete**. Delete always requires confirmation.
- Empty state: “No recordings yet” with one short explanation.

## First-use and consent

- Android permissions are requested only after the user explicitly enables the switch.
- Show only the exact consent acknowledgement applicable to the selected capture mode. Shizuku and Speakerphone + MIC consent remain separate.
- The switch remains unavailable until required consent is acknowledged when a capture mode is ready.
- When no capture mode is ready, the switch may enter the existing permission/setup path; Diagnostics remains available through **More**.
- The app must never imply that monitoring being armed proves that call audio is being captured or that both participants are intelligible.

## Secondary tools

Diagnostics, Settings and Imported audio are intentionally removed from primary navigation. They remain available under **More** for support and troubleshooting. No search, date filter, sort toggle, capture-mode matrix, SIM badge, or account surface appears on the primary debug screen.

## Playback and deletion

- Only completed or verified recovered recordings can be opened for playback.
- Preserve the existing WAV digest verification gate; a failed verification disables playback.
- The minimal debug player shows the recording date, duration, Play/Pause, seek progress and Delete. It hides export and technical capture details.
- Delete is explicit and confirmed; active/finalizing sessions cannot be deleted from the list.

## Variant boundary

This UX applies only when BuildConfig.FLAVOR is standalone and BuildConfig.BUILD_TYPE is debug. Ghif and other build variants retain their existing navigation and functionality.

## Non-negotiable behavior

No changes to capture selection, Shizuku privilege checks, participant-consent requirements, foreground-service notification, app-private storage, process-death behavior, or physical-device compatibility claims. This is a presentation simplification only.
