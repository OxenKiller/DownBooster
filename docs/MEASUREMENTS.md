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

## Loud music and voices

Quiet notes say little about strong boosts, where the limiter has to work. For version 4.9 its settings were compared with those
of 4.8 on 12 pieces of music, film and speech that were not used to choose them. This was calculated from Android's published
code for the effect; the loudness of recordings from an Android 17 emulator agreed with it within 0.1 dB.

| At +12 dB | 4.8 | 4.9 |
|---|---|---|
| Headphones: how much louder | +6.4 dB | +5.8 dB |
| Headphones: bass compared with voices | -4.0 dB | -2.0 dB |
| Headphones: moments with audible crackle | 6.2% | 3.2% |
| Phone speaker: how much louder (above about 350 Hz) | +8.3 dB | +8.1 dB |
| Phone speaker: moments with audible crackle | 6.5% | 2.9% |
| Clear voices: how much louder speech gets | +3.7 dB | +7.7 dB |
| Clear voices: warmth (200 to 630 Hz) compared with voices | -5.4 dB | -2.3 dB |
| Movies: how much louder speech gets | +1.7 dB | +8.0 dB |
| Movies: warmth compared with voices | -8.3 dB | -1.9 dB |
| Clear voices: moments with audible crackle | 0.0% | 2.6% |
| Movies: moments with audible crackle | 0.0% | 3.4% |

The limiter now reacts in 2 ms instead of 10 and starts lower, as the start of a beat or a word slipped past it and was cut off.
That removed about half of the crackle and costs 0.4 to 1 dB on average, more with music that is loud already. The voice modes
still crackle a little more than in 4.8 at +12 dB, because they are so much louder. In recordings from the emulator at +12 dB, the
loudness and the number of samples that were cut off agreed with the calculation.

Music that is already loud can't become 12 dB louder, as there is no room for it. "Audible" is an estimate from how the ear hides
soft sounds behind louder ones.

## The limiter: Gentle, Normal or Loud

Recorded from an Android 14 emulator at +12 dB, as if for the phone speaker, with three 8 second clips: speech, a very loud beat and a song.

| Limiter | Louder by (speech / beat / song) | Samples cut off (speech / beat / song) |
|---|---|---|
| Gentle | 7.6 / -3.5 / 3.7 dB | 0.002% / 0.000% / 0.001% |
| Normal | 8.5 / -1.1 / 5.8 dB | 0.247% / 0.021% / 0.062% |
| Loud | 10.9 / 0.1 / 7.2 dB | 0.650% / 0.027% / 0.164% |

Gentle and Loud lift soft moments, so the loudness of speech moves about more than with Normal. A clip that is as loud as it can be
gets quieter, because its peaks are held back. This was not judged by listeners yet.

## The boost method: Combined

**Settings > Boost > Boost method > Combined** shares a plain boost between two effects of Android: LoudnessEnhancer takes two thirds
and catches every sudden peak, DynamicsProcessing does the rest. Same recordings as above, limiter on Normal:

| Method | Louder by (speech / beat / song) | Samples cut off (speech / beat / song) |
|---|---|---|
| Standard (LoudnessEnhancer) | 7.2 / -1.8 / 4.4 dB | 0.000% / 0.008% / 0.002% |
| Advanced (DynamicsProcessing) | 8.5 / -1.1 / 5.8 dB | 0.247% / 0.021% / 0.062% |
| Combined | 8.8 / -1.6 / 5.4 dB | 0.020% / 0.003% / 0.003% |

The loudness of speech moves about more than with Advanced, and speech in a noisy place is a little harder to follow. It is not the
default, because Android can silence LoudnessEnhancer while a music app uses effects of its own. When an app announces that, Advanced
takes over at once. An app that doesn't announce it, or did before DownBooster was running, can't be noticed: the boost is then much
smaller. With the voice modes, or another limiter, Combined is the same as Advanced. This was not judged by listeners yet.

## Speech at a very low volume

Android turns the volume down before the app's effects. The voice modes used to mistake soft consonants for noise there. Since 4.9
they follow the volume, and a plain boost lifts soft sounds more than loud ones. Calculated for speech that is about 30 dB loud
before a boost of 6 dB, in a bedroom with 25 dB of noise:

| How much of the speech stands out from the noise, from 0 to 1 | Before | 4.9 |
|---|---|---|
| Boost only | 0.41 | 0.59 |
| Clear voices | 0.45 | 0.71 |
| Clear voices, strong | 0.41 | 0.72 |
| Clear voices, light | 0.31 | 0.56 |
| Movies | 0.49 | 0.71 |

The scale is a simplified Speech Intelligibility Index. It is not the share of words that people understand, which is usually higher.

- Part of the gain with a plain boost is simply more loudness: at the lowest volumes, music gets about 7 dB louder than before.
- The voice modes follow the volume only on the phone speaker and wired headphones. Most Bluetooth devices turn the volume down themselves, after the
  effects, and so does Android for apps that are boosted one by one. A plain boost gains less there: 0.38 became 0.47,
  with crackle in music about as rare as before. This was not heard on real Bluetooth headphones yet.
- With small boosts there is room for more, so the voice modes lift more on Bluetooth, too. For speech that is about 35 dB loud
  before the boost: Clear voices, strong 0.55 became 0.63 at +3 dB, and without a boost it went from 0.47 to 0.56, medium from 0.53 to 0.58 and Movies
  from 0.48 to 0.56, with crackle in fewer than 1% of moments. A recording from the emulator had the calculated loudness within 0.1 dB.
- At a normal volume nothing changes. **Clearer at low volume** on the Equalizer page switches it off for a plain boost.

## Words in a noisy place

**Noisy here? Adjust to it** (Equalizer > Clearer sound) measures the room and suggests one of these. Calculated, not tested with
listeners, for normal speech from a phone speaker at full volume. The scale is the same as above:

| Noise around you | No help | With the suggestion |
|---|---|---|
| 55 dB | 0.37 | 0.62 (Clear voices, medium, +6 dB) |
| 62 dB | 0.23 | 0.45 (Clear voices, medium, +6 dB) |
| 70 dB | 0.11 | 0.31 (Clear voices, strong, +12 dB) |
| 78 dB | 0.04 | 0.15 (Clear voices, strong, +12 dB) |

- Above about 0.75 speech is easy to follow. Below about 0.45 it takes effort, so from 70 dB on this helps but words still get lost.
  A small speaker can't beat that much noise.
- Phones' microphones differ, so the measured noise can be off by several dB.
- With headphones the suggestion never goes above +6 dB.

## Tight bass

Recorded from an Android 17 emulator at +6 dB: a 60 Hz drum hit twice a second, with **Tight bass** at 100% compared with 0%.

| Part of the drum | Change |
|---|---|
| The hit, first 0.05 s | +0.3 dB |
| The body, 0.1 to 0.2 s | -2.9 dB |
| The tail, 0.25 to 0.4 s | -2.1 dB |

A loud beat became 0.9 dB quieter as a whole, without crackle.

[tools/sound_test.py](../tools/sound_test.py) repeats the main checks on an emulator: boost, equalizer, balance and low volume.
