# Changelog

## v0.51.1 (2026-12-29)

The phone mic lines up with your set, also in short recordings.

### Improved
- ***Remove the music* works better in the first half minute of a recording**, while the phone's clock
  still settles against the mixer's.

### Fixed
- **The phone mic lines up with your set far more reliably**, above all in short recordings, with a
  loud crowd, and with speakers that turn the sound wave upside down. Where it went wrong, the mic
  sounded doubled and *Remove the music* left the music in. Sets you opened before are read once more;
  if *Auto* then shows next to *Mic timing*, tap it.

## v0.51.0 (2026-12-25)

Take the booth music out of your phone mic and keep the crowd.

### New
- **Take the music out of the phone mic.** Turn on *Remove the music* under *Phone mic* in the set
  editor, and the mic parts you add keep the voices and the crowd without the loud booth sound. The
  app knows your set, so it subtracts it from what the mic heard. It happens on your phone, only for
  the parts you use, and it works on sets you recorded before. Faint traces of the music can stay.

### Improved
- **The screen stays on while an export runs**, so your phone does not fall asleep halfway.

## v0.50.1 (2026-12-25)

Film with both cameras at once, find your videos and older sets in Recordings, control a set from
the lock screen, and update from inside the app.

### New
- **Both cameras at once.** Stream or save a video with the rear and front camera together: one
  fills the picture, the other sits small in the corner, and one tap swaps them. Choose *Both
  cameras* in Go Live. The choice only shows on phones that can do it, with Android 11 or newer.
  If your phone cannot manage both after all, the video goes on with the large picture only.
- **Your videos are in Recordings**, next to your sets, to play, share, rename and delete.
- **Lock-screen controls.** A set you play from Recordings goes on with the screen off, and you
  can pause it, jump in it and close it from the lock screen or the notifications.
- **Find older recordings.** Android hides your old sets after you reinstall the app. Tap *Find
  older recordings* in Recordings to see them again.

### Improved
- **Recordings shows when you played instead of a file name.** Names you gave yourself stay. Turn
  your phone and the list has two columns.
- **Playing a set makes room for other sound.** Other music stops when you press play, and your
  set pauses for a call, for another app that starts to play and when the headphones come out. The
  set editor does the same.
- **Less to read** in Go Live, Support and the first steps.
- **Tidier settings.** Four groups: Sound & file, Recording, Display and App. Long explanations are
  gone or down to one line, also in the recorder's recording setup.
- **Update from the message itself.** When the app finds a new version, *Install* downloads it in
  the app and opens Android's installer, instead of sending you to GitHub. On v0.50.0 or older the
  message still opens GitHub; *Check for updates* in the settings already installs in the app there.
- **An update never gets in the way of a recording.** You cannot install one while you record,
  stream or save, and the download stops when you leave Settings.
- **Update errors in your own language**, in one short sentence.

### Fixed
- **Renaming a set keeps it together.** Its MP3 copy, later parts and tracks get the new name too.
  Before, a set with an MP3 copy or more parts lost its tracks.
- **Exporting works when you turn the phone** while you choose where to save. It left an empty file.
- **Deleting a set on Android 10 frees its space.** The set left the list but stayed on the phone.
- **The keyboard no longer covers the player** when you play a set you searched for.
- **Deleting never skips the Trash.** When Android could not move a set there, the app deleted it
  for good, although it promised an undo. Now the set stays, with a message. Android 10 has no
  Trash.
- **The line above the multitrack lanes is no longer cut off** when your phone uses larger text.

### Removed
- **Track marks**: the *Mark track* button while recording, and the tracklist in Recordings.
- **The debug version is no longer published.** It could not update itself. If you use it, install
  the normal app once; from then on it updates itself. Tap *Find older recordings* there to see
  the sets you already have.

## v0.50.0 (2026-12-24)

Remix a multitrack set with a volume per track, see at once when a track goes wrong, and film or
stream with the picture upright however you hold your phone.

### New
- **Remix a set from its tracks.** Turn on *Remix from the tracks* in the set editor and give
  every track its own volume, from Off to +12 dB. You hear it while playing, and the export is
  always a new file. Crossfader moves, effects and EQ on the master are not in the tracks, so a
  remix never sounds exactly like your set. On the DJM-V10, 750, 850, 900NXS and 900SRT, channel 1
  has no track of its own and is missing from a remix.
- **Your stream goes on when another app takes the camera.** The sound continues and viewers see
  the last picture until the camera is free again. Videos you save go on the same way.
- **Multitrack tells you when a track goes wrong.** A lane says *Not recording* when its file
  could not be made or stopped on the way, and *No sound yet* when nothing has come in. The set
  itself always continues.
- **Delete silent tracks after the set.** When tracks held no sound at all, the saved-set message
  names them and removes their files with one tap.
