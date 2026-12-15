# Changelog

Skynet is a personal fork of [Visor](https://github.com/macedonga/visor) (AGPL-3.0) for Ray-Ban Meta Gen 1 glasses.
Versions are numbered `X.Y.Z` ([Semantic Versioning](https://semver.org)): a release with new features raises Y
(1.1.0), one with only fixes raises Z (1.0.1). The `1.0.0-beta.N` sections below were the test builds before 1.0.0.
A version reaches `main` with its dated section below, and GitHub then tests it, tags it `vX.Y.Z` and builds the APK,
only after the tests pass and only if it is newer than every earlier release (rules and tests:
`.github/scripts/version.sh`). Each version's section below becomes its GitHub release notes.

## [Unreleased]

## [1.10.2] - 2026-12-15

### Fixed
- A meeting recording now ends by itself. It had no limit: one that was started and not stopped ran on until the
  glasses were flat, because recording on the glasses' microphones holds them as a Bluetooth headset in a call,
  and that uses their battery as a call does. A recording now stops after 2 hours, when the glasses are folded,
  and when the glasses have been gone as a headset for half a minute (off, flat or out of range; before, the
  phone then stayed in call audio for good, waiting for them). What was recorded until then is transcribed as
  usual, and the Meetings page says when a recording ends. Not yet tried on the glasses.
- The event log survives a night. Glasses that do not answer are tried again every few minutes, six lines a try,
  and the log holds a fixed number of lines: the log of 15 December held 166 tries from 3 o'clock on and nothing of
  the evening before, which was what it was needed for. The first failed tries are still listed; after that one
  line counts them, with the time of the first and the last. The log also holds 4000 lines instead of 1000.
- The event log follows the glasses' charge: a line each time it has moved 5 points, with how fast ("Battery: 87%,
  down 8 points in 1 h 20 min (6 an hour)"), and after time away what that time cost. Before, the charge was
  written only when the glasses connected or a charger changed, which says nothing of where a battery went.

## [1.10.1] - 2026-12-14

### Fixed
- An answer played over Bluetooth is no longer said over a later question. When the glasses close a question
  without answering it (most Bulgarian ones, and a "think harder" one that took too long), Skynet answers it over
  the phone's media audio some seconds later; if you had asked something else with "Hey Meta" by then, the old
  answer was spoken on top of the new one. It now stays in the app instead. A wake word the glasses then close as
  a false one does not count: the answer waits for their verdict, about five seconds, and is spoken after it. The
  listening the glasses open by themselves after an answer, and a message they read out, do not count either.
  Found in the log of 14 December; not yet tried on the glasses.

## [1.10.0] - 2026-12-14

### Added
- Messages in chat apps by voice: "send a message to Ivan on Viber: I am running late". It goes out at once, with
  the phone locked, to anyone who has written to you in that app since Skynet last started (up to three days
  back), in WhatsApp, Viber, Messenger, Telegram, Signal and any other app whose notifications take a reply. Android
  lets no app send a new message for another one; what an app does give is the reply on its notification, and
  Skynet now keeps that reply after the notification is gone. It is kept in the phone's memory only, never saved,
  forgotten when notification access is interrupted, and dropped as soon as the app uses the same reply for
  another chat, so a message cannot go to someone else. An app does not confirm a message sent this way, so the
  answer says it was passed to the app. Not yet tried on a phone: check the first ones arrive.
- For someone who has not written, the chat is opened on the phone for you to send: in WhatsApp with the words
  already typed in, in the other apps with the words on the clipboard to paste. Nothing is sent until you press
  Send, and a locked phone waits to be unlocked.
- Calls in Viber, Messenger, Telegram and Signal as well as WhatsApp: "call Maria on Viber". Each app puts its own
  entries on the people it knows in the phone's contacts, and Skynet opens the app's call entry, as tapping it in
  Contacts does; a free call is taken before a paid one (Viber Out). When an app offers no call for a contact, the
  event log lists the entries it does have. Not yet tried on a phone with each app.
- Contacts are found whether they are saved in Cyrillic or Latin letters: "Georgi Ivanov" finds "Георги Иванов",
  and a Bulgarian question finds a contact saved in Latin. A name that only sounds like a saved one ("George") is
  offered, never called or written to outright.
- A Bulgarian question, which is answered over Bluetooth, can now use the camera: when it is about what you see,
  the model takes one photo by the shutter, as it does for English questions.

### Fixed
- When the glasses take no photo for a question, the answer now says why where the glasses show it: the capture
  light not working or covered, the glasses too hot, storage full, or the battery low. When they refuse and say
  why in their own voice, the answer says to listen for that, and to restart the glasses if it keeps happening,
  which has cleared it before. The event log keeps the glasses' state at that moment.
- A question about a building or a place still gets what the map knows of the places around you when no photo
  came, instead of only an apology.

## [1.9.3] - 2026-12-14

### Fixed
- The phone no longer keeps a record of places unless you turn that on. Visor's "Note where photos were taken"
  had no switch of its own: it ran as soon as the app had the location permission, which maps ask for since
  1.9.0. From then on the phone's position was noted every time the glasses took a photo or video, the photo
  behind each question included. It now has its own switch, in Settings > Photos and import, off until you turn it
  on. While it is off nothing is noted, and the places noted so far are deleted when this version first runs. The
  list never left the phone.
- A question about where you are takes its position then, at the phone's best accuracy, in one request that ends
  with its answer. When the phone gives none within 8 seconds its own last known position is still used, up to 15
  minutes old, but the answer now says that it is not current and how old it is, for places around you and the
  way somewhere as well. The event log says which of the two answered.

## [1.9.2] - 2026-12-13

### Fixed
- Talk between you and other people is no longer answered. When the glasses woke by mistake and then dropped the
  turn themselves as a false wake word, Skynet still transcribed what the microphone caught and answered it on the
  glasses. Such a turn is now neither sent to speech-to-text nor answered nor kept. A turn the glasses drop for
  other reasons, as they do Bulgarian questions, is still heard, but when its words are plainly people talking to
  each other the model now stays silent and the turn is not kept in the diary.
- A question speech-to-text made no words of is no longer saved to Download/Skynet. That was only for checking the
  hearing in 1.2.1.

## [1.9.1] - 2026-12-13

### Fixed
- With a Google Maps key set, Claude refused every question ("Tool names must be unique"): the new way-on-foot
  tool had the same name as the phone's "directions", which opens the route in the map app. It is now called
  way_to, the second Google Maps hand-off is gone (directions already does it), and a tool name that comes twice is
  now sent only once, so this cannot stop the answers again.

## [1.9.0] - 2026-12-11

Maps: what is around you, which building you are looking at, the way somewhere, and walking guidance that looks
through the glasses at the turns.

### Added
- With your own Google Maps key (Settings, Meta AI, Google Maps key; the key needs Places API (New), Routes API and
  Street View Static API), ask what is around you, or where the nearest pharmacy is: each place comes with how far
  and which way it is, "ahead on the left" while you walk, compass points while you stand still.
- "What building is this?": the model compares the glasses' photo with the places within 80 m and with Street View
  from where you stand, facing north, east, south and west.
- "How do I get to the National Palace of Culture?" gives the walking distance, the time and the first steps.
- "Take me to ..." starts walking guidance on the glasses. Each turn is said as you come to it, about 40 m before.
  At each turn Skynet takes one photo and compares it with Street View of where the route goes, and speaks only
  when the view clearly does not fit, or to name a landmark at the turn. It says when you go the wrong way, finds a
  new route when you leave this one, and says when you arrive. "Stop the walk" ends it; it ends by itself after two
  hours.
- "Open it in Google Maps" puts the walking route in a notification on the phone; tapping it opens Google Maps.
- The phone's location is read when you ask, and followed only while a walk runs. With the phone in your pocket,
  guidance needs Location set to "Allow all the time" for Skynet in Android's settings.

## [1.8.0] - 2026-12-11

Smarter looking: a photo first, another when it is not clear, a short clip only when a photo cannot show it.

### Added
- When the photo that came with a question is too blurry or dark, or does not show what you asked about, the model
  now takes another one by itself, up to two more per question. If that still is not enough, it tells you in a few
  words how to help (come closer, hold still, more light) and to ask again.
- For something a photo cannot show, such as which way a car or bus is going, a light that blinks or a screen that
  changes, the model can watch for a few seconds: three photos one after another, sent as one picture from first to
  last. The glasses cannot send video to the phone quickly, so this is the short clip, and it is used only when
  needed.
- Another look or a clip takes longer than the glasses usually wait for an answer, so such an answer gets up to 45
  seconds from the question, as "think harder" does. Should the glasses give up meanwhile, it plays over Bluetooth
  instead of being lost.

## [1.7.0] - 2026-12-11

Conversations you steer: keep one going, close it, start clean, or go back to an earlier one.

### Added
- By voice: "нов разговор" or "new conversation" starts a clean one with that question; "спри разговора" or "close
  the conversation" closes it, so the next question starts clean, and the glasses stop listening; "продължи
  разговора" or "continue the last conversation" goes back to the one before, and "продължи разговора за пицата"
  ("continue the conversation about the pizza") to the one about that, in any word form. Skynet then gives the model
  that conversation's last exchanges and the next questions go on with it. If none matches, it names the latest ones
  so you can pick.
- In the app, "Continue this conversation" on an earlier conversation now carries the glasses on with it too, and
  the × on "Continuing" starts the next question clean on the glasses as well as in the app.

### Changed
- A new "Hey Meta" now continues the open conversation for as long as it stays open (Settings, Meta AI, A
  conversation stays open: 10 minutes by default), as a follow-up does, instead of only within 2 minutes of the last
  answer. "Thanks, that's all" still only stops the listening; the conversation stays open for your next question.

## [1.6.0] - 2026-12-11

A dictaphone for meetings: record with the glasses, then read the transcript and the notes on the phone.

### Added
- Meetings (Settings, next to Meta AI): Record a meeting records with the glasses' microphones, as a Bluetooth
  headset, never the camera. If no sound comes from the glasses within 8 s, the phone's microphone records instead,
  and the page and the notification say which one is in use; you can also choose the phone's from the start. The
  recording is kept on the phone as it goes, so a crash loses at most the last second.
- Nothing is transcribed while it records. When you stop, from the page, the notification or by voice, ElevenLabs
  speech-to-text writes the transcript with the voices told apart ("Speaker 1", "Говорител 1") and times, and your AI
  model then writes the notes in the meeting's language, Bulgarian or English: a title, a summary, the decisions, the
  action items and the open questions. Each meeting keeps its recording, transcript and notes; Share sends the text,
  Save to Downloads saves it and the recording in Download/Skynet, and the text of every finished meeting is saved
  there on its own. A meeting that failed, or was cut off when Skynet closed, can be tried again from where it
  stopped.
- By voice: "Hey Meta, record this meeting" starts recording a few seconds after the answer, "stop the recording"
  ends it, and "what did we decide in the meeting?" reads the latest notes. Whether the glasses still hear "Hey Meta"
  while their microphone is a headset is to be found out; Stop in the notification always works.

## [1.5.0] - 2026-12-11

Conversations in Bulgarian, without "Hey Meta" before every question.

### Added
- Skynet now hears every question itself also when the glasses run a phone language (Settings, Language and voice,
  Phone languages). The glasses then leave every question to the phone and keep the conversation open after each
  answer, as they do in English, so a Bulgarian follow-up needs no "Hey Meta". The phone's own recogniser only marks
  where a question ends; speech-to-text gives the words and whether they are Bulgarian or English, and the answer is
  spoken on the glasses in that language. Русский is the phone language that marks Bulgarian questions best.

## [1.4.0] - 2026-12-11

Ask Skynet to think longer on a harder question.

### Added
- Say "think harder", "think carefully", "take your time", "помисли добре", "помисли внимателно" or "не бързай" in a
  question, and Skynet gives that one question a long think: high effort with Claude, ChatGPT, OpenAI and Gemini
  alike, room for it, and up to 90 s instead of the glasses' 16. The glasses are kept waiting meanwhile, and if they
  give up anyway, the answer plays over Bluetooth on the glasses instead of being lost. Every other question keeps the
  quick, short think.

## [1.3.1] - 2026-12-11

Answers come sooner.

### Fixed
- Claude thought at its highest effort before every answer, as its current models do unless told otherwise, which
  added seconds to each one. It is now asked for low effort, as ChatGPT, OpenAI and Gemini already were; a Claude model
  without effort levels is asked without it.
- A Bulgarian question the glasses close was heard only after a 3 s wait meant for questions the glasses still pass on.
  It is now heard the moment they close it.
- The event log says how long the model and the voice took for each answer, so a slow step shows.

## [1.3.0] - 2026-12-11

Skynet answers the Bulgarian questions the glasses drop.

### Added
- Ray-Ban Meta Gen 1 closes most Bulgarian questions itself, without passing them on, as its own speech recognition
  hears only English. Skynet now hears such a question anyway and answers it on the phone's media audio, which the
  glasses play while they are the phone's Bluetooth headset, with music paused for it. The answer comes a few seconds
  after the glasses close the turn, in the chosen voice, and goes into the diary like any other. It never plays on
  the phone's own speaker: without a Bluetooth headset the answer is in the app only. Such a question has no photo,
  and an English turn the glasses closed is still theirs, such as a photo or the volume.

### Fixed
- An English question the glasses misheard is answered by what Skynet heard. "Thanks." was taken by the glasses for
  "text" and answered with "Who should I text?"; when the two disagree on most words, Skynet's own words win.
- "Hey Meta" said twice, or heard as "Хей, бета", is no longer left at the start of the question.

## [1.2.2] - 2026-12-11

Skynet hears the glasses' microphone as it really sounds.

### Fixed
- Skynet still heard every question as noise. A question saved from the glasses showed two reasons, both now fixed:
  - Ray-Ban Meta Gen 1 sends its microphone in pieces that cut its audio packets wherever a piece ends, and each
    piece was read on its own: a packet cut in two was lost, and the piece after it was read from the middle of a
    packet. The stream is now read as one, each piece after what the one before left over, so every packet comes
    out whole. After bytes that are no packet it finds the next one.
  - Each Gen 1 packet holds two Opus streams, one after the other, as Opus multistream does. Decoded as one packet
    they made loud noise; each alone is clean speech. Skynet now hears the first. Checked on the saved question:
    2.1 s of speech at a normal level instead of noise at full scale.
- The event log's line on what the microphone stream is made of now also comes once the stream has ended, and says
  when a packet holds two streams.

### Added
- When the glasses close a turn without a question, as they can with a Bulgarian one, Skynet still hears its audio
  and the event log says what the glasses dropped. Such a turn is not answered yet.

## [1.2.1] - 2026-12-11

Skynet hears questions from the glasses' own audio.

### Fixed
- Skynet still heard every question as nothing. The 1.2.0 log showed why: the audio the phone decoded from the
  glasses' microphone was the right length but distorted, at full scale, and speech-to-text found no words in it,
  English or Bulgarian. Skynet now sends speech-to-text the glasses' own Opus audio, packet for packet in an Ogg file,
  so nothing the phone decodes stands in between; the phone's decoding is only the fallback. The upload is also
  much smaller than the decoded audio, so the answer can start sooner.
- The assistant called itself Visor ("Казвам се Visor"). Its name is Skynet, in every language.

### Added
- When speech-to-text still makes no words of a question, Skynet saves that question's recording to
  `Download/Skynet` (`skynet-question.ogg`, `skynet-question.wav` and `skynet-microphone.bin`), each replacing the
  one before, so the cause can be found. The event log also shows what the microphone stream is made of: its
  format, packet sizes and Opus mode.

## [1.2.0] - 2026-12-11

Your pair in its real colours without Meta's records, tiles that fit, and releases in one command.

### Added
- Choose the frame's colour on the Glasses page: tap Frame or Colour and pick shiny or matte black, Havana, clear,
  brown see-through, jean blue or chalky grey, for each pair. Skynet builds have no Meta app tokens, so Meta's records
  of the pair (and Meta's picture of it) are out of reach, and the frame showed Unknown with the black model; now the
  3D model shows the colours chosen. Lenses can be chosen then too. "As Meta has it" goes back to Meta's record.

### Changed
- Releases publish themselves: when a new version's section reaches `main`, GitHub tests it and, if the tests pass,
  tags it and publishes the APK. On the PC one command puts a release on GitHub.

### Fixed
- The quick tiles in Settings cut off their state ("On", "Off") and broke long words such as "Notifications" in two
  on narrower screens. A tile is now always tall enough for its name and state, and a long name gets a little smaller
  instead of breaking.
- Skynet heard every question as nothing ("heard no question") and fell back to the glasses' English words. The
  glasses' microphone is now decoded at the rate and channels the phone's decoder says it gives, instead of always
  taking it as 48 kHz mono, and the event log shows each question's length and loudness, the decoder's rate, and
  what speech-to-text heard word for word, so the next miss says why.

## [1.1.0] - 2026-12-11

Skynet's own look, in the black and red of its icon.

### Changed
- The opening is Skynet's reticle instead of Visor's V: the corner brackets lock in, the ring draws, a scan line
  crosses the screen, the eye ignites and SKYNET types out, then the mark rises into the glasses. The system splash
  shows the reticle unlit, so the app takes over from it without a jump. About 2.2 s in all.
- Skynet red is the action colour: switches, sliders, progress, chosen options and the main buttons are red with
  black text, where they were white.
- Black with dark warm greys, faint red lines between rows, cards with tighter corners and red HUD corner brackets,
  and section headings as HUD labels in spaced JetBrains Mono capitals.
- The glasses' glow on the home screen and in the widget is red; charging still turns it green.
- Errors, recording and live use a lighter red, so they stay apart from the controls.

### Added
- The home shows Meta's own picture of your pair, in its real colours, as the Meta AI app does. The 3D model
  stands in until the picture has come, and when Meta has none. "Meta's picture of the pair" in Settings → Glasses
  switches back to the 3D model, which turns and folds with the glasses.
- The 3D model comes in more colours, picked from your Meta account as before: clear acetate showing the
  electronics inside (dark along the brow, grey along the temples), transparent brown, jean blue and chalky grey,
  besides black and tortoise. Brown lenses are new (and can be chosen as the pair's lenses), and blue lenses are a
  deeper navy. The model is a Wayfarer; other frame styles show Meta's picture whatever the switch says.
- JetBrains Mono (SIL Open Font License 1.1), bundled with its licence.

### Fixed
- Typing in the Settings search hid the results under the keyboard. Searching now folds the glasses away so the
  field sits under the top bar and the results stay above the keyboard, however few there are.
- A Bulgarian sentence could be answered from the glasses' English words, and the answer then said the glasses
  were set to English. Skynet now hears a question even when neither the glasses nor the phone made words of it,
  gives speech-to-text 5 to 10 seconds by the question's length, counts that time in the answer's, and never tells
  the model about a language setting: words that make no sense get a short "say that again" in Bulgarian.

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
