// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.os.SystemClock

/** Counts how the app is used, only when the user wants that, and only on this phone. Main thread only. */
object Stats {
    enum class Count(val key: String) {
        STARTS("stat.starts"), SECONDS("stat.seconds"), COOKIES("stat.cookies"), PATS("stat.pats")
    }

    /** None of them asks for more loudness. The names are saved, so keep them. */
    enum class Award(val label: Int, val about: Int, private val count: Count, private val least: Long) {
        FIRST(R.string.award_first, R.string.award_first_about, Count.STARTS, 1),
        REGULAR(R.string.award_regular, R.string.award_regular_about, Count.STARTS, 50),
        HOUR(R.string.award_hour, R.string.award_hour_about, Count.SECONDS, 3600),
        DAY(R.string.award_day, R.string.award_day_about, Count.SECONDS, 24 * 3600),
        COOKIE(R.string.award_cookie, R.string.award_cookie_about, Count.COOKIES, 10),
        FRIEND(R.string.award_friend, R.string.award_friend_about, Count.PATS, 25);

        val earned get() = count(count) >= least
    }

    /** Every award was earned. */
    val complete get() = Award.entries.all { it.earned }

    private var running = false
    private var wasOn = false
    private var countedAt = 0L

    fun start() {
        if (running) return
        running = true
        wasOn = Booster.on
        countedAt = SystemClock.elapsedRealtime()
        Booster.listeners += look
    }

    fun stop() {
        count()
        running = false
        Booster.listeners -= look
    }

    fun forget() = Looks.keep {
        Count.entries.forEach { remove(it.key) }
        remove(AWARDS)
    }

    fun count(of: Count) = Looks.count(of.key)

    fun add(to: Count, amount: Long = 1) {
        if (running && amount > 0) Looks.keep { putLong(to.key, count(to) + amount) }
    }

    private val look: () -> Unit = {
        // Seldom, because this is called for every step of a slider.
        if (Booster.on != wasOn || SystemClock.elapsedRealtime() - countedAt > 60_000) count()
    }

    /** Adds the time since the last look. */
    fun count() {
        if (!running) return
        val now = SystemClock.elapsedRealtime()
        if (wasOn) add(Count.SECONDS, (now - countedAt + 500) / 1000)
        if (Booster.on && !wasOn) add(Count.STARTS)
        countedAt = now
        wasOn = Booster.on
    }

    /** Awards earned since the last call. */
    fun fresh(): List<Award> {
        if (!running) return emptyList()
        val known = Looks.text(AWARDS)?.split(",").orEmpty()
        val new = Award.entries.filter { it.earned && it.name !in known }
        if (new.isNotEmpty()) Looks.keep { putString(AWARDS, (known.filter { it.isNotEmpty() } + new.map { it.name }).joinToString(",")) }
        return new
    }

    private const val AWARDS = "awards"
}
