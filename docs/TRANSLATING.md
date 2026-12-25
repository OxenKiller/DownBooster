# Translation guide

The translations were made with AI, and native speakers have not checked them. If you grew up with one of these
languages, you will notice things that no tool can. You don't need to know how to program.

## The easy way: tell us

[Open an issue](https://github.com/OxenKiller/DownBooster/issues) with:

- the language
- the words as they are now, copied or typed
- better words, and where in the app you saw them

One correction is welcome. So is "I looked at everything and it's fine", because then we know.
Issues are public. Look closely at screenshots before you add one.

## What a good translation is

- **Say it the way you would say it to a friend**, not word for word. Short and plain beats exact and stiff.
- Address the user the way apps usually do in your language, and the same everywhere.
- Use the words Android itself uses in your language, for example for "Settings", "Accessibility" and "Quick Settings".
- One thing has one name. If the boost has a name on the first page, use it on every page.
- Buttons have little room. If a word gets much longer than in English, look for a shorter one.
- Keep warnings as serious as they are in English. The one about hearing is there to protect people.
- Not translated: DownBooster, DynamicsProcessing, GraphicEQ, AutoEq, Shizuku, GitHub, dB and Hz.

## Edit the files yourself

Each language has three files in `app/src/main/res`. For German, whose code is `de`:

| File | Contains |
| --- | --- |
| `raw-de/texts.txt` | Most short texts, one in each line |
| `raw-de/long_texts.txt` | Long texts, one in each line |
| `values-de/strings.xml` | A few texts that Android needs itself, each with a name |

This finds the file and line of a text, by its words in your language or in English:

    python3 tools/languages.py find de "words to look for"

Some folders have a code that looks different: `iw` is Hebrew, `in` Indonesian, `b+zh+Hans` simplified and `b+zh+Hant` traditional
Chinese, `b+sr+Latn` Serbian in Latin letters, and `pt-rBR` Brazilian Portuguese.

- In `strings.xml`, change only the words between `>` and `<`, never the `name`.
- Keep `%1$s`, `%2$s`, `%1$d`, `%%` and the like. The app puts a name or number there. You may move them within the sentence.
- `\n` is a line break. Keep as many as there are in English.
- In `strings.xml`, write `\'` for an apostrophe, `\"` for a quotation mark and `&amp;` for &. In the `.txt` files, write these
  characters as they are.
- In the `.txt` files, never add, remove or join lines. The app finds each text by its line number.
- Arabic, Persian, Hebrew and Urdu have invisible marks around values such as "+12 dB", which keep them in the right order.
  Change the words around them, not the values.

Then run this. It finds missing texts and broken placeholders, but it can't judge the language:

    python3 tools/languages.py check

It may also complain about languages you didn't touch, when new English texts haven't been translated yet. That isn't your fault.

## Add a language

1. `python3 tools/languages.py list > texts.txt` writes every English text with a number, such as `12|Save`.
2. Translate what is after the `|`. Keep the numbers.
3. `python3 tools/languages.py add CODE texts.txt` puts them into the app. `CODE` is the code of the language, such as `sk` for Slovak.
4. Add the code to `TAGS` in `app/src/main/kotlin/app/openbooster/Look.kt` and to `app/src/main/res/xml/locales.xml`.
5. Run the check above, and look at the app in your language if you can.

Please add only a language that you speak well. Say in the pull request whether you are a native speaker, whether you
used a machine for a first draft, and whether you have read all of it since.
