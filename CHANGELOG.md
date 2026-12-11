# Changelog

Skynet is a personal fork of [Visor](https://github.com/macedonga/visor) (AGPL-3.0) for Ray-Ban Meta Gen 1 glasses.
Versions are numbered `X.Y.Z` ([Semantic Versioning](https://semver.org)): a release with new features raises Y
(1.1.0), one with only fixes raises Z (1.0.1). The `1.0.0-beta.N` sections below were the test builds before 1.0.0.
A tag `vX.Y.Z` on `main` is the only way an APK is built, only after the tests pass, and only if it is newer than
every earlier release (rules and tests: `.github/scripts/version.sh`). Each version's section below becomes its
GitHub release notes.

## [Unreleased]

## [1.0.0] - 2026-12-11

The first numbered release. Skynet is Visor v3.5.1 for Ray-Ban Meta Gen 1, made to understand and answer in
Bulgarian and English, with its own name, icon and releases. It has everything from the 1.0.0 test builds below:
photo questions that work on Gen 1 and leave no photo behind, ElevenLabs voices picked by name, and what is listed
here. From this release on, Skynet's own update check finds new versions; it skipped the test builds.

### Added
- Bulgarian and English with nothing to switch. With the cloud voice on ElevenLabs, Skynet hears each question itself
  with ElevenLabs speech-to-text, recognises whether it was Bulgarian or English, and answers in that language. An
  English question keeps the glasses' own understanding (messages, music, calls); a Bulgarian one goes to the model
  in Bulgarian. Follow-ups, and questions the glasses leave to the phone, are heard the same way. Anything taken for
  another language is transcribed again as Bulgarian (Cyrillic) or English. The key needs Speech to Text access.
  It is on by default and can be turned off with "Hear Bulgarian and English", under the voice in Settings → Meta AI.
- If speech-to-text fails or takes over 4 s, the glasses' own words are used, and the event log says why. Each heard
  question is logged with its language and how long it took ("Skynet: heard … in bg, 900 ms").
- Bulgarian questions about what you see ("какво виждам", "прочети това", "опиши") take a photo, like English ones.
- With no model set up, or when the model fails, the spoken notice is in Bulgarian for a Bulgarian question.

### Changed
- The release's provenance stamp is tried again after a minute when it fails, so an outage of Sigstore's public log
  no longer stops a release (it stopped 1.0.0-beta.3).

## [1.0.0-beta.4] - 2026-12-11

### Changed
- The cloud voice picker lists voices by name, with what each speaks and sounds like ("Bulgarian · female ·
  premade"). Voices that speak Bulgarian come first, and the list can be searched by name, accent or gender. The
  voice row in the settings shows the name too, and backups keep it.
- ElevenLabs voices come from its current voice list (v2), page by page, so voices added from the Voice Library show
  up as well. The old list is deprecated and stops at 500 voices.
- "Try this voice" says the sample in English and then in Bulgarian.

### Fixed
- ElevenLabs has no default voice, so "The service's default" is no longer offered for it. Picking it made every
  answer fail over to the phone's voice with "no ElevenLabs voice id is set".

## [1.0.0-beta.3] - 2026-12-11

Tagged but never released: its release step failed during an outage of Sigstore's public log. Everything in it
ships in 1.0.0-beta.4.

### Fixed
- "What am I looking at?" got no photo on Gen 1: the glasses ignore the phone's shutter unless Meta's Robusta switch
  is on, and Skynet turned it on only for Developer mode, voice photos and camera apps. It now stays on while
  "Use the camera" is on. The first time, Skynet reads the glasses' settings once (a minute or two after they
  connect) and then turns the switch on; the event log shows "letting the glasses take photos for the phone".
- Until the switch is on, a question about what you see no longer waits 5 s for a photo that cannot come: the answer
  says the glasses are still being set up and to ask again in a minute. If the glasses cannot read out their
  settings or have no such switch, the event log says so.
- The event log gave the shutter's full wait ("no photo by the shutter in 7 s") even when it stopped sooner; it now
  shows the real time.

## [1.0.0-beta.2] - 2026-12-11

First published test build for the glasses: everything listed under 1.0.0-beta.1, plus the fix below.

### Fixed
- The release step read the wrong word from apksigner's output ("certificate SHA-256 digest" instead of the
  digest) and stopped 1.0.0-beta.1, although the APK was correctly signed with the Skynet key. The check now
  takes the digest itself, requires every signer (v1, v2, v3) to be the Skynet key, and has its own self-tests
  (`.github/scripts/cert.sh`), run on every push.

### Changed
- `SKYNET_CERT_SHA256` is now required for a release.

## [1.0.0-beta.1] - 2026-12-11

Tagged but never released: its release step stopped (see 1.0.0-beta.2). Based on Visor v3.5.1.

### Added
- Skynet's own app identity (`com.skynet.glasses`, named Skynet), so it installs beside Visor and never over it.
- Skynet's icon: a red targeting reticle around a glowing eye, for the launcher (every mask shape), themed
  icons and the status bar. The mark stays inside the middle 46 dp of the 108 dp grid, so no launcher crops it.
- ElevenLabs as the cloud voice: set the speech address to `https://api.elevenlabs.io/v1`. Answers come back as
  24 kHz audio with the answer's language; the settings list ElevenLabs' Bulgarian-capable models and your voices.
- Unit tests for Skynet's photo and speech rules (`:core:skynet`), run by GitHub Actions before every build.
- One GitHub Actions workflow: tests and a full build on every push; on a version tag, a signed release APK with
  its SHA-256, published only if the tests passed, the tag is on `main`, is newer than the last release and has a
  section in this changelog.
- Update checks look at Skynet's own releases, never Visor's.

### Fixed
- "What am I looking at?" got no photo on Ray-Ban Meta Gen 1: the glasses ignore the photo request (ev73). Skynet
  now waits 2.5 s for it, then takes the photo with the shutter, as "take a photo" does, and sends its preview
  JPEG to the model over Bluetooth (no Wi-Fi). Once the request went unanswered, later questions go straight to
  the shutter. One photo per question. That photo is only for the answer: once its preview is in, it is deleted
  from the glasses (whatever "keep on glasses" says) and kept out of every import, so nothing lands in the gallery.
  The conversation history on the phone keeps it with the question.
- Bulgarian answers were read by the phone's Russian voice, and answers to questions the glasses heard were always
  read in the glasses' language. Skynet speaks Bulgarian and English only: an answer whose letters are mostly
  Cyrillic is spoken in Bulgarian, otherwise in English, whoever heard the question.

### Removed
- Visor's Build and Release workflows, replaced by Skynet's.
