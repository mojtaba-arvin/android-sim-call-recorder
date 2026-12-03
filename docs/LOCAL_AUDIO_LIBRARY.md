# Local imported-audio library

The application provides a separate **Imported audio** library for audio files selected
explicitly by the user. It is independent of cellular call capture.

## Supported import format

The first import implementation accepts canonical RIFF/WAVE PCM files only:

- Signed 16-bit little-endian PCM.
- Mono or stereo.
- 8 kHz through 192 kHz.
- Canonical 44-byte RIFF/WAVE header (RIFF, WAVE, 16-byte fmt, then data).
- Non-empty, frame-aligned payload.
- Maximum file size 512 MiB and maximum duration four hours.

Compressed WAV, floating-point WAV, extended/extra RIFF chunks, truncated payloads and
unsupported sample formats are rejected. The picker may show other audio MIME types; the
content is validated before it can appear in the library.

## Storage and recovery

1. The user chooses a document through Android Storage Access Framework.
2. The app copies the stream into a temporary file under app-private files/imported-audio.
3. SHA-256 is calculated while copying; the copied file is independently re-hashed.
4. The WAV header and payload lengths are validated before the file is atomically renamed.
5. An AtomicFile metadata index is committed only after the final file is in place.

On library load, recovery removes abandoned .part files and unreferenced final files, restores
AtomicFile metadata backups, and hides entries whose file, WAV structure, byte count or SHA-256
no longer matches the committed metadata. Recovery is idempotent. If the metadata index exists
but cannot be parsed or has an unsupported schema, the library fails closed and leaves private
WAV files untouched rather than treating corruption as an empty index and deleting user audio.

Repeated selections are independent imports: duplicate display names and identical audio content
are allowed as separate items with distinct opaque IDs. Imports never overwrite or silently
deduplicate an existing item.

If a process stops after a UUID-named final WAV is promoted but before the first metadata index
commit, reconciliation validates the orphan and reconstructs a minimal entry named
`Recovered import <id-prefix>.wav`; the original document display name is unavailable because
it was never committed. Known files that fail a committed digest check are hidden and retained as
invalid tombstones for diagnosis, not reclassified as new imports.

Imported items remain app-private and playable offline after the source document provider or
URI is unavailable. The app does not retain URI grants and does not request broad storage
permissions.

## Provenance and privacy

Imported media is stored in a separate app-owned model and metadata index with the explicit USER_SELECTED_DOCUMENT origin discriminator. It is never inserted
into the cellular call-record table and is never labelled as a call recording. The import path
does not invent call state, SIM slot, phone number, capture mode, participant consent or
two-sided capture evidence.

No account, cloud service, Ghif integration or network connection is used. Importing an audio
file does not prove that the audio originated from a call or that any call participant consented
to its recording.
