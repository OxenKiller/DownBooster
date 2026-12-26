# Beta versions

How early versions would work with [Obtainium](https://github.com/ImranR98/Obtainium), an app that gets updates straight from
GitHub. **There are no beta versions yet.** This describes the plan.

## For users

Everybody else keeps getting only finished versions: a beta is marked as a "pre-release" on GitHub, and both the
link to the latest version and Obtainium's normal setting skip those.

To get betas, open DownBooster in Obtainium, edit its settings and turn on **Include prereleases**. The name may differ
in other versions of Obtainium. Before the first one, use **Save all settings** in the app if your version has it.

- **To stop,** turn that setting off again. You stay on the beta until a newer finished version comes out.
- **Going back at once** means uninstalling the beta, because Android doesn't install an older version over a newer
  one. That deletes your settings, presets and recordings, so export them first. A file of all settings from a beta may not suit an older version.
- A beta is signed with the same key as every release, so [check your download](../README.md#check-your-download) works the same way.
- Expect mistakes. Start low, and [report](https://github.com/OxenKiller/DownBooster/issues) what you find, with the full version.

## For whoever publishes one

| | Finished | Beta |
| --- | --- | --- |
| `versionName` | `4.9` | `4.9-beta1` |
| Tag | `v4.9` | `v4.9-beta1` |
| `versionCode` | One more than any version before it | The same |
| File | `DownBooster-4.9.apk` | `DownBooster-4.9-beta1.apk` |
| On GitHub | Latest release | Pre-release, never "latest" |

- The `versionCode` always rises, betas included. If 33 and 34 were betas, the finished version is 35 or higher. Otherwise
  Android refuses to install it over the beta.
- The version in the app and the tag must match, or Obtainium may offer the same update again and again.
- Add one `.apk` and its `SHA256SUMS`, as always. Obtainium asks which file to use if there are several.
- The same key, the same `tools/privacy.sh`, and the same safety rules as a finished version. A beta may be unfinished, but never suddenly loud.
- The notes say what is new, what is untested, and how to go back.
- Publish the finished version soon after its last beta. Those who left the betas are waiting for it.

With GitHub's command line tool, the difference is `--prerelease` instead of `--latest`:

    gh release create v4.9-beta1 DownBooster-4.9-beta1.apk SHA256SUMS --prerelease --title "DownBooster 4.9 beta 1" --notes-file notes.md

Try it first with a phone or emulator that has the last finished version: install the beta over it, then the next finished version over
the beta, and check that the settings survive both.
