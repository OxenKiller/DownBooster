// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

/** The headings that ready-made presets are listed under. */
enum class Shelf(val label: Int) {
    MUSIC(R.string.preset_shelf_music),
    LISTENING(R.string.preset_shelf_listening),
    PLACES(R.string.preset_shelf_places),
    EFFECTS(R.string.preset_shelf_effects),
    FUN(R.string.preset_shelf_fun),
}

/** Our own preset. [key] is how its details are saved, so it must never change. */
class Ready(val key: String, val shelf: Shelf, val name: Int, val about: Int, private vararg val db: Int) {
    fun curve(bands: EqBands) = Eq.fit(HZ.zip(db.map { it.toFloat() }), bands)

    companion object {
        private val HZ = listOf(40f, 100f, 250f, 600f, 1500f, 4000f, 8000f, 14000f)

        /** Those beyond R.array.eq_presets. They are starting points worked out by reasoning, not by listening or measuring. */
        val ALL = listOf(
            Ready("podcast", Shelf.LISTENING, R.string.preset_podcast, R.string.preset_podcast_about, -8, -4, 0, 1, 3, 3, 0, -3),
            Ready("audiobook", Shelf.LISTENING, R.string.preset_audiobook, R.string.preset_audiobook_about, -8, -3, 1, 2, 2, 0, -3, -5),
            Ready("movie", Shelf.LISTENING, R.string.preset_movie, R.string.preset_movie_about, 4, 2, -1, 0, 3, 3, 1, 1),
            Ready("tv", Shelf.LISTENING, R.string.preset_tv, R.string.preset_tv_about, -5, -3, -1, 1, 4, 4, 1, -1),
            Ready("game", Shelf.LISTENING, R.string.preset_game, R.string.preset_game_about, 3, 2, -1, 0, 2, 4, 3, 1),
            Ready("footsteps", Shelf.LISTENING, R.string.preset_footsteps, R.string.preset_footsteps_about, -8, -5, 0, 1, 4, 6, 4, 0),
            Ready("rain", Shelf.LISTENING, R.string.preset_rain, R.string.preset_rain_about, 1, 2, 2, 0, -2, -4, -6, -8),

            Ready("car", Shelf.PLACES, R.string.preset_car, R.string.preset_car_about, 3, 1, -2, 0, 2, 3, 2, 2),
            Ready("outdoor", Shelf.PLACES, R.string.preset_outdoor, R.string.preset_outdoor_about, -3, 0, 1, 2, 4, 4, 2, 0),
            Ready("shower", Shelf.PLACES, R.string.preset_shower, R.string.preset_shower_about, -8, -4, 1, 4, 5, 2, -2, -4),
            Ready("quiet_room", Shelf.PLACES, R.string.preset_quiet_room, R.string.preset_quiet_room_about, 2, 1, 0, 0, -1, -2, -2, -2),
            Ready("cup", Shelf.PLACES, R.string.preset_cup, R.string.preset_cup_about, 0, 0, -3, -5, -2, 3, 5, 4),
            Ready("face_down", Shelf.PLACES, R.string.preset_face_down, R.string.preset_face_down_about, 0, 0, -2, -1, 2, 5, 6, 5),
            Ready("thick_case", Shelf.PLACES, R.string.preset_thick_case, R.string.preset_thick_case_about, 0, 0, -1, 0, 1, 4, 5, 5),
            Ready("small_speaker", Shelf.PLACES, R.string.preset_small_speaker, R.string.preset_small_speaker_about, -8, 2, 2, -1, 0, 2, 2, 1),

            Ready("old_radio", Shelf.EFFECTS, R.string.preset_old_radio, R.string.preset_old_radio_about, -15, -15, -6, 3, 5, -4, -15, -15),
            Ready("next_room", Shelf.EFFECTS, R.string.preset_next_room, R.string.preset_next_room_about, 1, 2, 0, -5, -11, -15, -15, -15),
            Ready("underwater", Shelf.EFFECTS, R.string.preset_underwater, R.string.preset_underwater_about, 0, 1, 2, -9, -15, -15, -15, -15),

            Ready("dad", Shelf.FUN, R.string.preset_dad, R.string.preset_dad_about, -9, -8, -7, -6, -6, -8, -10, -10),
            Ready("librarian", Shelf.FUN, R.string.preset_librarian, R.string.preset_librarian_about, -15, -14, -13, -12, -12, -12, -14, -15),
            Ready("elevator", Shelf.FUN, R.string.preset_elevator, R.string.preset_elevator_about, -12, -7, 0, 2, 1, -3, -8, -12),
            Ready("mercury", Shelf.FUN, R.string.preset_mercury, R.string.preset_planet_about, -6, -5, -3, 0, 2, 4, 5, 5),
            Ready("venus", Shelf.FUN, R.string.preset_venus, R.string.preset_planet_about, 2, 4, 4, 2, 0, -3, -6, -8),
            Ready("earth", Shelf.FUN, R.string.preset_earth, R.string.preset_planet_about, 1, 1, 0, 0, 1, 1, 0, 1),
            Ready("mars", Shelf.FUN, R.string.preset_mars, R.string.preset_planet_about, -3, 0, 2, 1, -2, -5, -8, -10),
            Ready("jupiter", Shelf.FUN, R.string.preset_jupiter, R.string.preset_planet_about, 7, 6, 3, 0, -1, -1, 0, 1),
            Ready("saturn", Shelf.FUN, R.string.preset_saturn, R.string.preset_planet_about, 4, 2, -2, 2, -2, 2, 4, 3),
            Ready("uranus", Shelf.FUN, R.string.preset_uranus, R.string.preset_planet_about, 0, -3, 3, -3, 3, -3, 3, 0),
            Ready("neptune", Shelf.FUN, R.string.preset_neptune, R.string.preset_planet_about, 5, 3, 0, -3, -4, -4, -3, -1),
        )
    }
}

/** Pictures to choose from. Saved by name. */
enum class PresetIcon(val image: Int, val label: Int) {
    HEADPHONES(R.drawable.ic_p_headphones, R.string.preset_icon_headphones),
    SPEAKER(R.drawable.ic_p_speaker, R.string.preset_icon_speaker),
    MUSIC(R.drawable.ic_media, R.string.preset_icon_music),
    FILM(R.drawable.ic_p_film, R.string.preset_icon_film),
    BOOK(R.drawable.ic_p_book, R.string.preset_icon_book),
    GAME(R.drawable.ic_p_game, R.string.preset_icon_game),
    CAR(R.drawable.ic_p_car, R.string.preset_icon_car),
    HOME(R.drawable.ic_p_home, R.string.preset_icon_home),
    MOON(R.drawable.ic_p_moon, R.string.preset_icon_moon),
    HEART(R.drawable.ic_p_heart, R.string.preset_icon_heart),
}

/** Colors to choose from, all readable on dark and light. The first stands for the theme's own. */
enum class PresetColor(val color: Int, val label: Int) {
    THEME(0, R.string.preset_color_theme),
    RED(0xFFE5484D.toInt(), R.string.preset_color_red),
    ORANGE(0xFFE07A1F.toInt(), R.string.preset_color_orange),
    YELLOW(0xFFB8900A.toInt(), R.string.preset_color_yellow),
    GREEN(0xFF3E9B4F.toInt(), R.string.preset_color_green),
    BLUE(0xFF3F85E0.toInt(), R.string.preset_color_blue),
    PURPLE(0xFF9B6BDF.toInt(), R.string.preset_color_purple),
    PINK(0xFFDB5A97.toInt(), R.string.preset_color_pink),
}
