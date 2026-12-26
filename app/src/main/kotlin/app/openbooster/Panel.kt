// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * The sliders that open above other apps, from the floating button or the volume keys.
 * [type] is the kind of window that the caller is allowed to show.
 */
class Panel(private val base: Context, private val type: Int, private val onHide: () -> Unit = {}) {
    private val audio = base.getSystemService(AudioManager::class.java)
    private val windows = base.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val hideLater = Runnable { hide() }
    private val listener = NextFrame(::refresh)
    private val volumes = VolumeObserver(handler, ::refresh)
    private var context: Context = base
    /** The theme that it was made with. */
    private var look = ""
    private var view: View? = null
    private var built = emptyList<Any>()
    private var autoHide = 0L
    private val bars = mutableListOf<LevelBar>()
    private val updates = mutableListOf<() -> Unit>()
    private val columns = mutableListOf<Pair<Slot, View>>()
    /** True while something is being dragged to another place. */
    private var moving = false

    val showing get() = view != null

    /** The app that the volume keys are changing. It is always shown, and first. */
    var focus: String? = null

    /** Shows the panel at the chosen side, or at [left] or right if the user left that open. */
    @SuppressLint("RtlHardcoded") // The user chooses the side as it is seen.
    fun show(left: Boolean, hideAfter: Long = 0) {
        autoHide = if (Controls.panelSeconds > 0) longEnough(Controls.panelSeconds * 1000) else hideAfter
        if (view != null) {
            refresh()
            return stayOpen()
        }
        context = Theme.wrap(base, Part.Place.PANEL)
        val onLeft = when (Options.panelSide) { LEFT -> true; RIGHT -> false; else -> left }
        val place = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or if (onLeft) Gravity.LEFT else Gravity.RIGHT
            title = context.say(R.fraction.panel)
            windowAnimations = if (Stillness.wanted()) 0 else if (onLeft) R.style.PanelLeftMotion else R.style.PanelRightMotion
        }
        val frame = Frame(context)
        try {
            windows.addView(frame, place)
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Panel refused", e) // Permission removed just now.
            return onHide()
        }
        view = frame
        built = emptyList()
        Booster.listeners += listener
        base.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumes)
        refresh()
        stayOpen()
    }

    /** The panel as a view to place on a page of our own, instead of above other apps. Keep it current with [refresh]. */
    fun embed(): View {
        context = Theme.wrap(base, Part.Place.PANEL)
        val frame = Frame(context)
        view = frame
        refresh()
        return frame
    }

    fun hide() {
        val old = view ?: return
        view = null
        handler.removeCallbacks(hideLater)
        Booster.listeners -= listener
        listener.cancel()
        base.contentResolver.unregisterContentObserver(volumes)
        volumes.cancel()
        moving = false // Or the next one would stay empty, if this closes while something is being dragged.
        bars.clear()
        updates.clear()
        columns.clear()
        windows.removeView(old)
        onHide()
    }

    /** Some people have asked Android for more time to reach things. */
    private fun longEnough(ms: Int): Long = if (Build.VERSION.SDK_INT < 29) ms.toLong()
    else base.getSystemService(AccessibilityManager::class.java)
        .getRecommendedTimeoutMillis(ms, AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()

    private fun stayOpen() {
        handler.removeCallbacks(hideLater)
        if (autoHide > 0) handler.postDelayed(hideLater, autoHide)
    }

    /** Closes the panel on a touch elsewhere, which also reaches the app below. */
    private inner class Frame(c: Context) : FrameLayout(c) {
        /** Any finger on the panel, such as one drawing a curve. */
        var touched = false
            private set

        init {
            background = PanelLook(c)
            val space = dp(PanelLook.GLOW + 8)
            setPadding(space, space, space, space)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                handler.post(hideLater)
                return true
            }
            touched = event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
            if (touched) handler.removeCallbacks(hideLater) else stayOpen()
            return super.dispatchTouchEvent(event)
        }
    }

    fun refresh() {
        val frame = view as Frame? ?: return
        val apps = if (Slot.APPS in Options.slots && Booster.perApp) shownApps() else listOfNotNull(focus)
        dual = dualApp(apps)
        if (look != Theme.key(base)) { // The theme was changed, perhaps with the button here.
            look = Theme.key(base)
            context = Theme.wrap(base, Part.Place.PANEL)
            frame.background = PanelLook(context)
        }
        val wanted = listOf(Options.slots, Options.buttons, apps, dual ?: "", Booster.perApp, Options.panelColor, Options.panelSize, focus ?: "",
            Controls.panelLocked, Controls.panelEq && Booster.eqBands != null, look, Looks.lizard)
        // Rebuilding would take the slider away from under the finger.
        if (wanted != built && !moving && bars.none { it.held } && !frame.touched) {
            built = wanted
            bars.clear()
            updates.clear()
            columns.clear()
            frame.removeAllViews()
            frame.addView(build(apps))
        }
        updates.forEach { it() }
        frame.invalidate() // The light and texture may have changed.
    }

    /** Apps heard now, and those with a volume of their own. */
    private fun shownApps() = (listOfNotNull(focus) + Booster.playing + Booster.apps.filterValues { it.volume < 100 }.keys).distinct().take(8)

    /** The app whose own volume is shown beside the media volume. */
    private var dual: String? = null

    /** Leaves out [shown], the apps that already have a slider, so that none appears twice. */
    private fun dualApp(shown: List<String>) = if (!Options.dualSlider || !Booster.perApp || Slot.MEDIA !in Options.slots) null
    else Booster.playing.firstOrNull { it !in shown && Booster.choiceFor(it).volume < 100 }

    private fun build(apps: List<String>): View {
        val row = LinearLayout(context)
        for (slot in Options.slots) when (slot) {
            Slot.BOOST -> columns += slot to boost()
            Slot.APPS -> apps.forEach { columns += slot to app(it) }
            else -> columns += slot to volume(slot, slot.stream ?: continue)
        }
        if (Slot.APPS !in Options.slots) apps.forEach { row.addView(app(it)) }
        for ((slot, column) in columns) {
            row.addView(column)
            movable(column.findViewById(R.id.icon), column, slot, columns, { Options.slots }) { Options.slots = it }
        }
        val all = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        all.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
        if (Looks.lizard) addLizard(all)
        if (Controls.panelEq && Booster.eqBands != null) addEqualizer(all)
        val buttons = LinearLayout(context).apply { isBaselineAligned = false }
        val choices = Options.buttons.map { button ->
            button to action(button.label) {
                when (button) {
                    PanelButton.APPS -> open(AppsActivity::class.java)
                    PanelButton.OPEN -> open(HomeActivity::class.java)
                    PanelButton.CLOSE -> hide()
                    PanelButton.OFF -> {
                        hide()
                        TurnOff.ask(base)
                    }
                    PanelButton.PRESET -> QuickPresets.step(base)
                    PanelButton.TOO_LOUD -> QuickAction.tooLoud(base)
                    PanelButton.CANT_HEAR -> QuickAction.cantHear(base)
                    PanelButton.COMPARE -> Unit // Held instead.
                    PanelButton.THEME -> nextTheme()
                }
            }
        }
        for ((button, view) in choices) {
            buttons.addView(view)
            if (button == PanelButton.COMPARE) Matched.attach(view) // Holding it must not drag it away.
            else movable(view, view, button, choices, { Options.buttons }) { Options.buttons = it }
        }
        choices.find { it.first == PanelButton.CANT_HEAR }?.second?.let { button ->
            updates += { button.isSelected = Booster.on && Booster.sound.clearVoices && Booster.sound.eqOn }
        }
        all.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(buttons)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        return all
    }

    /** With headphones on, as it runs the desk here. */
    private fun addLizard(all: LinearLayout) {
        val lizard = LizardView(context, 34, music = true)
        all.addView(lizard, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        updates += { lizard.show(Booster.on && !Booster.bypassed, Booster.sound.boost / Booster.maxBoost, false) }
    }

    /** The curve to draw on, with a button for the next preset. */
    private fun addEqualizer(all: LinearLayout) {
        val scale = SCALES[Options.panelSize.coerceIn(SCALES.indices)]
        val curve = EqView(context, null).apply {
            // Too small for screen readers, which have better controls on the Equalizer page.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            onDraw = { QuickAction.set(base, Booster.sound.copy(eq = it)) }
        }
        updates += {
            Booster.eqBands?.let { bands ->
                if (curve.bands.hz != bands.hz) curve.bands = bands
                val eq = Booster.sound.eq.takeIf { it.size == bands.hz.size } ?: List(bands.hz.size) { 0f }
                if (curve.gains != eq) curve.gains = eq
            }
            curve.isEnabled = Booster.sound.eqOn
            curve.alpha = if (curve.isEnabled) 1f else 0.4f
        }
        val preset = action(R.fraction.next_preset) { QuickPresets.step(base) }
        preset.countEveryTap()
        updates += {
            preset.text = QuickPresets.current(context)
            preset.contentDescription = context.say(R.string.setting, context.say(R.fraction.next_preset), preset.text)
        }
        all.addView(curve, LinearLayout.LayoutParams(dp((220 * scale).toInt()), dp((110 * scale).toInt())).apply {
            topMargin = dp(8)
            gravity = Gravity.CENTER_HORIZONTAL
        })
        all.addView(preset, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    /** Goes on to the next theme. The panel then changes by itself. */
    private fun nextTheme() {
        val all = Theme.entries.filter { it.available && (it != Theme.OWN || Theme.hasOwn(base)) }
        val next = all[(all.indexOf(Theme.chosen(base)) + 1) % all.size]
        Theme.choose(base, next)
        QuickAction.tell(base, next.label)
        BoosterWidget.refresh(base)
        Booster.refresh()
    }

    /**
     * Lets the user hold [handle] and drag [view] sideways to another place among [shown]. The
     * settings page does the same with buttons, for screen readers.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun <T> movable(handle: View, view: View, item: T, shown: List<Pair<T, View>>, order: () -> List<T>, set: (List<T>) -> Unit) {
        if (Controls.panelLocked) return handle.countEveryTap()
        var from = 0f
        var dragging = false
        handle.setOnLongClickListener {
            dragging = true
            moving = true
            view.alpha = 0.7f
            view.translationZ = dp(8).toFloat()
            handle.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            handle.parent.requestDisallowInterceptTouchEvent(true)
            true
        }
        val taps = EveryTap() // This listener takes the place of countEveryTap's.
        handle.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) from = event.rawX
            if (!dragging) {
                taps.see(v, event)
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> view.translationX = event.rawX - from
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    moving = false
                    val at = view.x + view.width / 2
                    val fromRight = (view.parent as View).layoutDirection == View.LAYOUT_DIRECTION_RTL
                    // The first one beyond the place where it was dropped comes after it.
                    val next = shown.firstOrNull { (other, its) -> other != item && (its.x + its.width / 2 > at) != fromRight }?.first
                    view.translationX = 0f
                    view.translationZ = 0f
                    view.alpha = 1f
                    handle.isPressed = false
                    val new = order().toMutableList()
                    new.remove(item)
                    new.add(if (next == null) new.size else new.indexOf(next), item)
                    if (event.actionMasked == MotionEvent.ACTION_UP && new != order()) set(new) else refresh()
                }
            }
            true
        }
    }

    private fun boost(): View {
        val max = Booster.maxBoost * 2
        var wanted = 0
        return column(
            context.say(R.fraction.boost), context.getDrawable(R.drawable.ic_boost), true,
            iconHint = context.say(R.string.pause_boost),
            onIcon = { if (Booster.on) Booster.compare(!Booster.bypassed) else Booster.start(base) },
            onRelease = {
                if (wanted / 2f > Booster.sound.boost && !RuleGuard.stops(context, wanted / 2f)) Toast.makeText(context, context.say(R.string.open_for_more), Toast.LENGTH_SHORT).show()
            },
            onSlide = {
                wanted = it
                Booster.setBoost(base, it / 2f)
            },
        ) { bar ->
            bar.max = max
            bar.value = Math.round(Booster.sound.boost * 2)
            bar.lit = Booster.on && !Booster.bypassed
            bar.text = context.boostTexts(Booster.sound.boost).first
        }
    }

    private fun volume(slot: Slot, stream: Int): View {
        return column(
            context.say(slot.label), context.getDrawable(slot.icon), true, slim = dual.takeIf { slot == Slot.MEDIA },
            onSlide = { setVolume(stream, it) },
        ) { bar ->
            bar.min = audio.getStreamMinVolume(stream)
            bar.max = audio.getStreamMaxVolume(stream)
            bar.value = audio.getStreamVolume(stream)
            bar.isEnabled = !audio.isVolumeFixed
            bar.text = bar.value.toString()
        }
    }

    private fun app(app: String): View {
        val name = Apps.name(context, app)
        return column(
            name, Apps.icon(context, app), false,
            iconHint = context.say(R.string.boost_app, name),
            onIcon = { Booster.choiceFor(app).let { Booster.choose(app, it.copy(boost = !it.boost)) } },
            onSlide = { Booster.choose(app, Booster.choiceFor(app).copy(volume = it)) },
        ) { bar ->
            val choice = Booster.choiceFor(app)
            bar.value = choice.volume
            bar.lit = choice.boost
            bar.text = context.say(R.string.percent, choice.volume)
        }
    }

    /** One slider with its icon and name. [slim] is an app whose own volume goes beside it. */
    private fun column(
        name: String, icon: Drawable?, tint: Boolean, slim: String? = null, iconHint: String? = null, onIcon: (() -> Unit)? = null,
        onRelease: () -> Unit = {}, onSlide: (Int) -> Unit, update: (LevelBar) -> Unit,
    ): View {
        val scale = SCALES[Options.panelSize.coerceIn(SCALES.indices)]
        val height = minOf(dp((190 * scale).toInt()), context.resources.displayMetrics.heightPixels - dp(200)).coerceAtLeast(dp(80))
        fun bar(label: String, width: Int, slide: (Int) -> Unit, released: () -> Unit, bring: (LevelBar) -> Unit) =
            LevelBar(context, PanelLook.accent(context)).apply {
                contentDescription = label
                this.onSlide = slide
                this.onRelease = {
                    released()
                    refresh() // What had to wait while the finger was down.
                }
                layoutParams = LinearLayout.LayoutParams(dp((width * scale).toInt()), height).apply { setMargins(dp(3), 0, dp(3), 0) }
                bars += this
                updates += { bring(this) }
            }
        val sliders = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(bar(name, 50, onSlide, onRelease, update))
            if (slim != null) addView(bar(Apps.name(context, slim), 22, { Booster.choose(slim, Booster.choiceFor(slim).copy(volume = it)) }, {}) {
                val volume = Booster.choiceFor(slim).volume
                it.value = volume
                it.text = context.say(R.string.percent, volume)
            })
        }
        val picture = ImageButton(context, null, android.R.attr.borderlessButtonStyle).apply {
            id = R.id.icon
            setImageDrawable(icon?.mutate())
            if (tint) setColorFilter(context.themeColor(R.attr.obText))
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            if (onIcon == null) {
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            } else {
                contentDescription = iconHint
                setOnClickListener { onIcon() }
                countEveryTap()
            }
        }
        val label = TextView(context).apply {
            text = name
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            shrinkToFit(11)
            setTextColor(context.themeColor(R.attr.obTextDim))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // The slider says it.
            layoutParams = LinearLayout.LayoutParams(dp(maxOf(56, (56 * scale).toInt())), dp(18))
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // Without this, two sliders side by side are squeezed to the width of the name.
            addView(sliders, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(picture)
            addView(label)
        }
    }

    private fun action(label: Int, action: () -> Unit) = Button(context, null, 0, R.style.Quick).apply {
        text = context.say(label)
        maxLines = 1
        setPadding(dp(6), 0, dp(6), 0)
        setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE) // The panel grows with long words instead.
        textSize = 10f
        minWidth = 0
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)).apply { setMargins(dp(2), 0, dp(2), 0) }
        minimumWidth = dp(36)
    }

    /** Some languages need long words where there is little room. */
    private fun TextView.shrinkToFit(largest: Int) =
        setAutoSizeTextTypeUniformWithConfiguration(6, largest, 1, TypedValue.COMPLEX_UNIT_SP)

    private fun open(screen: Class<*>) {
        hide()
        context.startActivity(Intent(context, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun setVolume(stream: Int, value: Int) {
        try {
            audio.setStreamVolume(stream, value, 0)
        } catch (e: SecurityException) {
            // Android protects silence and Do Not Disturb.
            Log.w("OpenBooster", "Volume change refused", e)
            Toast.makeText(context, context.say(R.string.needs_dnd), Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    @SuppressLint("WrongConstant")
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        const val LEFT = 1
        const val RIGHT = 2
        private val SCALES = listOf(0.8f, 1f, 1.25f)
    }
}
