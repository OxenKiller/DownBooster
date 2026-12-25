# Community presets

A place for equalizer curves made by users. There are none yet: yours can be the first.

## Use one

1. Open the file here on GitHub and download it to your phone.
2. In the app, tap **Equalizer > More equalizer options > Import presets** and choose the file.

A preset of yours with the same name is never replaced. The curve is fitted to the number of bands you use.
Start with a low volume: a curve that lifts a range also makes it louder.

## Share one

1. Save your curve in the app and export it. **The export contains all your saved presets**, so delete the others from
   the file, or keep only what you want to share. Read the names: they become public.
2. Name the file with small letters, digits and hyphens, such as `quiet-room.json`, and put it in this folder.
3. Run `python3 -I tools/check_presets.py`.
4. Open a pull request. Say what the curve is for and on which headphones or speaker you listened. No way with Git? Paste the
   file into an [issue](https://github.com/OxenKiller/DownBooster/issues) instead.

It must be your own curve. Don't send those of other apps, or measurements from sites that don't allow it. Shared
presets are under the license of the project, AGPL-3.0-or-later. Names of artists or brands are better left out.

## The format

It is the file that the app exports, without additions:

```json
{
  "format": "open-booster-presets",
  "version": 1,
  "presets": {
    "Example": [[40, 3], [250, 0], [1500, 1.5], [14000, -2]]
  }
}
```

Each point is a frequency in Hz and a change in dB. Between points, the app draws a line.

The checking script accepts 1 to 30 presets in a file of at most 64 KB. Each has 2 to 31 points from 20 to 20,000 Hz, rising,
with -15 to +15 dB, and a name of up to 60 visible characters that no other preset here uses. Links, additional
fields, and hidden characters are refused. This makes a file safe to open. It doesn't tell whether it sounds good, so
listen to it before accepting it.
