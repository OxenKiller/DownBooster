// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.LocaleList

/**
 * The translations of the texts in res/values/long.xml. Android keeps its own texts uncompressed, all languages
 * at once, which would take most of the app's size. These are in one compressed file per language instead,
 * read when the first of them is shown.
 */
private object LongTexts {
    /** In the order of the lines in raw/long_texts.txt. After them come the questions and answers. */
    val IDS = intArrayOf(
        R.string.save_hint, R.string.paste_hint, R.string.outputs_hint, R.string.headphone_hint,
        R.string.effect_failed, R.string.effect_taken, R.string.engine_hint, R.string.audible_message,
        R.string.check_hint, R.string.check_comparing, R.string.check_partly, R.string.check_switch,
        R.string.check_nothing, R.string.check_silent, R.string.check_failed, R.string.check_needs_boost,
        R.string.check_needs_speaker, R.string.check_needs_volume, R.string.check_noisy, R.string.check_privacy,
        R.string.method_switched_message, R.string.sorry_message, R.string.report_public, R.string.report_copy_only,
        R.string.floating_hint, R.string.floating_permission, R.string.loud_warning, R.string.wrong_bands,
        R.string.bass_help, R.string.sub_bass_help, R.string.surround_help, R.string.clear_voices_about,
        R.string.no_surround, R.string.no_bass, R.string.memory_hint, R.string.spectrum_hint,
        R.string.spectrum_explanation, R.string.spectrum_no_permission, R.string.spectrum_failed, R.string.source_unpublished,
        R.string.why_audio, R.string.why_service, R.string.why_notifications, R.string.why_microphone,
        R.string.no_internet, R.string.floating_unavailable, R.string.tip_samsung, R.string.tip_xiaomi,
        R.string.tip_oppo, R.string.tip_huawei, R.string.tip_sony, R.string.tip_dolby,
        R.string.tip_other_apps, R.string.tip_battery, R.string.tip_bluetooth, R.string.needs_dnd,
        R.string.keys_explanation, R.string.per_app_hint, R.string.reach_all, R.string.reach_front,
        R.string.reach_players, R.string.access_hint, R.string.panel_hint, R.string.key_panel_hint,
        R.string.key_shortcuts_hint, R.string.sliders_hint, R.string.dual_hint, R.string.dnd_hint,
        R.string.no_setting, R.string.step_hint, R.string.manner_hint, R.string.eq_bands_hint,
        R.string.why_dnd, R.string.why_usage, R.string.why_dump, R.string.vibe_hint,
        R.string.vibe_no_strength, R.string.vibe_missing, R.string.vibe_full, R.string.vibe_scope,
        R.string.voice_hint, R.string.voice_failed, R.string.voice_privacy, R.string.customize_hint,
        R.string.together_hint, R.string.together_all_sure, R.string.together_needs, R.string.together_shizuku,
        R.string.together_warning, R.string.together_failed, R.string.together_computer, R.string.why_shizuku,
        R.string.effect_blocked, R.string.panel_buttons_hint, R.string.group_tools_about, R.string.group_panel_about,
        R.string.group_help_about, R.string.group_eq_more_about, R.string.key_app_hint, R.string.tabs_hint,
        R.string.parts_about, R.string.no_sub_bass, R.string.accent_hint, R.string.customize_eq_hint,
        R.string.exact_panel_about, R.string.exact_page, R.string.color_format, R.string.color_unseen,
        R.string.color_hard, R.string.floating_removed, R.string.floating_hidden, R.string.other_eq,
        R.string.reset_message,
        R.string.devices_none,
        R.string.device_forget,
        R.string.backup_warning,
    )

    private class Lines(val of: LocaleList, val texts: List<String>)

    @Volatile private var last: Lines? = null

    /** Empty in English, whose texts Android has. */
    fun lines(c: Context): List<String> {
        val locales = c.resources.configuration.locales
        last?.let { if (it.of == locales) return it.texts }
        val texts = c.resources.openRawResource(R.raw.long_texts).bufferedReader().useLines { all ->
            all.map { it.replace("\\n", "\n") }.toList()
        }
        last = Lines(locales, texts)
        return texts
    }
}

/** The text [id] in the app's language. Use this rather than getString, which knows the long texts only in English. */
fun Context.say(id: Int): String {
    val at = LongTexts.IDS.indexOf(id)
    return (if (at < 0) null else LongTexts.lines(this).getOrNull(at)) ?: getString(id)
}

fun Context.say(id: Int, vararg values: Any?): String = say(id).format(resources.configuration.locales[0], *values)

/** Questions, each followed by its answer. */
fun Context.questions(): List<String> =
    LongTexts.lines(this).drop(LongTexts.IDS.size).ifEmpty { resources.getStringArray(R.array.faq).toList() }