- **See how long you can still record.** The recorder shows the time that fits on your phone,
  counting your format, tracks, phone mic and MP3 copy.

### Improved
- **The camera picture stays upright however you hold your phone**, in streams and in saved videos,
  also with rotation lock on. A stream keeps the shape it started in, so after turning the phone
  there are black bars.
- **Viewers can read what you hold up to the front camera.** They no longer see it mirrored. Your
  own preview still works as a mirror.
- **The app says when your phone cannot do the video size you chose**, and tries 1080p before 720p.
- **Storage estimates for video count the audio recording too**, and storage warnings also show
  while you stream.
- **Back goes one step back.** From Go Live, Recordings, Settings or Support it returns to the
  recorder instead of closing the app, and in the Go Live setup it returns to the previous step.
- **The set editor shows when a track stopped** before the end of the set.
- **Calmer screens.** Multitrack lanes, messages, setup options, Go Live fields, camera controls
  and the recordings list fade or unfold instead of jumping.
- **Smoother multitrack meters**, with a peak mark that stays for a moment and a clip light.
- **The limiter warning stays readable** instead of flickering on every beat.

### Fixed
- **Sound no longer runs ahead of the picture** in streams and videos after the phone was busy.
- **Sets with many FLAC tracks play better in the editor**, with far fewer gaps and a faster start
  after a jump.
- **The Export screen stays in view.** It could disappear when an export started, with its
  progress and cancel button.
- **Power saving closes cleanly.** The mixer name no longer slides under the top bar.
- **The recorder no longer says "no signal" between the kicks.** Before you pressed Record, the
  label above the waveform kept jumping between *INPUT LIVE* and *ARMED / NO SIGNAL* when a track
  was silent between its kicks, and the notification could say *Waiting for mixer signal* while
  music was playing. Both now wait for three seconds of silence.

## v0.49.0 (2026-12-23)

See the BPM and the beats while you record, edit your set and the phone mic with fewer taps, and
go live in three steps with streams that keep going on a bad network.

### New
- **BPM and beat marks while you record.** The recorder finds the tempo and the beats in the
  incoming sound and marks them on the live waveform, as on a CDJ: white for every beat, red for
  the first of each bar. The marks stay where they are, run on through a break, and are back
  within seconds when you return from another screen. When you connect in the middle of a track,
  or mix in one whose bars fall differently, red can need a few minutes to settle. Multitrack
  shows the BPM only. The marks are just for you to see; nothing about them is saved.
- **Twitch has its own button.** Pick it, open Twitch from the app and paste your stream key. The
  server address is filled in, and the picture stays within what Twitch accepts.

### Improved
- **Screens move smoothly.** In the set editor the timeline folds into a slim bar with play, the
  waveform and the time as you scroll down, and opens again at the top. Zooming, tools, panels and
  the player in Recordings slide instead of jumping, and the app no longer flashes white when it
  opens.
- **Going live is three steps: Connect, Picture, Go live.** The app now remembers your platform,
  stream key, picture and quality, so the next time you only check your levels and start. Stream
  keys are kept encrypted on your phone.
- **YouTube tells you what to do.** If your channel cannot go live yet, the app says so and opens
  the right YouTube page. The first time, YouTube can take up to 24 hours to switch it on.
- **Errors say what to do next.** A wrong stream key, an address that does not answer or a lost
  connection each get their own message, right above the button, in your language. The app stops
  trying after a few refusals instead of going on forever.
- **Streams survive a bad network.** When the connection goes quiet, the app notices by itself
  and keeps reconnecting for several minutes. On slow internet the picture gets simpler and the
  sound stays whole. The recording is never affected. Extra destinations reconnect the same way,
  and each one tells you when something is wrong with it.
- **You can see why a stream ended.** The notification shows where you are live, and keeps the
  reason when a stream stops by itself. End stream reacts at once, also while the video is still
  being saved. The Record tab turns red while you record.
- **Refused the microphone or camera by accident?** The app now explains why it needs it, with a
  button to the Android setting where you turn it on.
- **A simpler set editor.** Your set and the play button stay in view, with one tool at a time
  below them: **Trim**, **Phone mic** or **Tracks**. The editor opens on your whole set, with
  zoom in and out next to the time. Tap anywhere to move there. Format, loudness and the other
  save choices moved to an **Export** screen that looks like Recording setup.
- **Adding the phone mic takes one tap.** Go to a moment and tap **Add mic here** for a
  20-second section, then drag its edges, or use **Add whole set**. Tap a section to change its
  volume, split it or delete it.
- **You can see and hear the crowd.** Phone mics record quietly, so the mic lane was nearly flat
  and new sections were hard to hear. The lane now shows the loud moments, and a new section
  starts at a level that fits your recording. The volume goes up to +24 dB. Solo the mic under
  Tracks to hear everything it recorded.
