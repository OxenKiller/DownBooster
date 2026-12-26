// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.BidiFormatter
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import kotlin.concurrent.thread
import org.json.JSONException

/** What all screens share: the theme, keeping controls up to date, and building them. */
abstract class PageActivity : Activity() {
    protected val audio: AudioManager by lazy { getSystemService(AudioManager::class.java) }
    protected val handler = Handler(Looper.getMainLooper())
    protected var started = false
        private set

    /** There is no menu. Android 10 could open an empty one with a keyboard's Menu key, and then no app got any keys. */
    override fun onCreatePanelMenu(featureId: Int, menu: Menu) = false

    /** Bring one control up to date each. */
    protected val updates = mutableListOf<() -> Unit>()
    private val listener = NextFrame(::show)
    private val volumeObserver = VolumeObserver(handler, ::show)

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Theme.base(Layouts.wrap(Language.wrap(base))))

    override fun onCreate(savedInstanceState: Bundle?) {
        Booster.init(this) // The theme depends on the settings.
        Theme.apply(this)
        look = Theme.key(this)
        super.onCreate(savedInstanceState)
        // Android 9 ignores a plain color as the window background of a theme.
        window.setBackgroundDrawable(ColorDrawable(themeColor(R.attr.obBackground)))
        if (Options.calm) window.setWindowAnimations(R.style.StillMotion)
        volumeControlStream = AudioManager.STREAM_MUSIC
    }

    /** For the smaller screens: one scrolling page with a heading. Returns the id to add controls to. */
    protected fun openPage(heading: Int): Int {
        setContentView(R.layout.page)
        avoidSystemBars()
        setTitle(say(heading))
        findViewById<TextView>(R.id.heading).run {
            text = say(heading)
            keepWordsWhole(HEADING_LINES)
        }
        click(R.id.back) { finish() }
        return R.id.page
    }

    /** The theme that this screen was made with. */
    private var look = ""

    override fun onStart() {
        super.onStart()
        if (look != Theme.key(this)) recreate() // Changed on another screen.
        started = true
        open++
        Booster.listeners += listener
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        Booster.refresh()
        listener.cancel()
        show() // At once, so that the first picture is already right.
    }

    /** Android puts switches back to where they were before, for example, the phone was turned. That may be out of date. */
    override fun onRestoreInstanceState(state: Bundle) {
        super.onRestoreInstanceState(state)
        show()
    }

    override fun onStop() {
        started = false
        open--
        Booster.listeners -= listener
        listener.cancel()
        contentResolver.unregisterContentObserver(volumeObserver)
        volumeObserver.cancel()
        Booster.refresh()
        super.onStop()
    }

    private val dialogs = mutableListOf<AlertDialog>()

    /** Whether a dialog of this screen is open. */
    protected val asking get() = dialogs.any { it.isShowing }

    /** Shows this dialog unless the screen is gone, and closes it together with the screen. */
    fun AlertDialog.Builder.showHere(prepare: AlertDialog.() -> Unit = {}): AlertDialog? {
        if (isFinishing || isDestroyed) return null
        return create().apply(prepare).also { it.showHere() }
    }

    /** The same for a dialog that is made already. */
    protected fun AlertDialog.showHere() {
        if (isFinishing || isDestroyed) return
        dialogs.removeAll { !it.isShowing }
        dialogs += this
        show()
    }

    private var openMenu: PopupMenu? = null

    /** Closes together with the screen, too. */
    fun PopupMenu.showHere() {
        if (isFinishing || isDestroyed) return
        openMenu = this
        show()
    }

    override fun onDestroy() {
        handler.removeCallbacks(askForNotifications)
        openMenu?.dismiss()
        dialogs.toList().forEach { it.dismiss() }
        super.onDestroy()
    }

    /** Called whenever anything may have changed. */
    protected open fun show() {
        if (started) BoosterService.standBy(this)
        var i = 0
        while (i < updates.size) updates[i++]() // Opening a card for the first time adds more.
    }

    /** Adds to [updates] something inside [parent]. A closed card waits until it is opened, which updates everything again. */
    protected fun update(parent: Int, action: () -> Unit) {
        val holder = findViewById<View>(parent)
        updates += { if (holder.tag != GROUP || opened(holder)) action() }
    }

    /**
     * Whether neither [card] nor the page that it is on is closed. Android makes the whole window
     * invisible, but not gone, while another app is in front, and it must be current on return.
     */
    private fun opened(card: View) = generateSequence(card) { it.parent as? View }.none { it.visibility == View.GONE }


    /** What to put in each card once it is opened. */
    private val waiting = mutableMapOf<Int, () -> Unit>()

    /** Fills the card [group] with [add] the first time that it is open, so that the page appears faster. */
    protected fun whenOpen(group: Int, add: () -> Unit) {
        waiting[group] = add
    }

    /** Called after the card [group] was filled. */
    protected open fun filled(group: Int) = Unit

    /** All cards of the Settings page are open while the user looks for something in them. */
    protected var searching = false

    /** Without the slide of a quarter second, so that it is where it belongs on the very next frame. */
    protected fun Switch.put(on: Boolean) {
        isChecked = on
        jumpDrawablesToCurrentState()
    }

    /** Setting even the same text makes Android measure the page again. */
    protected fun TextView.put(new: CharSequence) {
        if (text.toString() != new.toString()) text = new
    }

    protected fun slider(
        parent: Int, label: Int, range: IntRange, step: Int,
        get: () -> Int, set: (Int) -> Unit, press: () -> Int = { step }, name: String = say(label), format: (Int) -> String,
    ) {
        val row = add(parent, R.layout.slider)
        val bar = row.findViewById<LevelBar>(R.id.bar)
        bar.form = LevelBar.Form.WIDE
        bar.name = name
        bar.contentDescription = name
        bar.max = (range.last - range.first) / step
        bar.onSlide = {
            set(range.first + it * step)
        }
        fun nudge(id: Int, by: Int, description: Int) = row.findViewById<View>(id).run {
            contentDescription = say(description, name)
            setOnClickListener {
                val new = (get() + by * press()).coerceIn(range)
                if (new != get()) Vibes.turned(context, (new - range.first) / (range.last - range.first).toFloat())
                set(new)
            }
            countEveryTap()
        }
        nudge(R.id.less, -1, R.string.less)
        nudge(R.id.more, +1, R.string.more)
        update(parent) {
            val now = get()
            bar.value = (now - range.first) / step
            bar.text = format(now)
        }
    }

    /** Adds a level bar and returns the function that updates it. */
    protected fun level(parent: Int, label: Int): (Float?) -> Unit {
        val bar = add(parent, R.layout.level) as LevelBar
        bar.form = LevelBar.Form.WIDE
        bar.readOnly = true
        bar.name = say(label)
        bar.contentDescription = bar.name
        bar.max = 90
        return { db ->
            bar.text = if (db == null) "–" else say(R.string.db, db)
            bar.value = if (db == null) 0 else (db + 90).toInt().coerceIn(0, 90)
        }
    }

    protected fun toggle(parent: Int, label: Int, get: () -> Boolean, set: (Boolean) -> Unit): Switch {
        val switch = add(parent, R.layout.toggle) as Switch
        switch.isSaveEnabled = false
        switch.text = say(label)
        switch.setOnClickListener { set(switch.isChecked) }
        switch.countEveryTap()
        update(parent) { switch.put(get()) }
        return switch
    }

    /** "Name: value", with the value in color. */
    protected fun setting(title: Int, value: String) = SpannableString(
        // Or "+12 dB" would be scrambled between Arabic words.
        say(R.string.setting, say(title), BidiFormatter.getInstance(resources.configuration.locales[0]).unicodeWrap(value)),
    ).apply {
        val at = lastIndexOf(value)
        if (at >= 0) setSpan(ForegroundColorSpan(themeColor(R.attr.obAccent)), at, at + value.length, 0)
    }

    /** A setting with a drop-down menu of its [options]. */
    protected fun choice(
        parent: Int, title: Int, options: List<Int>,
        get: () -> Int, set: (Int) -> Unit, enabled: () -> Boolean = { true }, format: (Int) -> String,
    ): Button {
        lateinit var row: Button
        val text = {
            setting(title, format(get()))
        }
        row = button(parent, text, enabled) {
            val menu = PopupMenu(this, row, Gravity.END)
            options.forEachIndexed { i, option -> menu.menu.add(1, i, i, format(option)) }
            menu.menu.setGroupCheckable(1, true, true)
            options.indexOf(get()).takeIf { it >= 0 }?.let { menu.menu.getItem(it).isChecked = true }
            menu.setOnMenuItemClickListener {
                set(options[it.itemId])
                true
            }
            menu.showHere()
        }
        return row
    }

    protected fun button(parent: Int, text: () -> CharSequence, enabled: () -> Boolean = { true }, action: () -> Unit): Button {
        val flat = findViewById<View>(parent).tag == GROUP
        val button = add(parent, if (flat) R.layout.setting_flat else R.layout.setting) as Button
        button.setOnClickListener { action() }
        update(parent) {
            button.put(text())
            button.isEnabled = enabled()
            button.alpha = if (button.isEnabled) 1f else 0.4f
        }
        return button
    }

    /**
     * A card that opens and closes, and stays that way next time. Returns the id to add controls to.
     * [key] is how its state is saved.
     */
    protected fun group(parent: Int, key: String, title: Int, icon: Int, summary: () -> String): Int {
        val card = add(parent, R.layout.group)
        val head = card.findViewById<View>(R.id.group_head)
        val about = card.findViewById<TextView>(R.id.group_summary)
        val body = card.findViewById<View>(R.id.group_body)
        val id = View.generateViewId()
        body.id = id
        body.tag = GROUP
        card.findViewById<TextView>(R.id.group_title).text = say(title)
        head.isAccessibilityHeading = true
        card.findViewById<ImageView>(R.id.group_icon).setImageResource(icon)
        head.setOnClickListener {
            val open = Options.openGroups
            Options.openGroups = if (key in open) open - key else open + key
        }
        updates += {
            val open = key in Options.openGroups || (searching && parent == R.id.page_settings)
            if (open) waiting.remove(id)?.let { fill ->
                fill()
                filled(id)
            }
            body.visibility = if (open) View.VISIBLE else View.GONE
            card.findViewById<View>(R.id.group_arrow).rotation = if (open) 180f else 0f
            about.put(summary())
            val state = say(if (open) R.string.expanded else R.string.collapsed)
            if (Build.VERSION.SDK_INT >= 30) head.stateDescription = state
            else head.contentDescription = "${say(title)}, ${about.text}, $state"
        }
        return id
    }

    /** A setting for the exact color of [part], with a dot that shows it. */
    protected fun colorRow(parent: Int, part: Part) {
        lateinit var row: Button
        row = button(parent, {
            val size = (22 * resources.displayMetrics.density).toInt()
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorDialog.current(this@PageActivity, part))
                setStroke(size / 14, themeColor(R.attr.obTextDim))
                setBounds(0, 0, size, size)
            }
            row.setCompoundDrawablesRelative(null, null, dot, null)
            setting(part.label, Theme.exact(this, part)?.let(ColorDialog::hex) ?: say(R.string.automatic))
        }) {
            ColorDialog(this, part) { color ->
                Theme.paint(this, part, color)
                BoosterWidget.refresh(this)
                Booster.refresh()
                recreate()
            }.show()
        }
    }

    /** What to do about quiet and loud, with an explanation of what is chosen. */
    protected fun levelingChoice(parent: Int) {
        choice(parent, R.string.shape_level_title, Leveling.entries.indices.toList(), { Booster.sound.leveling.ordinal },
            { set(Booster.sound.leveled(Leveling.entries[it])) }) { say(Leveling.entries[it].label) }
        val about = note(parent, Booster.sound.leveling.about)
        update(parent) {
            val leveling = Booster.sound.leveling
            about.put(say(leveling.about))
            about.visibility = if (leveling == Leveling.OFF) View.GONE else View.VISIBLE // Nothing to explain.
        }
    }

    protected fun clearerSwitch(parent: Int) {
        val clearer = listOf(toggle(parent, R.string.shape_clearer, { Comfort.clearer }) { Comfort.clearer = it }, note(parent, R.string.shape_clearer_about))
        update(parent) {
            // Whatever evens out the sound does it anyway.
            for (view in clearer) view.visibility = if (Booster.sound.inUse.leveling == Leveling.OFF) View.VISIBLE else View.GONE
        }
    }

    /** A text that is always shown, as it says how things are now or belongs to no control. See [filled]. */
    protected fun status(parent: Int, text: Int) = note(parent, text).apply { tag = STATUS }

    protected fun note(parent: Int, text: Int) = (add(parent, R.layout.note) as TextView).apply { setText(say(text)) }

    protected fun add(parent: Int, layout: Int): View {
        val group = findViewById<ViewGroup>(parent)
        return layoutInflater.inflate(layout, group, false).also(group::addView)
    }

    protected fun click(id: Int, action: () -> Unit) = findViewById<View>(id).run {
        setOnClickListener { action() }
        countEveryTap()
    }

    fun toast(text: Int) = Toast.makeText(this, say(text), Toast.LENGTH_LONG).show()

    protected fun avoidSystemBars() {
        Layouts.fit(this)
        if (Build.VERSION.SDK_INT < 30) return
        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    fun message(title: Int, text: CharSequence) {
        Ask(this).setTitle(title).setMessage(text).setPositiveButton(android.R.string.ok, null).showHere()
    }

    protected fun askName(title: Int, hint: Int?, current: String = "", action: (String) -> Unit) {
        val name = EditText(this).apply {
            this.hint = say(R.string.name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setText(current)
            setSelection(current.length)
        }
        ask(title, name, hint) {
            val text = name.text.toString().trim()
            if (text.isNotEmpty()) action(text)
        }
    }

    /** Asks for something typed into [field], with the keyboard already open. */
    protected fun ask(title: Int, field: EditText, hint: Int? = null, action: () -> Unit) {
        val space = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply {
            setPadding(space, 0, space, 0)
            addView(field)
        }
        Ask(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(say(R.fraction.save)) { _, _ -> action() }
            .setNegativeButton(android.R.string.cancel, null)
            .apply { if (hint != null) setMessage(say(hint)) }
            .showHere { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE) }
        field.requestFocus()
    }

    /**
     * Keeps a small copy of [content] in view above the page, or beside it when the screen is wide.
     * Screen readers skip it, because the list below says the same.
     */
    protected fun pinPreview(content: View, scale: Float, fullWidth: Boolean): Pair<ScrollView, Miniature> {
        val root = findViewById<LinearLayout>(R.id.root)
        val page = findViewById<View>(R.id.scroll)
        val space = (12 * resources.displayMetrics.density).toInt()
        val screen = resources.displayMetrics
        val beside = screen.widthPixels > screen.heightPixels
        val small = Miniature(this, content, scale, fullWidth)
        val preview = object : ScrollView(this) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) = super.onMeasure(
                widthSpec, if (beside) heightSpec else MeasureSpec.makeMeasureSpec(screen.heightPixels * 2 / 5, MeasureSpec.AT_MOST),
            )
        }
        preview.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        preview.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(space, space, space, space)
            addView(small, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        preview.setBackgroundColor(themeColor(R.attr.obSurface))
        if (fullWidth) content.setBackgroundColor(themeColor(R.attr.obBackground))
        if (beside) {
            root.removeView(page)
            val row = LinearLayout(this)
            row.addView(preview, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row.addView(page, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            root.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            root.addView(preview, root.indexOfChild(page), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        return preview to small
    }

    /** Fills [list] with rows to move, remove and add things: the [chosen] ones first, in order. */
    protected fun <T> order(list: LinearLayout, all: List<T>, chosen: List<T>, name: (T) -> String, icon: (T) -> Int?, least: Int = 1, canRemove: (T) -> Boolean = { true }, set: (List<T>) -> Unit) {
        list.removeAllViews()
        for (item in chosen + (all - chosen.toSet())) {
            val row = layoutInflater.inflate(R.layout.slot_row, list, false)
            list.addView(row)
            val at = chosen.indexOf(item)
            row.findViewById<TextView>(R.id.slot_name).apply {
                text = name(item)
                alpha = if (at >= 0) 1f else 0.6f
                val picture = icon(item)?.let { getDrawable(it) }?.mutate()?.apply { setTint(themeColor(R.attr.obText)) }
                setCompoundDrawablesRelativeWithIntrinsicBounds(picture, null, null, null)
            }
            fun control(id: Int, description: Int, enabled: Boolean, new: () -> List<T>) = row.findViewById<Button>(id).apply {
                contentDescription = say(description, name(item))
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.25f
                setOnClickListener { set(new()) }
            }
            fun moved(by: Int) = chosen.toMutableList().apply { add(at + by, removeAt(at)) }
            control(R.id.slot_up, R.string.move_up, at > 0) { moved(-1) }
            control(R.id.slot_down, R.string.move_down, at >= 0 && at < chosen.lastIndex) { moved(+1) }
            control(R.id.slot_toggle, if (at >= 0) R.string.remove_app else R.string.add_slot, at < 0 || (chosen.size > least && canRemove(item))) {
                if (at >= 0) chosen - item else chosen + item
            }.text = if (at >= 0) "×" else "+"
        }
    }

    protected fun open(screen: Class<*>) = startActivity(Intent(this, screen))

    /** Opens a page of the phone's settings, or says that it doesn't exist. */
    protected fun openSetting(action: String, forThisApp: Boolean = false) {
        try {
            startActivity(if (forThisApp) Intent(action, Uri.parse("package:$packageName")) else Intent(action))
        } catch (e: ActivityNotFoundException) {
            if (forThisApp) openSetting(action) else toast(R.string.no_setting)
        }
    }

    protected fun clipboard() = getSystemService(ClipboardManager::class.java)

    /** Files can live in slow cloud folders, so [work] runs off the main thread. */
    protected fun <T> withFile(work: () -> T, done: (T) -> Unit) {
        thread {
            val result = try {
                Result.success(work())
            } catch (e: IOException) {
                Result.failure(e)
            } catch (e: JSONException) {
                Result.failure(e)
            } catch (e: RuntimeException) { // File apps can throw anything, such as SecurityException.
                Result.failure(e)
            }
            runOnUiThread { result.onSuccess(done).onFailure { toast(R.string.file_failed) } }
        }
    }

    protected fun setVolume(value: Int, stream: Int = AudioManager.STREAM_MUSIC) {
        try {
            audio.setStreamVolume(stream, value, 0)
        } catch (e: SecurityException) {
            if (stream != AudioManager.STREAM_MUSIC) toast(R.string.needs_dnd)
            Log.w("OpenBooster", "Volume change refused", e) // Do Not Disturb can forbid it.
        }
        show() // Some devices have a fixed volume, so show what it really is.
    }

    /** Controls whichever app is playing, like the buttons on a headset. */
    protected fun pressMediaKey(key: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    protected fun set(sound: Sound) {
        val wasOn = Booster.on
        Booster.change(sound)
        if (Booster.on && !wasOn) {
            BoosterService.keepAlive(this)
            // Not at once: the question would catch the next taps of someone who is still tapping.
            handler.removeCallbacks(askForNotifications)
            handler.postDelayed(askForNotifications, 600)
        }
    }

    private val askForNotifications = Runnable {
        if (started && Booster.on && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    }

    companion object {
        /** The tag of the inside of a card. */
        const val GROUP = "group"
        const val STATUS = "status"
        private const val HEADING_LINES = 3
        private var open = 0
        /** True while one of our own screens is showing, so the floating button can hide. */
        val visible get() = open > 0
    }
}
