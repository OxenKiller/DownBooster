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
        R.string.why_dnd, R.string.why_dump, R.string.vibe_hint, R.string.vibe_no_strength,
        R.string.vibe_missing, R.string.vibe_full, R.string.vibe_scope, R.string.voice_hint,
        R.string.voice_failed, R.string.voice_privacy, R.string.customize_hint, R.string.together_hint,
        R.string.together_all_sure, R.string.together_needs, R.string.together_shizuku, R.string.together_warning,
        R.string.together_failed, R.string.together_computer, R.string.why_shizuku, R.string.effect_blocked,
        R.string.panel_buttons_hint, R.string.group_panel_about, R.string.group_help_about, R.string.group_eq_more_about,
        R.string.key_app_hint, R.string.tabs_hint, R.string.parts_about, R.string.no_sub_bass,
        R.string.accent_hint, R.string.customize_eq_hint, R.string.exact_panel_about, R.string.exact_page,
        R.string.color_format, R.string.color_unseen, R.string.color_hard, R.string.floating_removed,
        R.string.floating_hidden, R.string.other_eq, R.string.reset_message, R.string.devices_none,
        R.string.device_forget, R.string.backup_warning, R.string.voices_on_eq, R.string.preset_none,
        R.string.preset_cycle_hint, R.string.matched, R.string.matched_hint, R.string.matched_cant,
        R.string.motion_missing, R.string.shake_muted, R.string.quick_edit_hint, R.string.confirm_off_hint,
        R.string.float_double_hint, R.string.float_swipe_hint, R.string.float_per_app_hint, R.string.float_per_app_access,
        R.string.why_usage_places, R.string.note_lock_hint, R.string.note_buttons_hint, R.string.note_full,
        R.string.tile_hint, R.string.widget_hint, R.string.shake_hint, R.string.face_hint,
        R.string.key_both_hint, R.string.panel_eq_hint, R.string.panel_lock_hint, R.string.panel_time_hint,
        R.string.side_hint, R.string.side_copy_hint, R.string.side_copy_sure, R.string.timer_song_hint,
        R.string.song_access_why, R.string.zone_rumble_more, R.string.zone_rumble_less, R.string.zone_punch_more,
        R.string.zone_punch_less, R.string.zone_body_more, R.string.zone_body_less, R.string.zone_clarity_more,
        R.string.zone_clarity_less, R.string.zone_sparkle_more, R.string.zone_sparkle_less, R.string.explain_flat,
        R.string.explain_more, R.string.warn_deep, R.string.warn_strong, R.string.warn_jump,
        R.string.band_locked, R.string.recent_none, R.string.ears_about, R.string.filters_unread,
        R.string.correction_about, R.string.correction_device, R.string.correction_socket, R.string.correction_speaker,
        R.string.correction_state, R.string.correction_unreadable, R.string.correction_where, R.string.points_about,
        R.string.points_bass, R.string.points_shown, R.string.points_level_about, R.string.guided_open,
        R.string.guided_hint, R.string.guided_no_music, R.string.guided_nothing, R.string.guided_hear_before,
        R.string.guided_hear_after, R.string.guided_better, R.string.guided_clear_voices, R.string.boomy_about,
        R.string.muddy_about, R.string.weak_bass_about, R.string.quiet_voices_about, R.string.thin_about,
        R.string.nasal_about, R.string.sharp_about, R.string.hissing_about, R.string.dull_about,
        R.string.easier_about, R.string.safe_meters_hint, R.string.control_size_hint, R.string.one_handed_hint,
        R.string.columns_hint, R.string.swipe_tabs_hint, R.string.keyboard_hint, R.string.pair_about,
        R.string.theme_picture_hint, R.string.theme_file_hint, R.string.theme_replace, R.string.touches_about,
        R.string.app_icon_hint, R.string.lizard_hint, R.string.seasons_hint, R.string.spectrum_style_hint,
        R.string.eleven_hint, R.string.knob_sound_hint, R.string.stats_hint, R.string.surprises_hint,
        R.string.loading_joke, R.string.haiku_hint, R.string.go_listen_text, R.string.credits_text,
        R.string.preset_tv_about, R.string.preset_footsteps_about, R.string.preset_rain_about, R.string.preset_quiet_room_about,
        R.string.preset_cup_about, R.string.preset_face_down_about, R.string.preset_thick_case_about, R.string.preset_elevator_about,
        R.string.preset_nothing_found, R.string.preset_hold_off, R.string.preset_extras_on, R.string.preset_save_extras,
        R.string.preset_from_text_hint, R.string.preset_text_failed, R.string.preset_match_hint, R.string.preset_share_hint,
        R.string.preset_share_long, R.string.preset_import_hint, R.string.preset_help_text, R.string.rules_hint,
        R.string.why_nothing, R.string.why_yourself, R.string.why_volume, R.string.scenes_about,
        R.string.scene_hint, R.string.scene_delete, R.string.scene_less, R.string.volume_refused,
        R.string.scene_car_about, R.string.scene_lecture_about, R.string.scene_audiobook_about, R.string.scene_classical_about,
        R.string.scene_party_about, R.string.scene_whisper_about, R.string.scene_hearing_about, R.string.rules_order,
        R.string.rules_limits, R.string.rule_needs_usage, R.string.time_same, R.string.timed_hint,
        R.string.guest_hint, R.string.habits_about, R.string.call_pause_hint, R.string.volume_boost_hint,
        R.string.listen_hint, R.string.no_notifications, R.string.listen_text, R.string.idle_text,
        R.string.limits_hint, R.string.child_hint, R.string.pin_new_about, R.string.pin_different,
        R.string.stopped_child, R.string.stopped_device, R.string.devices_hint, R.string.device_merge_sure,
        R.string.new_devices_hint, R.string.commands_hint, R.string.commands_help, R.string.commands_new_key,
        R.string.command_failed, R.string.command_key_wrong, R.string.group_tools_about, R.string.whats_new_text,
        R.string.hold_hint, R.string.group_safe_about, R.string.changed_hint, R.string.changed_none,
        R.string.help_max_boost, R.string.help_bass_intensity, R.string.help_loud_ask, R.string.help_vibration,
        R.string.help_high_contrast, R.string.help_percent_first, R.string.help_player, R.string.help_eq_size,
        R.string.help_panel_look, R.string.simple_hint, R.string.calm_hint, R.string.no_sound_hint,
        R.string.no_sound_fine, R.string.ns_manner, R.string.ns_dnd, R.string.ns_call,
        R.string.ns_bluetooth, R.string.ns_wired, R.string.ns_app, R.string.ns_left_only,
        R.string.ns_right_only, R.string.ns_mono, R.string.ns_phone_balance, R.string.ns_eq,
        R.string.ns_method, R.string.ns_paused, R.string.ns_off, R.string.hum_hint,
        R.string.hum_failed, R.string.no_sound_restart, R.string.fix_hint, R.string.fix_off,
        R.string.fix_done, R.string.fix_good, R.string.fix_bad, R.string.crash_hint,
        R.string.safe_start_text, R.string.copies_hint, R.string.copies_none, R.string.copy_failed,
        R.string.password_hint, R.string.password_differs, R.string.password_lost, R.string.part_sound,
        R.string.restore_hint, R.string.restore_none, R.string.curve_other_device, R.string.phone_updated_text,
        R.string.first_1, R.string.first_2, R.string.first_3, R.string.guide_text,
        R.string.easy_setup_hint, R.string.easy_proposal, R.string.easy_right_quieter, R.string.easy_left_quieter,
        R.string.easy_better_text, R.string.one_side_text, R.string.rest_hint, R.string.shape_hint,
        R.string.shape_eq_off, R.string.shape_missing, R.string.shape_refused, R.string.shape_reset_sure,
        R.string.shape_level_off_about, R.string.shape_level_voices_light_about, R.string.shape_level_voices_strong_about, R.string.shape_level_speech_about,
        R.string.shape_level_movie_about, R.string.shape_level_steady_about, R.string.shape_level_quiet_about, R.string.shape_soften_about,
        R.string.shape_tone_about, R.string.shape_tilt_about, R.string.shape_body_about, R.string.shape_air_about,
        R.string.shape_cleanup_about, R.string.shape_bass_about, R.string.shape_tight_about, R.string.shape_bass_hz_about,
        R.string.shape_ease_bass_about, R.string.shape_fuller_about, R.string.shape_wide_hint, R.string.shape_slow_rise_about,
        R.string.shape_rest_about, R.string.shape_limiter_about, R.string.shape_headroom_about, R.string.shape_expert_about,
        R.string.shape_attack_about, R.string.shape_values_none, R.string.shape_values_frame, R.string.shape_values_line,
        R.string.tools_hint, R.string.tools_failed, R.string.tools_test_failed, R.string.tools_room,
        R.string.tools_listening, R.string.tools_unclear, R.string.tools_too_loud, R.string.tools_sides_about,
        R.string.tools_sides_hint, R.string.tools_mono_hint, R.string.tools_tone_about, R.string.tools_tone_steady_about,
        R.string.tools_tone_sweep_about, R.string.tools_tone_deep_about, R.string.tools_tone_rattle_about, R.string.tools_tone_water_about,
        R.string.tools_limit_about, R.string.tools_limit_hint, R.string.tools_limit_found, R.string.tools_limit_above,
        R.string.tools_limit_none, R.string.tools_limit_used, R.string.tools_speaker_about, R.string.tools_speaker_hint,
        R.string.tools_speaker_done, R.string.tools_privacy, R.string.tools_hearing_about, R.string.tools_hearing_hint,
        R.string.tools_hearing_early, R.string.tools_hearing_done, R.string.tools_hearing_unsure, R.string.tools_clips_about,
        R.string.tools_clips_hint, R.string.tools_clips_ask_about, R.string.tools_clips_done, R.string.tools_delay_about,
        R.string.tools_delay_hint, R.string.tools_delay_needs, R.string.tools_delay_second, R.string.tools_delay_result,
        R.string.tools_delay_unclear, R.string.tools_eye_hint, R.string.tools_listen_about, R.string.tools_listen_hint,
        R.string.tools_compare_hint, R.string.tools_compare_none, R.string.tools_compare_line, R.string.tools_quiz_about,
        R.string.tools_quiz_hint, R.string.tools_practice_about, R.string.tools_practice_hint, R.string.tools_tuning_hint,
        R.string.tools_synth_hint, R.string.tools_noise_about, R.string.tools_noise_hint, R.string.tools_output_about,
        R.string.tools_output_hint, R.string.voice_trim_hint, R.string.beat_hint, R.string.curve_again_about,
        R.string.move_hint, R.string.move_scan, R.string.move_long, R.string.move_wrong,
        R.string.birthday,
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
