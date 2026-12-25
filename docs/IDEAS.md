# The 325 ideas

What became of each idea collected for version 4.7: **302 built**, 14 partly, 2 prepared but not started, 7 not possible or not sensible.

**Built** means that it is in the app or in this repository. It doesn't mean that it was tried on many phones:
[FEATURES.md](../FEATURES.md) says how things were tested.

## Not possible or not sensible

| | Idea | Why |
|---|---|---|
| 44 | Wear OS remote (may need a Google library, so probably not) | Needs a Google library, which this app never has. |
| 58 | Harmonic bass: makes small speakers seem deeper by adding overtones (Android's built-in effects may not allow it) | Android's effects can only make existing notes louder, not add new ones. |
| 115 | Narrower stereo for old, hard-panned songs | Android's effects can't mix left and right for other apps. The width controls and balance are as close as it gets. |
| 160 | Headphone battery level | Android doesn't tell apps without a Bluetooth permission or system access, and phones show it themselves. |
| 174 | Drivers: more boost as the car gets faster (needs location, so probably not) | Would need your location. An app that promises privacy should not ask for it. |
| 185 | Lower media briefly when a notification arrives | Not useful: Android already lowers the media, and the boost works on the finished mix. |
| 190 | Warn when Bluetooth absolute volume is limiting loudness | Android has no way for an app to see it. |

## Partly, or not started

| | Idea | What there is |
|---|---|---|
| 13 | EQ per app | As a rule for an app. All sound changes, not only that of the app. |
| 14 | Turn on when a chosen device connects | Rules act while the booster is on. They do not switch it on. |
| 15 | Turn on when a chosen app opens | Rules act while the booster is on. They do not switch it on. |
| 16 | Schedules, such as Night preset after 22:00 | Rules act while the booster is on. They do not switch it on. |
| 71 | Car mode: large buttons, starts with the car's Bluetooth | As a scene, a rule for the device and large controls. It does not start by itself. |
| 75 | Suggest a preset for a newly connected device | As "best for" in the preset list and a sound of your choice for new devices. |
| 83 | Reproducible builds, so anyone can verify the APK | Two builds on one computer were compared. Nobody else has tried yet. |
| 84 | F-Droid release | Prepared in docs/fdroid. Needs a submission. |
| 86 | Compatibility list made from user reports | The list exists and waits for reports. |
| 88 | Automated sound tests before every release | The tests run on a computer by hand before a release, not automatically. |
| 196 | Beta releases for Obtainium users | Prepared in docs/BETA.md. Not started. |
| 197 | Public roadmap with voting by reactions | The roadmap exists. Reactions work on GitHub issues. |
| 208 | Party scene with safe limits and a big mute button | The scene and its limit are there. Mute is the normal quick button. |
| 221 | Pin any setting to the Boost page | The settings used most can be added, not every one. |
| 288 | Widget showing only the limiter light | The small widget shows the boost. A widget cannot follow the limiter live without using much battery. |
| 304 | Audiobook scene: speech focus, narrow stereo and sleep timer together | The scene is there. The sleep timer is set separately. |

## Built

- 1: Separate sound for each named device
- 2: Headphone correction as its own layer under your EQ
- 3: ParametricEQ file import
- 4: Steady volume across songs and videos
- 5: Left/right balance
- 6: Separate EQ for each ear
- 7: Hearing test that builds a curve for you (not a medical test)
- 8: Speaker tuning: play tones, measure with the mic, suggest a curve
- 9: Parametric EQ: drag points to set frequency, gain and width
- 10: Limiter choice: gentle, normal or loud
- 11: "Working too hard" light when the limiter is squashing the sound
- 12: Loudness compensation: fuller bass at low volume
- 17: Commands for Tasker and similar apps, off by default
- 18: Boost limit per device
- 19: Full settings backup and restore
- 20: Automatic local backup before each update
- 21: Listening time reminder at high boost
- 22: Boost ramps up slowly instead of jumping
- 23: Child lock on the maximum boost
- 24: "Fix my sound" button: rebuilds the effects and explains what was wrong
- 25: Copyable problem report with no personal data
- 26: A/B button: hold to hear the original at matched loudness
- 27: Undo and redo for EQ changes
- 28: Favorite presets at the top
- 29: Next preset from the notification
- 30: Long-press app icon shortcuts: On, Night, Bass
- 31: Second Quick Settings tile for presets
- 32: More widget sizes, including one with presets
- 33: Share a preset as text or a QR code
- 34: Preset folders and search
- 35: Blend two presets with a slider
- 36: "Surprise me" preset, within safe limits
- 37: More presets: podcast, audiobook, movie, game, car, rain and wind
- 38: Copy one device's sound to another
- 39: Type an exact dB value
- 40: Fine-tune mode with 0.1 dB steps
- 41: Sleep timer that stops at the end of the song
- 42: Simple mode: one dial and one switch
- 43: Tablet and landscape layout
- 45: More spectrum styles: wave, circle, dots
- 46: Knob styles: vintage amp, minimal, neon
- 47: Preset icons and colors
- 48: Alternative app icons
- 49: Theme that follows your wallpaper colors
- 50: Pulse the knob with the beat
- 51: Theme sharing as a file
- 52: Seasonal themes
- 53: "This one goes to 11" easter egg at max boost
- 54: Local-only stats: hours boosted, favorite preset
- 55: Tiny achievements, off by default
- 56: Custom floating button shape
- 57: Startup animation, off by default so launch stays fast
- 59: De-esser: softens sharp "s" sounds
- 60: Harshness tamer: cuts piercing highs only when they get loud
- 61: Rumble filter for wind, traffic and bad recordings
- 62: Bass that eases off as the boost rises, to protect small speakers
- 63: Dialogue levels: light, medium and strong instead of one switch
- 64: Late-night movie mode: quiet explosions, clear speech
- 65: Tilt control: one slider from warm to bright
- 66: Automatic EQ headroom, so raising bands doesn't trigger the limiter
- 67: Adjustable crossover for bass and sub-bass
- 68: Pause the boost during calls
- 69: Lower the boost when headphones are unplugged, before the speaker plays
- 70: Different boost for music, videos and games
- 72: Remember the boost for each media volume level
- 73: Boost for a set time, then return to normal
- 74: Battery saver mode: no meters or animations
- 76: Full TalkBack pass, with spoken dB values
- 77: High-contrast theme
- 78: Color-blind-safe meters
- 79: One-handed layout with controls at the bottom
- 80: Extra-large control mode
- 81: Reduced motion setting
- 82: Full keyboard and D-pad control, also useful on Android TV
- 85: In-app "What's new" page
- 87: Translation guide for native speakers
- 89: First-start guide in three short steps
- 90: Search in Settings
- 91: Tap any setting's name for a plain explanation
- 92: Preset preview: plays for five seconds, then goes back
- 93: Show the final combined curve, including bass and voices
- 94: Draw an EQ curve with your finger
- 95: Lock single EQ bands
- 96: Mirror, invert or halve a curve
- 97: Double-tap a slider to reset it
- 98: Volume limits by time of day
- 99: Notes on presets
- 100: Sort presets by last used
- 101: Sound quiz: guess which band was boosted
- 102: Tone generator with sweeps
- 103: Speaker water-clearing tone (results vary)
- 104: Subwoofer test with falling notes
- 105: "Old radio", "next room" and "underwater" presets
- 106: Lava lamp visualizer
- 107: Red Lizard theme
- 108: Fade in when music resumes
- 109: Gentle ear-rest mode: slowly lowers the boost over an hour
- 110: Bass tightness: punchy or boomy
- 111: Air control for the very highest notes
- 112: Warmth control for thin recordings
- 113: Mud remover as its own slider
- 114: Separate widening for bass, voices and treble
- 116: Speech mode for lectures and voice messages
- 117: Old recording cleanup: less hiss and rumble
- 118: Phone-in-a-cup mode
- 119: Phone-face-down compensation
- 120: Case compensation for covered speakers
- 121: Outdoor mode: more midrange, less wasted bass
- 122: Shower mode
- 123: Quiet-room mode
- 124: Small Bluetooth speaker mode
- 125: TV and soundbar mode
- 126: Separate attack and release controls for experts
- 127: Expert page showing every limiter value
- 128: Compare two curves on one
- 129: Show the spectrum behind the curve
- 130: Snap bands to musical notes
- 131: Move several bands together
- 132: Smooth a jagged curve with one tap
- 133: Copy just the bass or treble part of a preset
- 134: History of your last 20 curves
- 135: Warning when a curve is extreme
- 136: "Explain this curve" in plain words, such as "warm, soft highs"
- 137: Guided EQ: choose "too boomy" or "too sharp" and it adjusts
- 138: Double-tap the floating button to switch on or off
- 139: Swipe the floating button to change presets
- 140: Floating button fades when idle
- 141: Different floating button position for each app
- 142: Hold both volume keys for a favorite preset
- 143: Long-press the tile for a small mixer
- 144: Choose which notification buttons appear
- 145: Scenes: save boost, EQ and volumes together
- 146: Lock the panel layout
- 147: Undo after an accidental large change
- 148: Live preview while adjusting an effect
- 149: Save your own voice effects
- 150: Trim recordings
- 151: Reverse playback
- 152: Layer two effects
- 153: Rename and sort recordings
- 154: Left/right channel check
- 155: Bluetooth delay test
- 156: Speaker rattle finder
- 157: Compare two headphones side by side
- 158: Show the current output and sample rate
- 159: List which effects this phone supports
- 161: Cassette, vinyl and boombox themes
- 162: VU meter with a moving needle
- 163: Knob click sounds
- 164: Lizard that nods to the beat
- 165: Hidden retro pixel theme
- 166: Confetti on your 100th preset change
- 167: Preset of the day
- 168: Tiny synth that plays through your EQ
- 169: Vibration patterns that follow the bass
- 170: Credits page with a playable melody
- 171: Musicians: metronome that plays through the boost
- 172: Musicians: reference tone for tuning, 432 to 446 Hz
- 173: Musicians: cut the bass or voice range to practice along
- 175: Parents: a child profile with its own maximum and PIN
- 176: Older users: setup that asks "Can you hear this clearly?" and adjusts
- 177: One-sided hearing: guide to Android's mono setting, plus balance
- 178: Tinnitus: soft background noise with a timer (comfort, not treatment)
- 179: Gamers: footsteps preset
- 180: Students: lecture scene with clear voices and less room rumble
- 181: Per-app start volume, so a loud app never surprises you
- 182: Quick "too loud" button: drops 6 dB at once
- 183: Quick "can't hear" button: raises speech, not everything
- 184: Separate boost for speaker and headphones, shown side by side
- 186: Remind me if the boost has been on all day with nothing playing
- 187: Turn off after a chosen time without sound
- 188: Keep a chosen app from ever being boosted, such as a banking or call app
- 189: Show why there's no sound: muted, wrong output or blocked effect
- 191: Preset collection in the repo, added through pull requests
- 192: GitHub forms for bugs and phone compatibility reports
- 193: Short demo video in the README
- 194: Comparison page with measured before and after graphs
- 195: Contributor guide
- 198: Written privacy policy: one paragraph, collects nothing
- 199: Accessibility statement with known gaps
- 200: Crash log saved on the phone, shared only if you choose
- 201: Shake to mute
- 202: Flip the phone to pause the boost
- 203: Whisper mode: capped volume and soft dark colors
- 204: Knob that resists more above 12 dB, using stronger vibration
- 205: Tiny lizard that falls asleep with the sleep timer
- 206: Boost weather: calm, breezy, stormy, matching limiter strain
- 207: "Grandpa's radio" scene
- 209: Birthday theme once a year
- 210: An empty page that just says "It sounds good. Go listen."
- 211: Preview a preset on a built-in sample, with no music app needed
- 212: Import presets from other equalizer apps' files, where the format is open
- 213: Choose which settings a preset changes: EQ only, or bass and voices too
- 214: Set a default sound for devices never seen before
- 215: Rename, merge and forget saved devices
- 216: Restore only parts of a backup, such as presets or themes
- 217: Safe start: if the app crashes twice, open with effects off
- 218: Show which app is making sound right now
- 219: Mark settings that differ from their defaults, with a reset for each
- 220: Warn when Android's battery settings may close the app, before it happens
- 222: Choose which tab opens first
- 223: Tap the level meter to see peak and average
- 224: Peak hold line on the meters
- 225: Show boost as dB, percent or both
- 226: Choose the notification's detail level
- 227: Swipe between tabs
- 228: Copy a theme from a screenshot's colors
- 229: Separate light and dark themes that switch with the phone
- 230: Lock screen button to hide the current preset's name
- 231: Knob that squeaks when it needs "oil"
- 232: Lizard wearing headphones when Bluetooth connects
- 233: "Dad volume" preset: quieter than you wanted
- 234: Dramatic drum roll before Max
- 235: Fake tube amp warm-up glow
- 236: Fortune cookie messages in the About page
- 237: Lizard collection, one for each theme
- 238: Meter that turns into a tiny city skyline
- 239: Pirate English translation
- 240: Credits that scroll like a film
- 241: Hold any preset to hear it, release to go back
- 242: Match loudness between presets, so the louder one doesn't seem better just for being loud
- 243: Learn from your changes: offer to save an EQ you keep recreating
- 244: Different sound for the same device in different scenes, such as earbuds at home or on a train
- 245: Fade between presets instead of switching suddenly
- 246: Work profile support, so work apps can be handled separately
- 247: Warn when a saved curve was made for a different device
- 248: Self-test after Android updates: confirm each effect still works
- 249: Restore the last working sound method if a new one fails
- 250: Printable one-page guide for helping a relative set it up
- 251: Colored dot on the tile icon or label for the current scene
- 252: Reorder presets by dragging
- 253: Select several presets to delete or export
- 254: Mini EQ inside the floating panel
- 255: Panel opens on the side you last swiped from
- 256: Choose how long the panel stays open
- 257: Show the time left on the sleep timer in the notification
- 258: Extend the sleep timer by 10 minutes with one tap
- 259: Custom labels for the quick boost buttons
- 260: Choose your own quick boost values
- 261: Lizard sheds its skin when you change themes
- 262: Knob that spins like a record while music plays
- 263: Boss battle health bar as the limiter meter
- 264: Submarine sonar visualizer
- 265: "Neighbor alert" sign at Max
- 266: Loading screen that never appears because the app is too fast
- 267: Preset named after each planet
- 268: Haiku mode for error messages, with the real reason below
- 269: Snow
- 270: Lizard's tail as the boost dial's pointer
- 271: Hearing-aid scene: gentle limits and speech focus for connected hearing aids
- 272: Mark a preset as "speaker only" or "headphones only"
- 273: Warn if Android's mono, balance or sound enhancement settings are changing the result
- 274: Show which rule changed your sound, such as "Night, because it's 22:00"
- 275: Pause all automatic rules with one switch
- 276: Rule priority: decide what wins when app, device and time disagree
- 277: Test a rule without waiting for it to happen
- 278: Encrypted backup with a password
- 279: Check a backup and list its contents before restoring
- 280: Guest mode: temporary changes that vanish when you turn it off
- 281: Split-screen layout
- 282: Foldable cover-screen layout
- 283: Haptic tick when a slider passes 0 dB
- 284: Magnetic 0 dB point on EQ sliders
- 285: Color bands by bass, voices and treble
- 286: Frequency names in plain words: rumble, punch, body, clarity, sparkle
- 287: Adjustable widget transparency
- 289: Compact notification with a preset name
- 290: Copy current settings as readable text
- 291: "Recently used" row for scenes
- 292: Choose the action for tapping the notification
- 293: Optional confirmation before turning off
- 294: Move presets between folders in bulk
- 295: Tiny DJ lizard on the panel
- 296: Disco ball at exactly 100%
- 297: "Librarian" preset that shushes you above 0 dB
- 298: Fireworks at midnight on New Year's
- 299: Volcano meter that erupts when the limiter works hard
- 300: A small gold lizard for finding every easter egg
- 301: Quiet-passage boost: lifts soft music while leaving loud parts alone
- 302: Bass follows volume: a little more when quiet, less when loud
- 303: Fatigue check: suggests softer treble after long listening
- 305: Classical scene that keeps quiet and loud parts natural
- 306: Test which boost level your phone's speaker handles before it distorts, using the mic
- 307: Save that result as the speaker's suggested maximum
- 308: Record a short before and after clip through the mic to share in a bug report
- 309: Import the old phone's setup by QR code, with no internet
- 310: Show how much louder you really got, not just the dB you asked for
- 311: Search presets by feel, such as "warm" or "punchy"
- 312: Automatic names for saved presets, such as "Warm bass 2"
- 313: Show each preset's curve as a tiny picture
- 314: Swipe a preset to delete it, with undo
- 315: Archive presets instead of deleting them
- 316: Keep the screen on during sound tests
- 317: Jump from a warning straight to the setting that fixes it
- 318: Choose decimal places for dB values
- 319: Quick theme switch from the panel
- 320: Collapse or expand all cards at once
- 321: Lizard orchestra, one per EQ band
- 322: Knob made of cheese
- 323: "Elevator" preset
- 324: Meter as a pot boiling over
- 325: Lizard bows when you turn the app off