- **Splitting a mic section no longer leaves a dip in the sound.** The volume now moves smoothly
  from one half to the other.
- **What you hear is closer to what you export.** Playback in the editor now uses the export's
  limiter instead of clipping when the mic and the set are loud together.
- **The recorder shows more about the phone mic.** *+Phone mic* next to the format tells you
  before you press Record that the mic will run, and its meter turns red when the mic overloads.
  If the mic stopped during a set, such as after plugging in a headset, pausing and resuming the
  set tries it again.

### Fixed
- **YouTube livestreams connect again.** The connection to YouTube, and to other secure servers
  that need to know which name you are calling, was always refused.
- **Phone only (record video) works again.** It stopped with an error before recording started.
- **Artwork is upright and undistorted for viewers.** On an upright phone and on Mixcloud it
  arrived on its side and stretched.
- **Sound and picture match from the first second, and stay together.** Sound could run behind at
  the start of a stream or after a hiccup of a busy phone, and slowly drifted with some mixers.
- **Ending a stream no longer crashes the app now and then**, which also cut off the recording.
- **SRT servers without a stream name work**, such as OBS and vMix. When an SRT server goes quiet
  the app now notices and reconnects; it kept showing Live and used more and more memory.
- **The camera view comes back** after the home screen or the lock screen. It stayed black.
- **A recording cut off by a crash or an empty battery is recovered** the next time you open the
  app. Unfinished files no longer show up in Recordings.
- The level meters and the clock go back to zero when a recording or stream stops, and a question
  about stopping it closes by itself.
- A new recording or edit shows at the top of the list, and long names show their ending.
- The 0 on the recorder's level meter is readable again; +3 was printed on top of it.

### Removed
- **The Do Not Disturb step in the setup, and its permission.** Nothing in the app used it.
- **The Mark crowd moment button.** Moments you already marked are kept as mic sections.
- **Listening levels per track, the fade button and the section list in the set editor.** Mute
  and solo stay. Mic sections fade in and out by themselves.

## v0.48.2 (2026-12-18)

### Improved
- **Sets open in the editor at once the second time.** The editor keeps what it worked out
  while reading your last ten sets, so reopening one skips the wait. A set or track you
  replaced is read again. The mic's **Auto** line-up button now answers instantly too.
- **Sets with a phone mic open in the editor about a third faster the first time.** The mic
  file is now read at the same time as the set, and lining it up uses all of the phone's cores.
- **Easier trimming.** Trim now sits right below the play controls. Play or scrub to a moment
  and tap **Set start here** or **Set end here**, or drag the green flags above the timeline:
  zoom in to trim to the tenth of a second. The trim slider is still there for big jumps.
- **The set editor's waveform looks like the recorder's again.** Zoomed in, every kick shows as
  its own peak instead of a solid block of colour. Zoomed out, you see the shape of your set:
  intros, breakdowns and drops.
- **No more losing an edit by accident.** Back or ✕ now asks before throwing away your trim,
  fades, loudness and format choices. Mic sections were already saved as you go.
- **A tidier set editor.** Loudness choices now say what they are for (*Quieter -16*,
  *Streaming -14*, *Loud -11*) and run from quiet to loud. Every time on the screen uses the
  same format, with tenths only when you zoom in. A plain set no longer shows a Tracks card with
  nothing to mute, zoom levels longer than the set are hidden, and the jump-to-mic-section
  buttons only show once there are sections. On a wide screen the zoom buttons sit next to the
  time, so more of the timeline fits in landscape.
- **Large text in the set editor.** The *Listen at start* and *Listen at end* buttons no longer
  cut their text off at larger text sizes, and TalkBack now describes the timeline as one lane
  per track.

## v0.48.1 (2026-12-16)

### Improved
- **Same colours in the set editor as while recording.** The set editor now shows the 3-band
  waveform the recorder uses: lows, mids and highs in their own colours, so you can spot the
  kick drops and breakdowns of your set. It is shown for the set, every recorded track, the
  overview and the trim view, and it is worked out in the same single pass the editor already
  makes when you open a set.

### Removed
- **Now playing from your CDJs (Pro DJ Link).** This experimental setting went into 0.48.0 by
  mistake and is gone again. Track markers you added yourself stay as they are.

## v0.48.0 (2026-12-16)

A big update: record the crowd with your phone's mic, edit your set with every track on one
screen, stream to several platforms at once, use the app in 13 languages, and record from more
Pioneer DJ mixers and controllers.

### New
- **Phone mic track.** Record crowd and room sound with your phone's own mic next to the set:
  turn on *Also record the phone mic* in Recording setup. Tap **Mark crowd moment** while
  recording to mark the best moments. In the set editor, pick the parts you want in the set,
  each with its own volume and fades, and listen before you export. The mic is lined up with the
  set automatically.
