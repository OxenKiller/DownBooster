# Accessibility

DownBooster should be usable by everybody. This page says what was done, what was really tested, and what is
missing. It doesn't claim to meet a standard such as WCAG, because nobody has checked that.

## What is there

- Buttons, dials and sliders have names, and dials and sliders tell a screen reader their value and let it change them
- The equalizer curve and the vibration pattern, which are drawn with a finger, also have buttons that do the same
- The floating button offers louder, quieter, hide and turn off as actions for screen readers
- Text up to 200% of the normal size: checked on an emulator, also on small screens
- Languages written from right to left
- Light, dark and system themes, and your own colors. The app warns about colors that are hard to read and refuses
  those that would be invisible
- Vibration can be made weaker, stronger or switched off

## Known gaps

- **TalkBack has not been tried by anybody who uses it.** A check found no controls without a name, but that
  doesn't show whether the app is pleasant, or even possible, to use without seeing it.
- Switch Access, Voice Access, a keyboard and braille displays were not tried.
- Moving parts by dragging in **Arrange the tabs and the Boost page** and in the panel was not checked with a screen reader.
- The spectrum bars are only a picture, without a description of the sound.
- There is no record of the ready-made themes being checked against a contrast standard.
- The translations, including the names that a screen reader speaks, were not checked by native speakers.

## Tell us

Something is in your way? [Open an issue](https://github.com/OxenKiller/DownBooster/issues/new?template=bug.yml) and name the
screen and the aid you use, such as TalkBack. A sentence is enough. Issues are public, so leave out anything private,
your health included.
