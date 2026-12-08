package org.focusshield.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var badge: TextView
    private lateinit var guardian: GuardianView
    private lateinit var chips: LinearLayout

    private lateinit var svcDot: View
    private lateinit var svcText: TextView
    private lateinit var svcButton: TextView
    private lateinit var restrictNote: View
    private lateinit var appInfoButton: TextView
    private lateinit var dnsDot: View
    private lateinit var dnsText: TextView
    private lateinit var dnsButton: TextView

    private lateinit var rulesTag: TextView
    private lateinit var chargerSwitch: PillSwitch
    private lateinit var guardSwitch: PillSwitch
    private lateinit var dnsSwitch: PillSwitch
    private lateinit var batteryStepper: Stepper
    private lateinit var holdStepper: Stepper
    private lateinit var windowStepper: Stepper
    private lateinit var saveButton: TextView

    private lateinit var lists: BlockLists
    private lateinit var linesTag: TextView
    private lateinit var customBox: LinearLayout
    private lateinit var appBox: LinearLayout
    private lateinit var restoreButton: TextView

    /** Unsaved edits to the unlock rules. */
    private var draftCharger = true
    private var draftGuard = true
    private var draftDns = true

    /** When the Guardian was moved and the conditions started being held. */
    private var holdStartedAt: Long? = null
    private var wasUnlocked: Boolean? = null

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
        loadRules()
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        holdStartedAt = null
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    // ---------------------------------------------------------------- layout

    private fun buildUi() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(40))
        }

        badge = Ui.text(this, "Locked", 12f, Ui.SAKURA, Ui.MEDIUM).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        col.addView(LinearLayout(this).apply {
            gravity = Gravity.END
            addView(badge)
        })

        guardian = GuardianView(this).apply {
            canMove = { unmetReason() }
            onRefused = { toast("The Guardian won't move: $it") }
            onTooGentle = { toast("Too gentle. Slide further.") }
            onStroke = { refresh() }
            onReleased = { guardianMoved() }
            onReturned = { lockNow() }
        }
        col.addView(guardian, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        chips = LinearLayout(this).apply { gravity = Gravity.CENTER }
        col.addView(chips, centred(dp(12)))

        col.addView(protectionCard(), spaced(dp(22)))
        col.addView(rulesCard())
        lists = BlockLists()
        col.addView(lists.card)
        col.addView(linesCard())

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Ui.LACQUER)
            addView(col)
        })
    }

    private fun centred(top: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = top }

    private fun spaced(top: Int) = centred(top)

    private fun dot() = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { rightMargin = dp(12) }
    }

    private fun setDot(v: View, ok: Boolean) {
        v.background = Ui.rounded(this, if (ok) Ui.JADE else Ui.EMBER, 99f)
    }

    private fun statusRow(title: String, dotView: View, desc: TextView, action: View?, divider: Boolean) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, dp(11))
            if (divider) background = Ui.topLine(context)
            addView(dotView)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(context, title, 14.5f, Ui.TEXT, Ui.MEDIUM))
                addView(desc)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
            if (action != null) addView(action)
        }

    private fun note(text: String) = Ui.muted(this, text, 12f).apply {
        background = Ui.rounded(context, Ui.RAISED, 12f)
        setPadding(dp(11), dp(9), dp(11), dp(9))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        }
    }

    private fun protectionCard(): View {
        val card = Ui.card(this)
        card.addView(Ui.heading(this, "Protection"))
        svcDot = dot()
        svcText = Ui.muted(this, "", 12f)
        svcButton = Ui.button(this, "Open settings") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        card.addView(statusRow("Blocking service", svcDot, svcText, svcButton, false))
        dnsDot = dot()
        dnsText = Ui.muted(this, "", 12f)
        dnsButton = Ui.button(this, "Turn on") { startDnsFilter() }
        card.addView(statusRow("DNS filter", dnsDot, dnsText, dnsButton, true))
        restrictNote = note(
            "If Android refuses with \"App was denied access\" or \"Restricted setting\":\n" +
                "1. Tap Open App info below.\n" +
                "2. Tap ⋮ in the top right corner and choose \"Allow restricted settings\", then confirm with your PIN or fingerprint.\n" +
                "3. Come back here, tap Open settings and turn on Threshold.\n" +
                "The ⋮ option only appears after Android has refused once, and it can't be used during a phone call."
        )
        card.addView(restrictNote)
        appInfoButton = Ui.button(this, "Open App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        card.addView(appInfoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        card.addView(note(
            "The DNS filter shows as a VPN, but only website name lookups go through it. Android runs one VPN " +
                "at a time, so the filter pauses while another VPN is connected and comes back when it disconnects. " +
                "If you never use another VPN, you can turn on \"Always-on VPN\" in Settings → VPN → Threshold " +
                "(leave \"Block connections without VPN\" off)."
        ))
        return card
    }

    private fun cardHeader(card: LinearLayout, title: String): TextView {
        val tag = Ui.text(this, "", 11f, Ui.MUTED, Ui.MEDIUM).apply { letterSpacing = 0.08f }
        card.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.heading(context, title), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(tag)
        })
        return tag
    }

    private fun rulesCard(): View {
        val card = Ui.card(this)
        rulesTag = cardHeader(card, "Unlock rules")
        card.addView(Ui.muted(this, "What it takes before the Guardian can be moved. Changing these needs an unlock."))

        chargerSwitch = PillSwitch(this).apply { onChange = { draftCharger = it; renderSave() } }
        card.addView(Ui.row(this, "Charger must be connected", null, chargerSwitch, divider = false), rowParams())

        batteryStepper = Stepper(listOf(0, 10, 20, 30, 40, 50, 60, 70, 75, 80, 85, 90, 95, 100), "%") { renderSave() }
        card.addView(Ui.row(this, "Minimum battery", "0% means no requirement", batteryStepper.view))

        holdStepper = Stepper(listOf(0, 1, 2, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240), " min") { renderSave() }
        card.addView(Ui.row(this, "Hold conditions for", "With this screen open, after the Guardian is moved. 0 = instant", holdStepper.view))

        windowStepper = Stepper(listOf(5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240), " min") { renderSave() }
        card.addView(Ui.row(this, "Unlock lasts", "Then blocking turns itself back on", windowStepper.view))

        guardSwitch = PillSwitch(this).apply { onChange = { draftGuard = it; renderSave() } }
        card.addView(Ui.row(this, "Guard against switch-off", "While locked, stop Threshold being turned off or uninstalled", guardSwitch))

        dnsSwitch = PillSwitch(this).apply { onChange = { draftDns = it; renderSave() } }
        card.addView(Ui.row(this, "Use the DNS filter", "Blocks listed sites in every browser and app", dnsSwitch))

        saveButton = Ui.button(this, "Save unlock rules", primary = true) { save() }
        card.addView(saveButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        return card
    }

    private fun rowParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(6)
    }

    /** −/+ control that steps through fixed values; an off-list saved value is kept as its own stop. */
    private inner class Stepper(base: List<Int>, private val unit: String, private val changed: () -> Unit) {
        private var values = base
        var value = base.first()
            private set
        private val out = Ui.text(this@MainActivity, "", 13f, Ui.TEXT, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            minWidth = dp(60)
        }
        private val minus = arrow("−", -1)
        private val plus = arrow("+", 1)
        val view = LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(context, Ui.RAISED, 999f, Ui.LINE)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            addView(minus); addView(out); addView(plus)
        }

        private fun arrow(s: String, dir: Int) = Ui.text(this@MainActivity, s, 18f, Ui.GOLD, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(30))
            isClickable = true
            setOnClickListener { step(dir) }
        }

        fun set(v: Int) {
            if (v !in values) values = (values + v).sorted()
            value = v
            render()
        }

        private fun step(dir: Int) {
            if (!prefs.isUnlocked) {
                toast("Locked. Move the Guardian first to change the unlock rules."); return
            }
            val i = values.indexOf(value) + dir
            if (i in values.indices) {
                value = values[i]; render(); changed()
            }
        }

        fun render() {
            out.text = "$value$unit"
            val open = prefs.isUnlocked
            val i = values.indexOf(value)
            minus.alpha = if (open && i > 0) 1f else 0.35f
            plus.alpha = if (open && i < values.size - 1) 1f else 0.35f
        }
    }

    // ---------------------------------------------------------------- block lists

    private inner class ListSpec(
        val name: String,
        val hint: String,
        val inputHint: String,
        val lowercase: Boolean,
        val get: () -> Set<String>,
        val set: (Set<String>) -> Unit,
    )

    /** A title row with a count and a chevron that folds the [body] below it open and shut. */
    private inner class Fold(title: String, parent: LinearLayout, divider: Boolean) {
        private val count = Ui.text(this@MainActivity, "", 12f, Ui.MUTED, Ui.MEDIUM)
        private val chevron = Ui.text(this@MainActivity, "›", 22f, Ui.GOLD, Ui.MEDIUM).apply {
            gravity = Gravity.CENTER
        }
        val body = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 0, 0, dp(12))
        }
        var open = false
            private set

        init {
            parent.addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
                if (divider) background = Ui.topLine(context)
                isClickable = true
                contentDescription = title
                setOnClickListener { toggle() }
                addView(Ui.text(context, title, 15f, Ui.TEXT, Ui.MEDIUM), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(count, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
                addView(chevron, LinearLayout.LayoutParams(dp(24), dp(24)))
            })
            parent.addView(body)
        }

        fun setCount(s: String) {
            count.text = s
        }

        private fun toggle() {
            open = !open
            body.visibility = if (open) View.VISIBLE else View.GONE
            chevron.animate().rotation(if (open) 90f else 0f).setDuration(180).start()
        }
    }

    private inner class BlockLists {
        val specs = listOf(
            ListSpec("Apps", "Apps that are closed the moment they open.", "Package name, e.g. com.example.app", false,
                { prefs.blockedApps }, { prefs.blockedApps = it }),
            ListSpec("Keywords", "Any app whose name or package contains one of these is blocked too, so renamed or patched YouTube apps are caught.",
                "Keyword, e.g. tube", true, { prefs.appKeywords }, { prefs.appKeywords = it }),
            ListSpec("Websites", "\"youtube.com\" blocks that site and its subdomains. A word without a dot, like \"invidious\", blocks any address containing it.",
                "Website, e.g. 9gag.com", true, { prefs.blockedSites }, { prefs.blockedSites = it }),
            ListSpec("Browsers", "Installed browsers are found automatically. Add a package name only if one is missed.",
                "Package name", false, { prefs.browsers }, { prefs.browsers = it }),
        )
        val card = Ui.card(this@MainActivity)
        private val tag: TextView = cardHeader(card, "Block lists")
        private val lockNote = note("")
        private val sections: List<ListSection>
        private val packFold: Fold
        private val packRows = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }

        init {
            card.addView(lockNote)
            val folds = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            card.addView(folds, rowParams())
            sections = specs.mapIndexed { i, spec -> ListSection(spec, Fold(spec.name, folds, divider = i > 0), isApps = i == 0) }
            packFold = Fold("Known blocklists", folds, divider = true)
            packFold.body.addView(Ui.muted(this@MainActivity,
                "Ready-made lists of well-known apps and sites, blocked on top of your own lists. Tap a list to see everything in it."))
            packFold.body.addView(packRows, rowParams())
            packFold.body.addView(Ui.button(this@MainActivity, "Add known blocklist", primary = true) { pickPacks() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            render()
        }

        fun render() {
            val open = prefs.isUnlocked
            tag.text = if (open) "ADD & REMOVE" else "ADD ONLY"
            lockNote.text = if (open) "✓ Unlocked: untick an item to remove it."
            else "🔒 Locked: you can add, but not remove. Ticks stay on until the Guardian is moved."
            sections.forEach { it.render() }
            renderPacks()
        }

        private fun renderPacks() {
            val added = Blocklists.ALL.filter { it.id in prefs.blocklists }
            packFold.setCount("${added.size} of ${Blocklists.ALL.size} on")
            packRows.removeAllViews()
            if (added.isEmpty()) packRows.addView(Ui.muted(this@MainActivity, "None added yet."))
            added.forEachIndexed { i, pack ->
                val box = Ui.tickbox(this@MainActivity).apply { isChecked = true }
                val row = LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                    if (i > 0) background = Ui.topLine(context)
                    addView(box)
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        isClickable = true
                        contentDescription = "Show everything in ${pack.name}"
                        setOnClickListener { showPack(pack) }
                        addView(Ui.text(context, pack.name, 14f, Ui.TEXT, Ui.MEDIUM))
                        addView(Ui.muted(context, pack.counts, 11.5f))
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(Ui.text(context, "View", 12.5f, Ui.GOLD, Ui.MEDIUM).apply {
                        setPadding(dp(10), dp(10), dp(4), dp(10))
                        isClickable = true
                        setOnClickListener { showPack(pack) }
                    })
                }
                box.setOnCheckedChangeListener { _, checked ->
                    if (checked) return@setOnCheckedChangeListener
                    if (!prefs.isUnlocked) {
                        box.isChecked = true
                        Ui.shake(row)
                        toast("Locked: a blocklist can't be removed until you unlock")
                    } else {
                        prefs.blocklists = prefs.blocklists - pack.id
                        toast("Removed ${pack.name}")
                        renderPacks()
                    }
                }
                packRows.addView(row)
            }
        }

        /** Offers the known blocklists that aren't on yet. Nothing is added until "Add selected" is tapped. */
        private fun pickPacks() {
            val choices = Blocklists.ALL.filter { it.id !in prefs.blocklists }
            if (choices.isEmpty()) {
                toast("All known blocklists are already on"); return
            }
            val checked = BooleanArray(choices.size)
            AlertDialog.Builder(this@MainActivity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Add known blocklist")
                .setMultiChoiceItems(choices.map { "${it.name}\n${it.about}" }.toTypedArray(), checked) { _, i, c ->
                    checked[i] = c
                }
                .setPositiveButton("Add selected") { _, _ ->
                    val chosen = choices.filterIndexed { i, _ -> checked[i] }
                    if (chosen.isNotEmpty()) {
                        prefs.blocklists = prefs.blocklists + chosen.map { it.id }
                        renderPacks()
                        toast("Added: " + chosen.joinToString(", ") { it.name })
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private val labels = HashMap<String, String>()

    /** An installed app's name, or null if it isn't installed. */
    private fun label(pkg: String): String? = labels.getOrPut(pkg) {
        try {
            packageManager.getApplicationInfo(pkg, 0).loadLabel(packageManager).toString()
        } catch (e: Exception) {
            ""
        }
    }.ifEmpty { null }

    /** Everything a known blocklist blocks: its sites first, then its apps and app keywords. */
    private fun showPack(pack: Blocklists.Pack) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(6), dp(22), dp(10))
        }
        fun section(title: String, items: List<String>) {
            if (items.isEmpty()) return
            col.addView(Ui.text(this, "$title · ${items.size}", 12f, Ui.GOLD, Ui.MEDIUM).apply {
                letterSpacing = 0.06f
                setPadding(0, dp(14), 0, dp(6))
            })
            col.addView(Ui.text(this, items.joinToString("\n"), 13f, Ui.TEXT).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                setLineSpacing(0f, 1.25f)
                setTextIsSelectable(true)
            })
        }
        col.addView(Ui.muted(this, pack.about, 12.5f))
        section("SITES", pack.sites.sorted())
        section("SITES BLOCKED IN BROWSERS ONLY", pack.pageOnlySites.sorted())
        section("APPS", pack.apps.map { pkg -> label(pkg)?.let { "$it  ($pkg)" } ?: pkg }.sortedBy { it.lowercase() })
        section("APP KEYWORDS", pack.appKeywords.sorted())
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(pack.name)
            .setView(ScrollView(this).apply { addView(col) })
            .setPositiveButton("Close", null)
            .show()
    }

    /** One of the user's own lists, folded under its chevron. */
    private inner class ListSection(private val spec: ListSpec, private val fold: Fold, private val isApps: Boolean) {
        private val rows = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
        private val input = textInput(spec.inputHint)

        init {
            fold.body.addView(Ui.muted(this@MainActivity, spec.hint))
            fold.body.addView(rows, rowParams())
            fold.body.addView(addRow(input) { add() })
            if (isApps) fold.body.addView(Ui.button(this@MainActivity, "Choose from installed apps") { pickApps() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        }

        fun render() {
            val all = spec.get()
            fold.setCount(all.size.toString())
            rows.removeAllViews()
            val items = all.sortedBy { (if (isApps) label(it) ?: it else it).lowercase() }
            if (items.isEmpty()) rows.addView(Ui.muted(this@MainActivity, "Nothing on this list yet."))
            items.forEachIndexed { i, item ->
                val name = if (isApps) label(item) else null
                val box = Ui.tickbox(this@MainActivity).apply { isChecked = true }
                val row = LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                    if (i > 0) background = Ui.topLine(context)
                    addView(box)
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        if (name != null) addView(Ui.text(context, name, 14f, Ui.TEXT, Ui.MEDIUM))
                        addView(Ui.text(context, item, if (name != null) 11.5f else 13f, if (name != null) Ui.MUTED else Ui.TEXT).apply {
                            typeface = android.graphics.Typeface.MONOSPACE
                        })
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                }
                box.setOnCheckedChangeListener { _, checked ->
                    if (checked) return@setOnCheckedChangeListener
                    if (!prefs.isUnlocked) {
                        box.isChecked = true
                        Ui.shake(row)
                        toast("Locked: items can't be removed until you unlock")
                    } else {
                        spec.set(spec.get() - item)
                        toast("Removed ${name ?: item}")
                        render()
                    }
                }
                rows.addView(row)
            }
        }

        private fun add() {
            val typed = input.text.toString().split(',', ' ', '\n')
                .map { it.trim().let { t -> if (spec.lowercase) t.lowercase() else t } }
                .filter { it.isNotEmpty() }
                .toSet()
            if (typed.isEmpty()) return
            val new = typed - spec.get()
            spec.set(spec.get() + new)
            input.setText("")
            render()
            toast(if (new.isEmpty()) "Already on the list" else "Added: " + new.joinToString(", "))
        }
    }

    private fun textInput(hintText: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        isSingleLine = true
        hint = hintText
        textSize = 14f
        setTextColor(Ui.TEXT)
        setHintTextColor(Ui.MUTED)
        background = Ui.rounded(context, Ui.RAISED, 999f, Ui.LINE)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        imeOptions = EditorInfo.IME_ACTION_DONE
    }

    private fun addRow(input: EditText, onAdd: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        addView(Ui.button(context, "Add", primary = true) { onAdd() })
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { onAdd(); true } else false
        }
    }

    // ---------------------------------------------------------------- block screens

    private fun linesCard(): View {
        val card = Ui.card(this)
        linesTag = cardHeader(card, "Block screens")
        card.addView(Ui.muted(this, "The Guardian picks a taunt at random whenever something blocked is opened. Tap a taunt to edit it."))
        val appSwitch = PillSwitch(this)
        val customSwitch = PillSwitch(this)
        appSwitch.set(prefs.appTaunts)
        customSwitch.set(prefs.customTaunts)
        appSwitch.onChange = { on ->
            if (!on && !prefs.customTaunts) { appSwitch.set(true, animate = true); toast("Keep one kind of taunt on") }
            else { prefs.appTaunts = on; renderLines() }
        }
        customSwitch.onChange = { on ->
            if (!on && !prefs.appTaunts) { customSwitch.set(true, animate = true); toast("Keep one kind of taunt on") }
            else { prefs.customTaunts = on; renderLines() }
        }
        card.addView(Ui.row(this, "App taunts", "Threshold's own lines", appSwitch, divider = false), rowParams())
        appBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(appBox)
        restoreButton = Ui.text(this, "Restore the original app taunts", 12.5f, Ui.GOLD, Ui.MEDIUM).apply {
            setPadding(0, dp(8), 0, dp(8))
            isClickable = true
            setOnClickListener { restoreAppLines() }
        }
        card.addView(restoreButton)
        card.addView(Ui.row(this, "Custom taunts", "Your own lines", customSwitch))
        customBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(customBox)
        val input = textInput("Write your own taunt")
        card.addView(addRow(input) {
            val t = input.text.toString().trim()
            if (t.isEmpty()) return@addRow
            if (t in prefs.appLines || t in prefs.customLines) {
                input.setText("")
                toast("The Guardian already says that one")
            } else {
                prefs.customLines = listOf(t) + prefs.customLines
                input.setText("")
                renderLines()
                toast("Added to the Guardian's repertoire")
            }
        })
        card.addView(Ui.button(this, "Preview a block screen") {
            startActivity(Intent(this, BlockedActivity::class.java)
                .putExtra(BlockedActivity.EXTRA_WHAT, "youtube.com")
                .putExtra(BlockedActivity.EXTRA_PREVIEW, true))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        renderLines()
        return card
    }

    /** Which list a taunt lives in, so edits and deletes go back to the right one. */
    private inner class TauntList(val get: () -> List<String>, val set: (List<String>) -> Unit, val empty: String)

    private val appList by lazy { TauntList({ prefs.appLines }, { prefs.appLines = it }, "All deleted. Restore them below, or write your own.") }
    private val customList by lazy { TauntList({ prefs.customLines }, { prefs.customLines = it }, "None yet. Write one below.") }

    /** Both kinds of taunt, each listed under its switch. */
    private fun renderLines() {
        val total = prefs.appLines.size + prefs.customLines.size
        linesTag.text = if (total == 1) "1 TAUNT" else "$total TAUNTS"
        fillTaunts(appBox, appList, prefs.appTaunts)
        fillTaunts(customBox, customList, prefs.customTaunts)
        restoreButton.visibility = if (prefs.appLines == Defaults.BLOCK_LINES) View.GONE else View.VISIBLE
    }

    private fun fillTaunts(box: LinearLayout, list: TauntList, on: Boolean) {
        box.removeAllViews()
        box.alpha = if (on) 1f else 0.5f
        val lines = list.get()
        if (lines.isEmpty()) box.addView(Ui.muted(this, list.empty).apply { setPadding(0, dp(4), 0, dp(8)) })
        lines.forEachIndexed { i, line ->
            box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (i > 0) background = Ui.topLine(context)
                addView(Ui.text(context, line, 14.5f, Ui.TEXT, Ui.DISPLAY).apply {
                    setPadding(0, dp(11), dp(8), dp(11))
                    contentDescription = "Edit taunt: $line"
                    isClickable = true
                    setOnClickListener { editLine(list, line) }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Ui.text(context, "×", 20f, Ui.MUTED).apply {
                    gravity = Gravity.CENTER
                    contentDescription = "Delete taunt: $line"
                    isClickable = true
                    setOnClickListener { deleteLine(list, line) }
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            })
        }
    }

    private fun editLine(list: TauntList, old: String) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setText(old)
            setSelection(old.length)
            setTextColor(Ui.TEXT)
        }
        val holder = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Edit taunt")
            .setView(holder)
            .setPositiveButton("Save") { _, _ ->
                val t = input.text.toString().replace('\n', ' ').trim()
                when {
                    t.isEmpty() || t == old -> {}
                    t in prefs.appLines || t in prefs.customLines -> toast("The Guardian already says that one")
                    else -> {
                        list.set(list.get().map { if (it == old) t else it })
                        renderLines()
                        toast("Saved")
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteLine(list: TauntList, line: String) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Delete this taunt?")
            .setMessage(line)
            .setPositiveButton("Delete") { _, _ ->
                list.set(list.get() - line)
                renderLines()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restoreAppLines() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Restore the original app taunts?")
            .setMessage("Your edits to the app taunts are undone. Your custom taunts stay as they are.")
            .setPositiveButton("Restore") { _, _ ->
                prefs.resetAppLines()
                prefs.customLines = prefs.customLines.filter { it !in Defaults.BLOCK_LINES }
                renderLines()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------------------------------------------------------- state

    private fun loadRules() {
        draftCharger = prefs.requireCharger
        draftGuard = prefs.guardSettings
        draftDns = prefs.dnsFilter
        chargerSwitch.set(draftCharger)
        guardSwitch.set(draftGuard)
        dnsSwitch.set(draftDns)
        batteryStepper.set(prefs.minBattery)
        holdStepper.set(prefs.waitMinutes)
        windowStepper.set(prefs.unlockMinutes)
        renderSave()
    }

    private fun dirty() = draftCharger != prefs.requireCharger || draftGuard != prefs.guardSettings ||
        draftDns != prefs.dnsFilter || batteryStepper.value != prefs.minBattery ||
        holdStepper.value != prefs.waitMinutes || windowStepper.value != prefs.unlockMinutes

    private fun renderSave() {
        val open = prefs.isUnlocked
        listOf(chargerSwitch, guardSwitch, dnsSwitch).forEach { it.isEnabled = open }
        listOf(batteryStepper, holdStepper, windowStepper).forEach { it.render() }
        rulesTag.text = if (open) "EDITABLE" else "🔒 LOCKED"
        val d = dirty()
        saveButton.text = if (d) "Save unlock rules" else "Unlock rules saved"
        saveButton.alpha = if (open && d) 1f else 0.45f
    }

    private fun save() {
        if (!prefs.isUnlocked) {
            toast("Locked. Move the Guardian first to change the unlock rules.")
            return
        }
        if (!dirty()) return
        prefs.requireCharger = draftCharger
        prefs.minBattery = batteryStepper.value
        prefs.waitMinutes = holdStepper.value
        prefs.unlockMinutes = windowStepper.value
        prefs.guardSettings = draftGuard
        prefs.dnsFilter = draftDns
        if (prefs.dnsFilter) DnsVpnService.ensureRunning(this) else DnsVpnService.stop(this)
        loadRules()
        toast("Saved")
    }

    private data class Cond(val ok: Boolean, val label: String)

    private fun conditions(): List<Cond> {
        val b = readBattery(this)
        val out = ArrayList<Cond>()
        if (prefs.requireCharger) out.add(Cond(b.pluggedIn, if (b.pluggedIn) "Charger connected" else "Charger not connected"))
        if (prefs.minBattery > 0) out.add(Cond(b.percent >= prefs.minBattery, "Battery ${b.percent}% of ${prefs.minBattery}%"))
        return out
    }

    private fun unmetReason(): String? =
        conditions().filter { !it.ok }.joinToString(", ") { it.label.lowercase() }.ifEmpty { null }

    private fun guardianMoved() {
        if (unmetReason() != null) {
            refresh(); return
        }
        if (prefs.waitMinutes == 0) {
            prefs.unlock()
            toast("Unlocked for ${prefs.unlockMinutes} min")
        } else {
            holdStartedAt = SystemClock.elapsedRealtime()
        }
        refresh()
    }

    private fun lockNow() {
        prefs.lockNow()
        holdStartedAt = null
        toast("Guardian returned. Blocking is on.")
        refresh()
    }

    private fun refresh() {
        // Protection
        val on = isServiceEnabled()
        setDot(svcDot, on)
        svcText.text = if (on) "Running" else "Off. Blocking won't work until you turn on Threshold in Accessibility settings."
        svcButton.visibility = if (on) View.GONE else View.VISIBLE
        restrictNote.visibility = if (on) View.GONE else View.VISIBLE
        appInfoButton.visibility = restrictNote.visibility
        val dnsOn = DnsVpnService.running
        val otherVpn = !dnsOn && prefs.dnsFilter && DnsVpnService.otherVpnActive(this)
        setDot(dnsDot, dnsOn || otherVpn || !prefs.dnsFilter)
        dnsText.text = when {
            !prefs.dnsFilter -> "Switched off in the unlock rules"
            dnsOn -> "Running. Lookups for blocked sites fail in every app."
            otherVpn -> "Paused while another VPN is connected. It turns itself back on when that VPN disconnects. Sites are still blocked in browsers."
            else -> "Not running. Tap Turn on and allow the connection request."
        }
        dnsButton.visibility = if (prefs.dnsFilter && !dnsOn && !otherVpn) View.VISIBLE else View.GONE

        // Hold countdown after the Guardian was moved
        val conds = conditions()
        val met = conds.all { it.ok }
        val hold = holdStartedAt
        var holdLeft = 0L
        if (!prefs.isUnlocked && hold != null) {
            if (!met) {
                holdStartedAt = null
                toast("Conditions broke. The Guardian is back.")
            } else {
                holdLeft = prefs.waitMinutes * 60_000L - (SystemClock.elapsedRealtime() - hold)
                if (holdLeft <= 0) {
                    holdStartedAt = null
                    prefs.unlock()
                    toast("Unlocked for ${prefs.unlockMinutes} min")
                }
            }
        }

        val unlocked = prefs.isUnlocked
        when {
            prefs.isSetup -> {
                // Fresh install: the Guardian is off until it is first dragged into place.
                guardian.show(GuardianView.Phase.UNLOCKED, 0f, "Off", "Drag the Guardian in to lock")
                setBadge("Not locked yet", Ui.GOLD)
            }
            unlocked -> {
                val left = prefs.unlockedUntil - System.currentTimeMillis()
                val total = prefs.unlockMinutes * 60_000f
                guardian.show(GuardianView.Phase.UNLOCKED, (left / total), fmt(left), "Blocking paused")
                setBadge("Unlocked " + fmt(left), Ui.GOLD)
            }
            holdStartedAt != null -> {
                val total = prefs.waitMinutes * 60_000f
                guardian.show(GuardianView.Phase.HOLDING, holdLeft / total, fmt(holdLeft), "Hold the conditions")
                setBadge("Holding", Ui.SAKURA)
            }
            else -> {
                guardian.show(GuardianView.Phase.LOCKED, 0f, "", "")
                setBadge("Locked", Ui.SAKURA)
            }
        }
        chips.removeAllViews()
        if (conds.isEmpty()) chips.addView(chip("No unlock conditions set", Ui.MUTED))
        conds.forEach { chips.addView(chip((if (it.ok) "✓ " else "✗ ") + it.label, if (it.ok) Ui.JADE else Ui.EMBER)) }

        if (wasUnlocked != unlocked) {
            wasUnlocked = unlocked
            loadRules() // drops unsaved rule edits and enables or disables the controls
            lists.render()
        }
    }

    private fun chip(s: String, color: Int) = Ui.text(this, s, 12.5f, color, Ui.MEDIUM).apply {
        background = Ui.rounded(context, Ui.RAISED, 999f, Color.argb(90, Color.red(color), Color.green(color), Color.blue(color)))
        setPadding(dp(11), dp(6), dp(11), dp(6))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(4); rightMargin = dp(4)
        }
    }

    private fun setBadge(s: String, color: Int) {
        badge.text = s
        badge.setTextColor(color)
        badge.background = Ui.rounded(this, Color.TRANSPARENT, 999f, color)
    }

    /** Turning the filter on only makes blocking stricter, so it's allowed while locked. */
    private fun startDnsFilter() {
        if (DnsVpnService.otherVpnActive(this)) {
            toast("Another VPN is connected. The DNS filter waits until it disconnects."); return
        }
        val consent = VpnService.prepare(this)
        if (consent != null) {
            startActivityForResult(consent, REQ_VPN)
        } else {
            DnsVpnService.ensureRunning(this)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) DnsVpnService.ensureRunning(this)
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, BlockerService::class.java)
        return enabled.split(':').any {
            ComponentName.unflattenFromString(it) == me
        }
    }

    private fun pickApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val unlocked = prefs.isUnlocked
        val current = prefs.blockedApps
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            // While locked only unblocked apps are offered, since nothing can be taken off.
            .filter { unlocked || it.first !in current }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val checked = BooleanArray(apps.size) { apps[it].first in current }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(if (unlocked) "Block these apps" else "Add apps to block")
            .setMultiChoiceItems(apps.map { "${it.second}\n${it.first}" }.toTypedArray(), checked) { _, i, c ->
                checked[i] = c
            }
            .setPositiveButton("Block selected") { _, _ ->
                val chosen = apps.filterIndexed { i, _ -> checked[i] }.map { it.first }.toSet()
                prefs.blockedApps = if (unlocked) {
                    current - apps.map { it.first }.toSet() + chosen
                } else {
                    current + chosen
                }
                lists.render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val REQ_VPN = 1
    }
}
