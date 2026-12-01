# CareApp

A small Kotlin Multiplatform care-notes app (Android) built using latest methodologies. offline-first,
tested, logged, and explainable. A nurse sees care notes, adds new ones, and deletes them.
Everything works without internet and syncs automatically when the connection returns.

## What it does

- Loads notes from a public fake API (JSONPlaceholder). If that fails, it shows placeholder notes.
- Add and delete notes. Every change is saved on the device first and uploaded later.
- Each note shows "Synced", "Waiting to sync", or "Rejected by server".
- Retries automatically every 10 seconds. A snackBar says when notes were synced.

## Architecture

```
Compose UI  ->  NotesViewModel (StateFlow / SharedFlow)  ->  NotesRepository  ->  Room database  ->  NotesApi (Ktor client)
```

- The UI only reads from the local database, so offline is the normal path, not a special case.
- Writes go to Room first (outbox pattern), then the repository uploads them.
- Network and logging details hide behind small interfaces or factory functions.

| Module            | Purpose                                                                          |
|-------------------|----------------------------------------------------------------------------------|
| `:app:shared`     | UI, ViewModel, Room, API client, repository (Kotlin Multiplatform, `commonMain`) |
| `:app:androidApp` | Thin Android launcher                                                            |
| `:server`         | My own small Ktor backend (kept from an earlier iteration, not used by the app)  |
| `:core`           | Models shared with `:server`                                                     |

Android-specific code (Room builder, OkHttp engine, Logcat logger) lives in `androidMain`.

## Tech

Kotlin 2.4, Compose Multiplatform, Room 3 (bundled SQLite), Ktor client (OkHttp engine),
kotlinx.serialization, coroutines and Flow. Versions are in `gradle/libs.versions.toml`.

## Run it

1. Open the project in Android Studio (JDK 17 or 21).
2. Run the `androidApp` configuration on an emulator or phone.
3. Try offline mode: switch on airplane mode, add and delete notes, switch it off, and watch
   the status change within about 10 seconds.

## Tests

```
.\gradlew :app:shared:testAndroidHostTest
```

The repository is tested against a fake DAO and a Ktor `MockEngine`: offline-then-sync, no duplicate
uploads, rejected notes not blocking the queue, deletes not coming back after a refresh, and note
text never appearing in logs.

## Decisions and trade-offs

- **Local-first.** The UI never waits for the network and a note is never lost.
- **Room 3 over SQLDelight.** Official support for Kotlin Multiplatform, and I could confirm it
  works with my toolchain.
- **Ktor over Retrofit.** The networking code lives in `commonMain`; Retrofit is JVM-only.
- **Client-generated UUIDs.** A retry can never be mistaken for a different note.
- **Tombstones for deletes.** A note the server knows stays hidden until the server confirms delete.
- **Permanent vs temporary errors.** 4xx (except 408/429) marks a note as failed so it cannot
  block the queue. Offline, timeouts, and 5xx are retried.
- **Plain Compose state, no navigation library.** Two screens do not need one.
- **No DI framework.** A factory function is enough at this size.
- **Logging.** An `AppLogger` interface in common code, a Logcat implementation on Android.
  Note text is never logged because care notes are health data.

## Known limitations

- Only an Android target. I develop on Windows, so iOS is not built.
- Sync is a 10-second loop. Production would use WorkManager with a network constraint.
- The fake API does not store data or deduplicate; a real backend would use the note id.
- No Room migrations yet (the demo re-installs the app); no authentication or encryption at rest.
- Deleting a note while its upload is in flight can still leave it on the server.

## Next steps

WorkManager sync, Room migrations, encryption at rest, proper navigation, iOS target, a real backend.