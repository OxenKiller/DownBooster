# Before and after, measured

![Measured change in loudness for three settings](images/measured.svg)

Everything here was measured, not drawn by hand: 19 quiet notes were played on an Android 17 emulator with the booster off
and then on, and the difference was read from the sound that Android would have sent to the loudspeaker.

| Note | Boost at +6 dB | Bass boost at 50% | Equalizer |
|---|---|---|---|
| 31.25 Hz | +6.0 | +5.9 | +5.7 |
| 44 Hz | +6.0 | +5.8 | +5.5 |
| 62.5 Hz | +6.0 | +5.4 | +5.0 |
| 88 Hz | +6.0 | +4.6 | +4.1 |
| 125 Hz | +6.0 | +2.9 | +3.1 |
| 177 Hz | +6.0 | +0.9 | +2.1 |
| 250 Hz | +6.0 | -0.3 | +1.1 |
| 354 Hz | +6.0 | -0.5 | +0.5 |
| 500 Hz | +6.0 | -0.2 | 0.0 |
| 707 Hz | +6.0 | 0.0 | 0.0 |
| 1 kHz | +6.0 | +0.2 | 0.0 |
| 1.41 kHz | +6.0 | +0.4 | +0.5 |
| 2 kHz | +6.0 | +0.6 | +1.1 |
| 2.83 kHz | +6.0 | +0.7 | +1.9 |
| 4 kHz | +6.0 | +0.7 | +2.8 |
| 5.66 kHz | +6.0 | +0.6 | +4.0 |
| 8 kHz | +6.0 | +0.4 | +5.1 |
| 11.31 kHz | +6.0 | +0.3 | +5.4 |
| 16 kHz | +6.0 | +0.1 | +5.9 |

The equalizer was set to +6, +5, +3, +1, 0, 0, +1, +3, +5 and +6 dB for its ten bands, from 31 Hz to 16 kHz.

**What this doesn't show.** No loudspeaker or headphones took part, and those change the sound far more than any of these
settings. Small phone speakers can hardly play the lowest notes at all. The notes were also quiet: loud music leaves less room,
so the limiter holds a high boost back instead of letting it crackle. The **Test** tab measures your own phone's speaker.

[tools/sound_test.py](../tools/sound_test.py) repeats the main checks on an emulator: boost, equalizer and balance.