- **New set editor.** One screen with a lane for every track: the set, each mixer channel and
  the phone mic. Mute, solo and listen to tracks without changing the export. Trimming and
  fading the set also trims and fades its tracks. Zoom from the whole set down to 10 seconds.
- **Mark track.** Tap **Mark track** while recording to mark where each song starts. In
  **Sets**, *Tracklist and chapters* shares YouTube chapters or saves a `.cue` file.
- **Export for CDJs and rekordbox.** When you save an edit, choose 44.1 or 48 kHz and, for WAV
  and FLAC, 16- or 24-bit. A 44.1 kHz / 16-bit WAV no longer needs another program (#10).
- **Untouched master track.** In multitrack, tap **MASTER** to also save the master exactly as
  it comes from the mixer, without gain or limiter.
- **Stream to more places at once.** Add up to three extra destinations, such as Twitch next to
  YouTube. Each one needs the full upload speed again. If an extra one fails, the main stream
  stays live.
- **Your own SRT server.** Stream to `srt://host:port`; the stream key becomes the stream ID.
- **13 languages.** English, Nederlands, Deutsch, Français, Español, Italiano, Português
  (Brasil), Svenska, Polski, 日本語, 한국어, 简体中文 and 繁體中文. Pick one in Settings or on the
  first setup screen, or let it follow your phone (#5).
- **Now playing from your CDJs (experimental).** On the same network, the app reads which tracks
  CDJ-2000 players are playing (Settings > Pro DJ Link) and uses them for automatic track
  markers and a now-playing line on the livestream video.

### More mixers and controllers
- **Now supported:** DJM-750 (first model), DJM-900NXS and DJM-900SRT.
- **Experimental, not yet tested on the hardware:** DJM-250MK2, DJM-850, DJM-2000 and
  DJM-2000NXS, the XDJ-AN, and the DDJ-1000, DDJ-SX3, DDJ-SZ, DDJ-SR2, DDJ-FLX10, DDJ-REV5 and
  DDJ-REV7 controllers.
- Android offers to open DJM Rec when you plug in any of these, except the DJM-2000 and
  DJM-2000NXS.
- **Choose what each USB pair records** (a channel, the mic or Rec Out) on the DJM-900NXS2,
  DJM-V10, DJM-450, DJM-250MK2, DJM-750, DJM-850, DJM-900NXS and DJM-900SRT too. When you stop,
  the app sets the mixer back to its default routing.
- The DJM-2000 and DJM-2000NXS record their master only, in 16-bit, and only when
  *Input/Output* is set to *3 outputs 1 input* in Pioneer's DJM-2000 Setting Utility.

### Improved
- **Better MP3s.** A new MP3 encoder (LAME) sounds better at 320 kbps, and the MP3 copy keeps
  the recording's sample rate.
- **Recording starts at once.** Pressing Record no longer copies the 15 seconds of pre-record
  first.
- **Sets keep their tracks together.** The set list shows how many tracks a set has. Sharing,
  renaming, deleting and undo take the tracks along, and *Export tracks to a folder* copies them
  anywhere.
- **The livestream holds on longer.** After the connection drops, the app keeps reconnecting for
  about five minutes instead of giving up after 30 seconds.
- **Sound and picture stay in sync** on the livestream, also through long sets.
- **Mixcloud looks right.** Portrait camera video is no longer squashed, and the video bitrate
  stays below what Mixcloud recommends (#11).
- **Camera screen in landscape.** The controls sit in a column next to the picture. Tap the
  picture to hide or show them (#11).
- **One video file per set.** Camera video saved to the phone becomes one MP4 when you stop. It
  is still written in 10-minute parts while recording, so a crash costs at most the last part.
  If joining isn't possible, the parts stay in Movies/DJMRec.
- **Look.** Buttons, sliders and progress bars use the app's mint colour, pop-up messages stay
  dark in the booth, and the set editor matches the other screens.

### Fixed
- Short USB dropouts made recordings shorter and pulled the tracks and video out of sync.
  Missing audio is now filled with silence of the same length.
- Turning the phone closed the set editor and lost your edit.
- When the phone's storage fell behind during a multitrack recording, channels could end up in
  the wrong tracks.
- The set editor could read a FLAC set as noise at half its length on some phones.
- A set recovered after a crash lost its tracks in **Sets**.
- Some phones streamed audio at a lower quality than you chose. Streams now get the full audio
  bitrate: 320 kbps on Mixcloud and in saved video (#11).
- Unfinished video files left behind by a crash are now cleaned up at the next start.

### Behind the scenes
- Every build now uses the same pinned versions of libusb and LAME.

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
