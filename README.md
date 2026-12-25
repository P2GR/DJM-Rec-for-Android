<div align="center">

<img src="docs/images/banner.png" alt="DJM Rec for Android: record your DJ sets straight from your mixer to your phone" width="100%">

**Record your DJ sets from a compatible mixer directly to your Android phone.**

[![Download the latest APK](https://img.shields.io/badge/Download-latest%20APK-3ddc84?style=for-the-badge&logo=android&logoColor=black)](https://github.com/P2GR/DJM-Rec-for-Android/releases/latest)

![Android 10+](https://img.shields.io/badge/Android-10%2B-3ddc84?logo=android&logoColor=black)
![ARM64](https://img.shields.io/badge/CPU-ARM64-444?logo=arm&logoColor=white)
![MIT](https://img.shields.io/badge/License-MIT-blue)

Requires Android 10+, a 64-bit ARM phone with USB host support, and a USB data cable.

</div>

## Hear the crowd in your set

<img src="docs/images/phone-mic.png" alt="Lose the booth, keep the crowd. Left: what the phone mic heard during a test set, a solid wall of booth music. Right: the same half minute with the music removed, where the shouts and cheers stand out. In between: DJM Rec's set editor with Remove the music turned on." width="100%">

**The cable records your set. The mic records the night.** While you play, your phone's mic captures
the room on its own track. Afterwards one switch takes the booth monitors back out, so the shouts and
the cheers come through without a second, echoing copy of your set.

<table>
  <tr>
    <td width="33%" valign="top"><h3>🎤 Capture the room</h3><p>The mic runs next to your set on its own track and is lined up for you. The set itself stays clean.</p></td>
    <td width="33%" valign="top"><h3>🙌 Pick the moments</h3><p>Let the crowd in where the place goes off: at the drop, at the last track. Every part has its own volume.</p></td>
    <td width="33%" valign="top"><h3>🪄 Remove the music</h3><p>One switch takes the booth sound out and leaves the people. It runs on your phone, without an upload, and works on earlier sets too.</p></td>
  </tr>
</table>

[See how it works](#phone-mic) or [get the latest version](https://github.com/P2GR/DJM-Rec-for-Android/releases/latest).

## Supported devices

| Device | Support |
| --- | --- |
| **DJM-450, DJM-750, DJM-750MK2, DJM-900NXS, DJM-900NXS2, DJM-900SRT, DJM-A9, DJM-V5, DJM-V10, DJM-S11** | ✅ Supported |
| XDJ-XZ, XDJ-AZ, XDJ-AN, OPUS-QUAD, OMNIS-DUO, DJM-250MK2, DJM-850, DJM-2000, DJM-2000NXS | 🧪 Experimental |
| DDJ-1000, DDJ-SX3, DDJ-SZ, DDJ-SR2, DDJ-FLX10, DDJ-REV5, DDJ-REV7 | 🧪 Experimental |
| DJM-T1, DJM-5000, DJM-S9, DJM-TOUR1, DDJ-1000SRT, DDJ-RZ, DDJ-RZX, DDJ-SZ2 | ❓ Not supported yet — their USB audio format is unknown |
| XDJ-RX3, XDJ-RX2, XDJ-RX, XDJ-AERO | ⚠️ Not possible — USB audio is playback-only |
| DDJ-800, DDJ-RR, DDJ-RB | ⚠️ Not possible — their USB inputs don't carry the master |
| DJM-800, DJM-700, DJM-400, DJM-350, DJM-250 and older DJMs | ⚠️ Not possible — no USB audio interface |
| Other USB audio interfaces, and class-compliant controllers with a record input such as the DDJ-FLX4 and DDJ-GRV6 | May work with a compatible USB audio input |

Use the mixer's or controller's **PC/Mac USB audio port** with a USB data cable. Experimental
support is not a guarantee. The DDJ-1000, DDJ-SX3, DDJ-SZ and DDJ-SR2 record at 44.1 kHz only.
On the XDJ-RX3, use MASTER REC to USB storage instead. The DJM-2000 and DJM-2000NXS
send only their master, in 16-bit, and only when **Input/Output** is set to *3 outputs 1 input*
in the DJM-2000 Setting Utility on a computer; open DJM Rec before you connect them. USB
protocol research lives on the separate
[`experimental` branch](https://github.com/P2GR/DJM-Rec-for-Android/tree/experimental).

## Start recording

1. Connect the mixer's **USB-B port** (the one you would normally plug into your laptop) to your
   phone with a **USB-B to USB-C data cable**. The DJM-A9 is the exception: it has a **USB-C port
   at the top**, so USB-C to USB-C works there. The **MULTI I/O USB port** used for
   *DJM Rec for iPhone* does **not** work with this app.
2. Open DJM Rec and allow USB access.
3. Play audio and check both meters; automatic arming starts monitoring, not recording.
4. Press **Record**, then **Save set** when finished. Files appear in **Recordings** and `Music/DJMRec`.

Format, gain, USB channel pair and **Advanced mode** are in **Recording setup** (0 dB gain keeps
the input level). Keep USB connected during a set: force-stop, reboot or cable loss ends capture.

## Multitrack recording

Turn on **Advanced mode** in Recording setup to record every input pair of your mixer as its own
track next to the master, for example each deck post-fader, ready to mix again in a DAW.

- Each track gets its own lane with a live 3-band waveform, a level meter, an arm button and its
  own gain. The master keeps its gain, safety limiter, MP3 copy and livestream feed.
- Tracks are saved lossless (an MP3 set records its tracks as FLAC) in
  `Music/DJMRec/mix_<date> tracks/` and start and stop on the same sample as the master.
- On the **DJM-A9, DJM-750MK2, DJM-900NXS2, DJM-V10, DJM-450, DJM-250MK2, DJM-750, DJM-850,
  DJM-900NXS** and **DJM-900SRT** you can choose what each USB pair carries (a channel post- or pre-fader, Mic, Rec
  Out) from the track's source menu. When capture stops, the A9 and 750MK2 get their original
  routing back; the others, which cannot report it, get the routing the mixer starts with.
  Other mixers and USB interfaces record their pairs as they are routed on the device.
- Tap **MASTER** to also save the master as it arrives, without gain or limiter.
- In **Recordings**, a set's tracks are shared, exported, renamed and deleted with it, and the set
  editor trims them with the set. Turn on **Remix from the tracks** there to play and export the
  tracks instead of the set, each at its own volume.
- Needs an input with more than 2 channels. A stereo-only input has nothing extra to record.

## Phone mic

Turn on **Also record the phone mic** in Recording setup to record the room and the crowd with
the phone's built-in mic, on its own track next to the set.

- The mic opens when you press **Record** and stays out of your set.
- In the set editor, go to a moment and tap **Add mic here** to let the mic sound through the
  set. Each section has its own volume and can be moved, split or deleted. The mic is lined up
  with the set automatically.
- Turn on **Remove the music** there to take the loud booth sound out of the mic and keep the voices
  and the crowd. The app knows your set, so it subtracts it from what the mic heard, on the phone
  itself. It works on sets you recorded before too; faint traces of the music can stay.
- The mic is saved as `99 Phone mic` in the set's tracks folder, kept in time with the mixer for
  the whole set. If Android does not let the app use the mic, the set records without it.

## Features

<table>
  <tr>
    <td width="33%" valign="top"><h3>🎙️ Studio recording</h3><p>WAV, FLAC and MP3 (320 kbps) with pause/resume and an optional MP3 copy.</p></td>
    <td width="33%" valign="top"><h3>🎚️ Multitrack</h3><p>Every mixer channel on its own track next to the master, sample-aligned, with per-track gain.</p></td>
    <td width="33%" valign="top"><h3>🌊 CDJ waveform</h3><p>3-band RGB waveform with live BPM and beat marks, stereo meters and clip warnings.</p></td>
  </tr>
  <tr>
    <td width="33%" valign="top"><h3>🛡️ Safe capture</h3><p>-1 dBFS safety limiter, 15-second pre-record buffer, leading-silence trim and auto-stop.</p></td>
    <td width="33%" valign="top"><h3>✂️ Set editor</h3><p>Every track in its own lane with mute and solo; remix a set with a volume per track; trim, fades and loudness normalization (BS.1770 LUFS); bring in parts of the phone mic, with the booth music taken out if you like; export to MP3, WAV or FLAC at the original rate or 48/44.1 kHz, 24- or 16-bit.</p></td>
    <td width="33%" valign="top"><h3>🔴 Livestream &amp; video</h3><p>YouTube, Twitch, Mixcloud, RTMP and SRT streaming, several destinations at once. Film with the rear camera, the front one or both together, with local recording and one MP4 video per set.</p></td>
  </tr>
  <tr>
    <td width="33%" valign="top"><h3>📱 Long-set ready</h3><p>Background recording, persistent notification, battery and heat warnings. Sets and videos in one list, with lock-screen controls. In 13 languages, or the phone's own.</p></td>
    <td width="33%" valign="top"><h3>🔌 Plug and record</h3><p>Plug in an AlphaTheta/Pioneer mixer and DJM Rec offers to open with monitoring armed.</p></td>
    <td width="33%" valign="top"><h3>🔓 Open source</h3><p>MIT licensed, no ads, no account. Recordings never leave your phone unless you share them.</p></td>
  </tr>
</table>

## Privacy

Optional Firebase diagnostics (crash reports and bounded mixer-connection events) help improve
mixer compatibility. No recorded audio, filenames or personal data is collected. Turn it off in
**Settings > App**.

## ☕ Buy me a coffee

If DJM REC saved your set, you can support the project:

<div align="center">

[![Buy me a coffee](https://img.shields.io/badge/Buy%20me%20a%20coffee-ffdd00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/p2gr)

</div>

## License

MIT. Bundled libraries retain their own licenses.
