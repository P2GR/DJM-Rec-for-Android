# Changelog

## v0.48.0 (2026-12-16)

### Recording
- Encode MP3 with LAME 3.100 instead of shine: better sound at 320 kbps, and the MP3 copy keeps
  the capture rate (44.1 or 48 kHz) instead of a fixed one.
- Fill USB packets the mixer drops with silence of the same length, so a dropout no longer
  shortens the recording and pulls the tracks and video out of sync.
- Write the pre-record buffer straight from memory when Record is pressed, without copying 15
  seconds of audio first.
- Mark track boundaries while recording with **Mark track**. In **Sets**, *Tracklist and chapters*
  shares YouTube chapters or saves a `.cue` sheet. The set editor keeps the markers inside the
  trimmed part.
- Pin the libusb and LAME sources the build downloads, so every build uses the same code.
- Choose the sample rate (Original, 48 kHz or 44.1 kHz) and, for WAV and FLAC, 24- or 16-bit when
  saving an edit in the set editor. 16-bit uses TPDF dither and the rate conversion is
  band-limited, so 44.1 kHz / 16-bit WAV for CDJs and rekordbox needs no other program. The mixer
  is still recorded at its own rate (#10).

### Multitrack
- Record the master as it arrives from the mixer, without gain or limiter, as an extra
  "Master (raw)" track: tap the MASTER badge in the multitrack view.
- Sets know their tracks: the list shows how many there are, and Share sends the set with its
  tracks. *Export tracks to a folder* copies them anywhere. Delete and undo take the tracks along.
  Rename moves the tracks folder along with the set.
- The set editor trims and fades the tracks with the set ("Also trim its tracks"). Tracks keep
  their level and stay lossless.
- The set editor is one screen with a lane for every track: the set, each mixer channel and the
  phone mic, each in its own colour, with the part the trim cuts off shaded. Each track has mute,
  solo and a listening level that change only what you hear, never the export. Channel tracks
  start muted because they are already in the set. *Listen at start* and *Listen at end* now play
  the tracks as you hear them in the editor.
- Fix: turning the phone closed the set editor, so the set had to be read again and the edit
  started over. The editor now stays open where you were, also while it reads the set or exports.
- Choose what each USB pair carries on the DJM-900NXS2, DJM-V10, DJM-450, DJM-250MK2, DJM-750
  and DJM-850 too. These mixers cannot report their routing, so when capture stops the app puts
  back the routing the mixer starts with.
- Add the DJM-750 (first model) as a supported mixer, and the DJM-250MK2 and DJM-850
  (experimental, untested on hardware).
- Add the original DJM-900NXS (DJM-900nexus) as a supported mixer. Its firmware
  1.32 shows the same USB audio design as the DJM-850: four stereo pairs at 24-bit, 44.1 to
  96 kHz. Each pair can carry a channel (Phono, CD/Line, Line or Digital, or post-fader), a
  crossfader side, the mic or Rec Out.
- Add the DJM-900SRT as a supported mixer. It records like the DJM-900NXS; each pair can carry
  a channel's Phono, CD/Line or Digital input or post-fader, a crossfader side, the mic or Rec Out.
- The DJM-750 and DJM-900NXS use the routing codes in Pioneer's own drivers and manuals. The
  DJM-750 now numbers CD/Line and Line like the DJM-850; the Linux table it used had them swapped.
- Add DJ controllers and the XDJ-AN (experimental, untested on hardware). The DDJ-1000,
  DDJ-SX3, DDJ-SZ and DDJ-SR2 send their master back on a USB pair of its own, like a DJM, at
  44.1 kHz; the DDJ-FLX10, DDJ-REV5, DDJ-REV7 and XDJ-AN are standard USB audio devices. Auto
  records the master pair, not a deck or line input, and Android offers to open DJM Rec when
  one is plugged in.

### Livestream
- Keep reconnecting for about five minutes after the connection drops, with growing pauses (2
  to 30 seconds), instead of giving up after 30 seconds.
- Keep the stream's audio in step with the video over long sets: the audio timestamps now follow
  the mixer's own clock.
- Stream to a custom SRT server (`srt://host:port`; the stream key becomes the stream ID).
- Stream to up to three more destinations at once, such as Twitch next to YouTube. One encoder
  feeds them all, so each destination needs the full upload bitrate again. An extra destination
  that fails stops on its own and leaves the main stream live.
- Mixcloud: a portrait camera stream is sent as a 16:9 frame with the upright picture in the
  middle, so Mixcloud's player no longer squashes it; artwork fills the frame. Video stays at or
  under 3 Mbps, below the 3.5 Mbps Mixcloud recommends, also when the bitrate adapts (#11).
- Send the audio bitrate that was asked for (320 kbps on Mixcloud and in saved video). Streams
  now use Android's own AAC encoder, because some phones' encoders sent less (#11).
- Camera console in landscape: the controls sit in a scrolling column beside the picture. Tap the
  picture or the full-screen button to hide or show them, in either orientation (#11).
- Camera video saved to the phone is one MP4 per set. It is still written in 10-minute parts, so
  a crash costs at most the last part, and the parts are joined without re-encoding when video
  stops ("Finishing video"). Without enough free storage, or if joining fails, the parts stay in
  Movies/DJMRec. On Android 10, video over about 3.9 GB is saved as several files.
- Fix: unfinished video files left by a crash are now removed at the next start.

### Phone mic
- Record the phone's built-in mic as its own track next to the set, for crowd and room sound:
  turn on **Also record the phone mic** in Recording setup. The mic opens only when you press
  Record, is kept in time with the mixer for the whole set, and is saved as `99 Phone mic` in the
  set's tracks folder. If Android does not let the app use the mic, the set records without it
  and the saved message says why.
- While recording, the Phone mic lane shows the mic's level, and **Mark crowd moment** marks the
  moments worth keeping.
- In the set editor, choose the parts of the phone mic that sound through the set, each with its
  own volume and fades, and hear them mixed before you export. Built for long
  sets: zoom from the whole set down to 10 seconds, jump between sections, add sections while
  listening, split, undo, and see every section in a list. The mic is lined up with the set
  automatically.
- Fix: when storage fell behind during a multitrack recording, the channels could shift into the
  wrong tracks for the rest of the set. A late batch of audio is now dropped whole and counted.
- Fix: the set editor could read a FLAC set as noise at half its length, on phones where Android
  hands the app 16-bit audio. It now reads the format Android actually delivers.
- Fix: a set recovered after a crash lost its tracks in **Sets**, because its new name no longer
  matched its tracks folder.

### Look
- Selected chips, tonal buttons, slider rails and progress bars are now the app's mint instead of
  Material's purple-grey, and snackbars stay dark instead of flashing light grey in the booth.
  Sheets, dialogs and menus use the app's own greys.
- The set editor's top bar and spacing match the other screens.

### Languages
- Choose the app language in Settings or on the first setup step: English, Nederlands, Deutsch,
  Français, Español, Italiano, Português (Brasil), Svenska, Polski, 日本語, 한국어, 简体中文 or
  繁體中文. *System default* follows the phone. On Android 13 and later the choice is also in
  Android's app-language settings, and the recording notification follows it (#5).

### Pro DJ Link (experimental)
- Read the playing tracks from CDJ-2000 players on the same network (Settings > Pro DJ Link).
  Use them for automatic track markers in the recording and a now-playing line on the
  livestream video.

## v0.47.2 (2026-12-10)

- Report broken recordings to diagnostics automatically, with the capture details and the
  mixer's USB descriptors attached: USB audio that stops, drops packets or overruns, an audio
  stream or file writer that fails, a recording that saved without any signal on the selected
  channels, and a mixer that runs at a different sample rate than the app asked for. Each shows
  up in Firebase Crashlytics as its own "recording quality" issue instead of being lost in the
  logs.
- Keep the mixer's name on diagnostics after it disconnects, so failures reported afterwards
  still say which mixer they came from instead of "None". Diagnostic issue types also keep
  their real names in release builds instead of scrambled ones.
- Fix sample-rate handling on USB Audio 2.0 devices such as the XDJ-AZ, OPUS-QUAD and
  OMNIS-DUO: the app now uses the correct USB Audio 2.0 requests to read the supported rates
  and the active clock rate, so it no longer reports "rates unknown" for these devices.

## v0.47.1 (2026-10-11)

- Fix recordings on the DJM-750MK2 playing back at double speed. The mixer only streams at
  48 kHz, but the app asked it for 96 kHz and labelled every recording that way, so sets
  sounded sped up and the MP3 copy lost its high end. The DJM-750MK2 now records at 48 kHz.
- Always record at the rate the audio actually arrives at over USB: if a mixer runs at a
  different rate than expected, the file now follows the mixer instead of the expectation, and
  the mismatch shows up in the diagnostics report.
- Recordings already made on a DJM-750MK2 can be repaired: in Audacity set the track rate to
  48000 Hz for a WAV or FLAC (lossless), or 24000 Hz for the MP3 copy.

## v0.47.0 (2026-10-09)

### Waveform
- Draw the 3-band waveform with rekordbox's own maths, on the recorder and on every multitrack
  lane. Each band reaches its own height (highs through rekordbox's raised cosine) and where
  bands overlap the colours mix as on a CDJ-3000: cream at the base, brown where lows and mids
  meet, and blue, amber or white at the tip.
- Measure the bands the way rekordbox does: each band's peak with a short release, on a
  200-1500 Hz mid band, calibrated against rekordbox's own analysis of 156 tracks. Kicks now
  decay smoothly, and hi-hats show as sharp white spikes instead of a constant white band
  through the middle. On tracks outside the calibration the band heights are within 3-4 % of
  rekordbox's on average (previously 7-16 %).
- Unarmed multitrack lanes fade evenly instead of showing the bands through each other.

## v0.46.0 (2026-10-01)

### Multitrack recording (Advanced mode)
- Add Advanced mode in Recording setup: record every input pair of the mixer as its own track
  next to the master. Works with any USB audio input that has more than 2 channels; a trailing
  odd channel becomes a mono track.
- Show a multitrack view while it is on: one lane per track with a live 3-band waveform on a
  shared timeline, a level meter, an arm button and its own gain (-24 to +12 dB). At 0 dB a
  track is recorded exactly as it arrives; above 0 dB its own limiter keeps peaks under
  -1 dBFS without touching the other tracks. The master keeps its gain, safety limiter, MP3
  copy and livestream feed.
- On the DJM-A9 and DJM-750MK2, choose what each USB pair carries (a channel post- or
  pre-fader, Mic, Rec Out, crossfader sides) from the track's source menu. Advanced mode starts
  with the master on the master slot and every channel post-fader. The app verifies each
  change with the mixer and restores the previous routing when capture stops.
- Save the tracks lossless (an MP3 set records its tracks as FLAC) in a folder next to the set,
  `Music/DJMRec/mix_<date> tracks/`, named after their source. Tracks start and stop on the same
  sample as the master, including the pre-record buffer and the leading-silence trim, roll over
  to new WAV parts together and are covered by crash recovery. A failing track never stops the
  master or the other tracks.

### USB
- Only offer to open DJM Rec when an AlphaTheta/Pioneer mixer or all-in-one is plugged in, not
  for every USB audio device (headsets, USB-C audio adapters, microphones, webcams). Other USB
  audio interfaces still work: open the app and allow access.
- The DJM-V5 and DJM-S11 are now supported mixers (previously experimental).

## v0.45.0 (2026-09-27)

### Recording
- Add a safety limiter. The recording gain (+12 dB by default) used to hard-clip loud peaks;
  a look-ahead limiter now holds peaks at -1 dBFS with a smooth gain change instead, for the
  recording and the livestream alike. It is inaudible when nothing needs limiting, and the
  recorder shows when it is working hard. Settings > Capture > Safety limiter (on by default).
- Add a 15-second pre-record buffer: while the mixer is connected, the last 15 seconds are
  kept, so pressing Record late still captures the start of the mix. Leading silence in the
  buffer is still trimmed. Settings > Capture > Pre-record buffer (on by default).
- Add an optional MP3 copy (320 kbps) next to a WAV or FLAC set, written at the same time
  from the same audio. Turn it on under the file format in Recording setup. A problem with
  the copy never stops the master recording.
- Stop a recording automatically after a long silence, for sets left running at the end of
  the night. Choose 5, 10 (default), 20 or 30 minutes, or off, in Settings > Capture. The
  saved-set dialog says why it stopped; a livestream keeps running.
- Warn when the battery is at 15 % or lower and the phone is not charging (also when it is
  plugged in but not actually charging), and when the phone is overheating. Warnings show in
  the recorder and in the notification.

### Set editor
- Add an editor to Sets (menu > Edit): trim the start and end with a waveform overview and
  listen-at-start/end previews, add fade-in and fade-out, normalize loudness to -14, -16 or
  -11 LUFS (ITU-R BS.1770, gated like EBU R128) and export to MP3 320 kbps, WAV or FLAC.
  The export is a new "(edit)" file in Music/DJMRec; the original recording is never
  changed. Raised levels pass through the same -1 dBFS limiter as the recorder.

### Livestreaming and video
- Add "Also record the set" to the Go Live review step, on by default: the lossless audio
  recording starts together with the stream, because the stream is compressed and platforms
  may mute DJ sets.
- Keep a YouTube broadcast open when the stream fails after going live. The Go Live screen
  offers Resume broadcast (same watch link for viewers) or End broadcast. YouTube's
  auto-stop is now off so the broadcast survives a network outage; the app ends it when you
  stop the stream.
- Add video recording: camera video with 320 kbps mixer audio saved as MP4 in Movies/DJMRec,
  either as a "Phone only (record video)" destination or with "Save video to phone" while
  streaming. While streaming, the file uses its own encoder at 8, 12 or 20 Mbps (720p,
  1080p, 1440p), so a lower stream bitrate never lowers the saved quality. Portrait and
  landscape follow how the phone is held.
- Save video in 10-minute parts that start on a keyframe, so a crash can only lose the part
  being written; an unfinished part is cleaned up on the next launch.
- Show how much video fits before starting (about 5.5 GB per hour at 1080p), warn when less
  than 30 minutes of space is left, and stop the video below 1 GB free so the audio
  recording can finish.
- Add exposure, focus and white-balance locks to the camera console, so club lights and
  strobes do not make the picture pump.
- Protect against overheating: at Android's "severe" thermal status the camera drops to
  15 fps and the video bitrate to 60 %; full quality returns when the phone cools down.

### Settings
- Add a "Support DJM REC" card at the bottom of Settings with a Buy me a coffee link, next
  to the entry in the top-bar menu.

## v0.44.2 (2026-09-27)

- Automatically trim the silence at the start of a recording. Mixers often take a few seconds
  after Record is pressed before the first audio arrives over USB; that dead air is no longer
  written to the file. The file starts at the first sound (above about -60 dBFS) with half a
  second of lead-in kept, so fade-ins and the first transient are not clipped. Works for WAV,
  FLAC and MP3.
- Add a **Trim leading silence** switch under Settings > Capture. It is on by default; turn it
  off to keep every second from the moment Record is pressed. The change applies to the next
  recording.
- While silence is being trimmed, the recorder and the notification show "Waiting for audio"
  and the timer starts counting once audio arrives, so it always matches the saved file's
  length. If a recording is stopped before any audio arrives, the short lead-in is still saved
  as a valid file.
- Include the trim setting and the amount of trimmed silence in diagnostic reports.
- Livestream: fix streams ending for good after a handful of network drops. The reconnect
  budget was only 5 attempts for the whole broadcast and was never refilled after a successful
  reconnect, so the sixth short drop in a long set took the stream off air. Each outage now
  gets up to 10 reconnect attempts.
- Livestream: adapt the video bitrate to the uplink. When the connection cannot keep up, the
  video bitrate steps down (to no less than 0.5 Mbps) and recovers once the uplink is clear.
  Previously the send queue overflowed and dropped audio frames as well, which viewers heard
  as gaps in the mix. Audio bitrate is never reduced.
- Livestream: keep the screen awake for the whole broadcast, not only while recording or with
  the camera console open. An idle device could stall the USB audio stream and end the stream.
- Livestream: a recording that stops because of a storage problem (low storage, a write or
  publish failure) no longer takes the livestream off air. The recording is finalized, a
  dialog explains why it stopped, and the stream keeps running.
- Fix renaming MP3 recordings in Sets: the rename was rejected as an unsupported format.
- README: list MP3 recording and drop the track markers that were removed in v0.44.0.

## v0.44.1 (2026-09-25)

- Keep the device awake on every screen while a recording is running or paused: the screen
  can no longer sleep or auto-lock mid-set. Previously the USB audio stream could stall after
  the device idled and the recording stopped minutes later. The "Keep recorder screen awake"
  setting now only applies to monitoring.
- Fix the capture wake lock so its safety timeout is properly renewed, so long recordings no
  longer risk dying at the timeout.
- Add stream quality selection to the Go Live wizard: 720p (5 Mbps), 1080p (8 Mbps) and
  1440p (15 Mbps) presets named by resolution, plus a Custom mode with a resolution picker
  and a 5-30 Mbps bitrate slider. The choice is remembered between sessions and falls back
  automatically when the device encoder cannot handle the requested size.
- Show a DJM-A9 USB port diagram in onboarding: use the USB-B port at the top left of the
  mixer (or the rear USB port) and never the MULTI I/O ports at the top right.

## v0.44.0 (2026-09-24)

- Add a first-run onboarding stepper that walks through microphone, notification, camera,
  Do Not Disturb, background-usage and USB mixer permissions with clear grant status and
  skip options for the optional steps.
- Add MP3 recording at 320 kbps CBR (shine encoder) alongside WAV and FLAC, including
  high-rate input decimation, correct library listing and `audio/mpeg` sharing.
- Make background recording reliable: session opening no longer blocks intents, stale opens
  are abandoned safely, zombie notifications are dismissed, and the notification offers
  Pause/Resume plus Stop & save with proper shutdown while waiting for a mixer.
- Redesign the app shell: top bar with overflow menu and a bottom navigation with mint
  indicator (the double menu is gone), full Material 3 type scale, and animated page/step
  transitions that respect the system reduced-motion setting.
- Rework the Go Live flow: three-step wizard (Connect, Picture, Go live) with YouTube,
  Mixcloud and custom RTMP destinations, plus a camera console with exit pill, live
  indicator, viewer count, share and broadcast controls.
- Replace the waveform with the Pioneer CDJ-3000 style layered three-band rendering and
  path caching for smooth, low-overhead scrolling.
- Add a power-saving mode: fullscreen AMOLED overlay with a blinking red record dot,
  elapsed time and close/stop controls that hides the app chrome entirely.
- Add VU meter peak-hold markers with a latched dB readout.
- Move recordings to the system Trash on delete with an Undo snackbar, and show clear
  success and error feedback (cause plus recovery) for exports, renames and deletes.
- Add Support & diagnostics with manual Firebase bug reports (optional user description,
  mixer properties, redacted logs) and diagnostic report export.
- Add `djmrec://` deep links to Record, Go Live, Recordings, Settings and Support.
- Constrain the mixer gain slider to 0...+12 dB with +12 dB as the default and 0 as the
  minimum.
- Keep the recorder screen awake by default until the battery-optimization exemption is
  granted.
- Remove track markers, the Danger Zone settings section and the dead transport controls
  and device status card components.

## v0.42.3 (2026-09-16)

- Correct DJM-450 MIX/REC OUT routing to honor the selected USB pair after interface and
  sample-rate initialization, without requiring unsupported route readback.
- Enable silent eight-channel playback keepalive for DJM-450 USB capture. Physical mixer
  validation is still required; the profile remains experimental.
- Report DJM-450 setup-command results and retain native startup failures in Firebase
  diagnostics. Restarting capture on the same connection now produces fresh health snapshots.
- Add regression coverage for selected-pair routing, duplex configuration and setup telemetry.
- Fix CI and release SDK setup by skipping the unavailable legacy `tools` package.

## v0.42.2 (2026-09-14)

- Add privacy-controlled Firebase Analytics events for non-crash app, mixer connection,
  recording, streaming and recovery diagnostics.
- Report mixer identity, selected USB format and channel pair, transfer health, active USB
  channels and playback keepalive state to diagnose unsupported or silent mixer captures.
- Keep telemetry disabled until the existing Automatic diagnostics setting is enabled, and
  exclude audio, filenames, credentials, serial numbers and raw USB descriptors.

## v0.42.1 (2026-09-09)

- Remove Pro DJ Link discovery, automatic metadata markers and now-playing banners from
  the main app. These features and USB protocol research belong exclusively to the
  `experimental` branch and its separate application package.
- Retain the USB capture cleanup and removal of obsolete root/ALSA paths.
- Provision the missing repository Firebase configuration required by signed release builds.
  The v0.42.0 release build failed before producing release APKs.

## v0.42.0 (2026-09-09)

- Add opt-in Ethernet Pro DJ Link discovery and track metadata for CDJ-2000NXS2 players,
  with a shared application API for deck status and now-playing information.
- Align automatic track markers with recorded audio and add customizable top/bottom
  now-playing banners to camera and artwork livestreams.
- Add network selection and USB descriptor checks. DJM-A9 computer USB-B track metadata
  remains unverified; this integration uses a separate Ethernet connection.
- Remove obsolete root/ALSA capture paths and their settings, retaining the Android USB
  capture pipeline and diagnostics.
- USB protocol probes and raw packet research tools remain in the separate experimental
  branch and app build. Live mixer/player validation is still required.

## v0.41.3 (2026-09-08)

- Show the installed app version in Settings and add a manual update check with clear current,
  available, download, and error states.
- Download the latest signed release APK from GitHub, verify its published SHA-256 checksum and
  package identity, then open Android's installer for user confirmation.

## v0.41.2 (2026-09-08)

- Fix stretched, square-looking portrait livestreams by keeping RootEncoder's video preparation
  as the single owner of encoder dimensions and camera rotation. Portrait output is now 720x1280.
- Let YouTube automatically detect ingest resolution and frame rate so 9:16 streams are recognized
  as vertical instead of being constrained by a fixed 720p landscape declaration.

## v0.41.1 (2026-09-08)

- Improve livestream setup UI with visible broadcast title input, clearer selected options,
  simpler YouTube setup, and automatic USB mixer arming from the Go live flow.
- Lock portrait livestream output to the selected orientation instead of allowing sensor
  auto-rotation to produce landscape frames with side bars.
- Rescan USB audio on Activity resume and from the input picker so detection and monitoring
  no longer depend on opening the Mixer USB section first.

## v0.41.0 (2026-09-08)

- Cap waveform drawing at 60 fps, reduce snapshots to about 30 Hz, and stop native
  waveform analysis/polling while hidden. Background meters update once per second;
  recording, USB keepalive, streaming, and safety checks remain active.
- Resolve USB rates from packet cadence instead of short wall-clock estimates. Never
  use uncertain measurements such as 99,271 Hz as a recording/encoder format.
- Convert high-rate mixer PCM to 44.1/48 kHz for streaming with anti-alias filtering.
  Report separate audio and camera preparation errors and lower artwork video to 15 fps.
- Replace the streaming form with Connect, Picture, and Go live steps, a fixed action
  button, mixer meters, and retryable memory-only credentials. Preserve planned YouTube
  broadcasts after pre-live failures and start authorization lifecycle from current state.
- Report silent selected channels accurately even when USB packets contain low-level noise.
- Real broadcast playback and measured battery savings still require device validation.

## v0.40.2 (2026-09-08)

- Stop repeating healthy Bugfender capture reports. Log connection/health changes,
  one settled snapshot, and initial payload/signal detection; retain fault reporting.
- Replace waveform morphing with cursor-based scrolling on the display frame clock.
  Preserve historical peaks, protect concurrent snapshots, and keep live history when
  recording starts. Waveform updates no longer recompose the full recording page.
- Use additive RGB shading: red bass, green mids, blue highs; mixed bands produce
  yellow, cyan, magenta, and white. Remove the flickering white waveform outline.
- Open active camera streams in a full recording workspace with local stereo meters,
  gain, stream/record timers, camera switching, framing guides, and confirmed stop.
  These controls and overlays are not included in the video sent to viewers.
- Give queued livestream PCM frames their own buffers and sample-based timestamps.
  Detect stalled PCM and outgoing AAC/H.264, clean up unexpected disconnections,
  and preserve the stream timer across reconnects.
- Add regression coverage for quiet diagnostics, RGB colors, waveform timing and
  concurrent history, PCM timestamps, and stalled media delivery.
- Device rendering performance and end-to-end camera broadcasts still need physical
  validation; livestreaming remains experimental.

## v0.40.1 (2026-09-08)

- Add detailed Bugfender mixer connection reports: detected model, USB IDs, selected
  profile, transport, routing defaults, interfaces, and endpoints.
- Report advertised channel counts, PCM formats, sample rates in kHz, and clock
  capabilities; distinguish profile defaults from descriptor and runtime evidence.
- Measure raw input activity per channel before gain and stereo selection, with
  approximate one-second peak windows, dBFS levels, and snapshot age.
- Correlate connection, permission, capture, and failure logs using a connection ID
  and code locations, including unknown devices to help diagnose future support.
- Bound recurring health/error reports and retain the existing diagnostics opt-out.
- Add channel-activity and diagnostic-report regression tests and contributor guidance.
- Generate GitHub release notes directly from this changelog.

## v0.40.0 (2026-09-08)

- Redesign the recording workspace with accessible input/setup controls, stereo
  meters, smoother three-band waveforms, and a layout for wider screens.
- Improve automatic arming, USB format selection, per-mixer channel preferences,
  recording saves/recovery, and the notification's Save & close action.
- Improve recorded-set search, playback, seeking, sharing, export, rename/delete,
  and track markers within stereo recordings.
- Add customization settings and improve experimental livestreaming and YouTube
  authorization/broadcast handling.
- Expand mixer profiles and all-in-one recognition with descriptor-based capture
  where supported. DJM-A9 and DJM-750MK2 remain the hardware-confirmed devices;
  other profiles require physical testing. Recognition alone does not confirm capture.
- Add automatic Bugfender diagnostics for debug and release builds, crash reporting,
  release mapping uploads, and an in-app opt-out. Audio payloads are not uploaded.
- Simplify the README with supported-device status and recording guidance.

## v0.36.6 (2026-08-22)

- Correct the input-meter scale so every dB label aligns with the measured peak position
- Add the installed DJM-S11 Windows driver-derived VID/PID profile (`2B73:0037`)
- Add the S11 vendor-class 14-channel playback / 10-channel capture contract and playback
  keepalive required by its clocking
- Route S11 MIX/REC OUT to USB 5/6 with the validated Pioneer vendor request

## v0.36.5 (2026-08-14)

- Update the live waveform independently at 50 fps for smoother visual response
- Keep meter, health, and notification polling on their existing schedules
- Stop waveform polling automatically when monitoring/recording ends

## v0.36.4 (2026-08-14)

- Add driver-derived DJM-V10 and DJM-450 capture profiles and Windows driver archives
- Keep DJM-A9 recording hardware-validated; mark other mixer profiles for physical testing
- Name normal recordings `mix_YYYYMMDD_HHmmss` without a misleading part suffix
- Retain part suffixes only for genuine WAV rollover files

## v0.36.2 (2026-07-24)

- Add RTMP/RTMPS livestreaming with direct DJM USB audio
- Add optional rear/front camera and custom artwork video modes
- Correct camera and preview rotation at startup and while device orientation changes
- Add persisted custom artwork selection with sampled preview; remove built-in artwork
- Add YouTube, Mixcloud, Twitch, TikTok, and custom RTMP destination setup
- Add Google authorization with automatic YouTube broadcast/RTMPS provisioning
- Map public Google OAuth client IDs to local and release build variants
- Show installed package and signing SHA-1 when Google OAuth registration is missing
- Start and complete YouTube broadcasts after confirming active RTMP ingest
- Add shareable YouTube watch links and broadcast lifecycle status
- Feed AAC with stable stereo PCM16 blocks and expose mixer-audio telemetry
- Fix black camera preview caused by stream startup clearing its pending SurfaceView
- Upgrade RootEncoder to 2.7.2 for monotonic A/V timestamps and GL lifecycle fixes
- Upgrade Android build tools for Kotlin 2.3-compatible release shrinking
- Upgrade Compose runtime and lint rules for Kotlin 2.3 metadata support
- Require sent AAC and H.264 packets before reporting a stream as live
- Report mixer PCM, AAC, camera, or H.264 startup failures directly in stream status
- Add Twitch device authorization, stream-key retrieval, and official ingest discovery
- Keep WAV/FLAC recording available while streaming
- Correct DJM-750MK2 capture framing to 12-channel packed 24-bit PCM

## v0.35.0 (2026-07-18)

- Add driver-derived DJM-V5, DJM-900NXS2, and DJM-750MK2 capture profiles
- Add release-safe USB descriptor, UAC topology, route protocol, and native session diagnostics
- Add read-only route probes when capture is idle and live transfer health verdicts
- Verify and restore mixer routes without changing unknown devices
- Keep recording formats focused on WAV and FLAC

## v0.34.1 (2026-07-17)

- Restore Gradle wrapper execution on Linux CI runners
- Configure stable release signing for installable GitHub APKs

## v0.34.0 (2026-07-17)

- USB isochronous capture via libusb (root-free FD handoff)
- DJM-A9 vendor control protocol for MIX routing
- Duplex playback activation (silent OUT stream to keep mixer clock alive)
- Multi-strategy fallback ladder for non-zero audio capture
- WAV/FLAC encoding
- Optional battery-saving live waveform setting
- Root USB assist for rooted devices (Type-C role forcing)
- In-app diagnostic log export
- GitHub Releases update checker
