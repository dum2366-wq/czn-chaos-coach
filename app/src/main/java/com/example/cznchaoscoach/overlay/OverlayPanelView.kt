package com.example.cznchaoscoach.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.cznchaoscoach.R
import com.example.cznchaoscoach.data.AppPreferences
import com.example.cznchaoscoach.data.CombatantState
import com.example.cznchaoscoach.data.DeckNote
import com.example.cznchaoscoach.data.Encounter
import com.example.cznchaoscoach.data.EncounterMatch
import com.example.cznchaoscoach.data.IconCategory
import com.example.cznchaoscoach.data.JsonRepository
import com.example.cznchaoscoach.data.LocalIconStore
import com.example.cznchaoscoach.data.NamedItem
import com.example.cznchaoscoach.data.SaveRules
import com.example.cznchaoscoach.domain.EncounterFuzzyMatcher
import com.example.cznchaoscoach.domain.SaveDataCalculator

/**
 * Compact 3-tab floating overlay panel designed for landscape and narrow split screens
 * (e.g., Galaxy Z Flip 5). Supports:
 * - Tab A: Encounter Radar (Tap-to-Scan OCR + fuzzy search + tag filter chips)
 * - Tab B: Save Data Tracker (3 independent Combatant slots with dynamic rules.json)
 * - Tab C: Deck Notes (offline cheat sheet with optional local icons)
 */
class OverlayPanelView(
    context: Context,
    private val canScanScreen: () -> Boolean,
    private val onScanRequested: () -> Unit,
    private val onRequestFocusMode: (Boolean) -> Unit,
    private val onCollapse: () -> Unit,
    private val onCloseService: () -> Unit
) : LinearLayout(context) {

    private val prefs = AppPreferences(context)
    private val repo = JsonRepository(context)
    private val iconStore = LocalIconStore.getInstance(context)
    private val fuzzyMatcher = EncounterFuzzyMatcher()

    private var rules: SaveRules = repo.loadRules()
    private var calculator = SaveDataCalculator(rules)
    private var encounters: List<Encounter> = repo.loadEncounters()
    private var decks: List<DeckNote> = repo.loadDecks()
    private var combatants: MutableList<CombatantState> = prefs.loadCombatants().toMutableList()

    private var activeTab = 0 // 0=Radar, 1=Save, 2=Decks
    private var selectedTag: String? = null
    private var lastSearchQuery: String = ""
    private var lastOcrStatus: String = "Siap scan atau cari manual."

    private val tagOptions = listOf("Epiphany", "Divine", "Remove", "Copy", "Equipment", "Curse", "Stress")

    private lateinit var tabRadarBtn: TextView
    private lateinit var tabSaveBtn: TextView
    private lateinit var tabDecksBtn: TextView

    private lateinit var radarContainer: LinearLayout
    private lateinit var saveContainer: LinearLayout
    private lateinit var decksContainer: LinearLayout

    private lateinit var radarStatusText: TextView
    private lateinit var radarResultsList: LinearLayout
    private lateinit var radarSearchInput: EditText
    private lateinit var scanButton: TextView

    private lateinit var saveCardsHost: LinearLayout
    private lateinit var decksResultsList: LinearLayout
    private lateinit var deckFilterInput: EditText

    init {
        orientation = VERTICAL
        background = ContextCompat.getDrawable(context, R.drawable.bg_overlay_panel)
        val pad = dp(8)
        setPadding(pad, pad, pad, pad)
        buildHeader()
        buildTabBar()
        buildContentContainers()
        refreshAllData()
        switchTab(0)
    }

    fun reloadDataFromDisk() {
        rules = repo.loadRules()
        calculator = SaveDataCalculator(rules)
        encounters = repo.loadEncounters()
        decks = repo.loadDecks()
        combatants = prefs.loadCombatants().toMutableList()
        refreshRadarResults()
        renderSaveCards()
        renderDeckNotes(deckFilterInput.text?.toString().orEmpty())
        updateScanButtonState()
    }

    fun onOcrStarted() {
        lastOcrStatus = "Memindai 1 frame layar..."
        radarStatusText.text = lastOcrStatus
        scanButton.isEnabled = false
    }

    fun onOcrTextReady(ocrText: String) {
        updateScanButtonState()
        val matches = fuzzyMatcher.match(ocrText, encounters, maxResults = 3, minThreshold = 0.35)
        if (matches.isEmpty()) {
            val snippet = ocrText.replace("\n", " ").trim().take(60)
            lastOcrStatus = if (snippet.isEmpty()) {
                "OCR tidak menemukan teks. Coba cari manual."
            } else {
                "Tidak cocok: \"$snippet\""
            }
            radarStatusText.text = lastOcrStatus
            renderEncounterMatches(emptyList())
        } else {
            lastOcrStatus = "Ditemukan ${matches.size} kandidat OCR"
            radarStatusText.text = lastOcrStatus
            renderEncounterMatches(matches)
        }
    }

    fun onOcrError(message: String) {
        updateScanButtonState()
        lastOcrStatus = message
        radarStatusText.text = message
    }

    fun onScanAvailabilityChanged() {
        updateScanButtonState()
    }

    private fun refreshAllData() {
        updateScanButtonState()
        refreshRadarResults()
        renderSaveCards()
        renderDeckNotes("")
    }

    private fun updateScanButtonState() {
        val ready = canScanScreen()
        scanButton.isEnabled = ready
        scanButton.text = if (ready) "Scan" else "Manual"
        scanButton.alpha = if (ready) 1f else 0.65f
        scanButton.background = roundedBg(
            if (ready) color(R.color.accent_primary) else color(R.color.bg_surface_alt),
            dp(8).toFloat(),
            if (ready) color(R.color.accent_primary) else color(R.color.border_subtle)
        )
        scanButton.setTextColor(if (ready) Color.parseColor("#05131E") else color(R.color.text_secondary))
    }

    private fun buildHeader() {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }

        val title = TextView(context).apply {
            text = "CZN Chaos Coach"
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        val collapseBtn = makeSmallIconButton("—") {
            onRequestFocusMode(false)
            onCollapse()
        }
        val closeBtn = makeSmallIconButton("✕", color(R.color.status_danger)) {
            onRequestFocusMode(false)
            onCloseService()
        }

        header.addView(title)
        header.addView(collapseBtn)
        header.addView(spacerHorizontal(dp(4)))
        header.addView(closeBtn)
        addView(header)
    }

    private fun buildTabBar() {
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }

        tabRadarBtn = makeTabButton("Radar") { switchTab(0) }
        tabSaveBtn = makeTabButton("Save (${rules.limits.maxRemovals})") { switchTab(1) }
        tabSaveBtn.text = "Save"
        tabDecksBtn = makeTabButton("Decks") { switchTab(2) }

        bar.addView(tabRadarBtn)
        bar.addView(spacerHorizontal(dp(4)))
        bar.addView(tabSaveBtn)
        bar.addView(spacerHorizontal(dp(4)))
        bar.addView(tabDecksBtn)
        addView(bar)
    }

    private fun switchTab(index: Int) {
        activeTab = index
        radarContainer.visibility = if (index == 0) View.VISIBLE else View.GONE
        saveContainer.visibility = if (index == 1) View.VISIBLE else View.GONE
        decksContainer.visibility = if (index == 2) View.VISIBLE else View.GONE

        listOf(tabRadarBtn, tabSaveBtn, tabDecksBtn).forEachIndexed { idx, tv ->
            val selected = idx == index
            tv.background = roundedBg(
                if (selected) color(R.color.accent_primary) else color(R.color.bg_surface_alt),
                dp(8).toFloat(),
                if (selected) color(R.color.accent_primary) else color(R.color.border_subtle)
            )
            tv.setTextColor(if (selected) Color.parseColor("#05131E") else color(R.color.text_secondary))
        }
    }

    private fun buildContentContainers() {
        val host = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }

        radarContainer = buildRadarTab()
        saveContainer = buildSaveTab()
        decksContainer = buildDecksTab()

        host.addView(radarContainer)
        host.addView(saveContainer)
        host.addView(decksContainer)
        addView(host)
    }

    // -------------------------------------------------------------------------
    // TAB A — ENCOUNTER RADAR
    // -------------------------------------------------------------------------
    private fun buildRadarTab(): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
        }

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }

        scanButton = TextView(context).apply {
            text = "Scan"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                onRequestFocusMode(false)
                onScanRequested()
            }
        }

        radarSearchInput = makeCompactEditText("Cari manual (2+ huruf)...").apply {
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    lastSearchQuery = s?.toString().orEmpty()
                    refreshRadarResults()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }

        topRow.addView(scanButton)
        topRow.addView(radarSearchInput)
        root.addView(topRow)

        // Tag filter chips
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }
        val chipRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }
        val chipViews = mutableListOf<TextView>()
        fun updateChipStyles() {
            chipViews.forEach { tv ->
                val tag = tv.tag as? String
                val active = tag == selectedTag
                tv.background = roundedBg(
                    if (active) color(R.color.accent_secondary) else color(R.color.bg_surface_alt),
                    dp(12).toFloat(),
                    if (active) color(R.color.accent_secondary) else color(R.color.border_subtle)
                )
                tv.setTextColor(if (active) Color.WHITE else color(R.color.text_secondary))
            }
        }

        tagOptions.forEach { tagName ->
            val chip = TextView(context).apply {
                text = tagName
                tag = tagName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    selectedTag = if (selectedTag == tagName) null else tagName
                    updateChipStyles()
                    refreshRadarResults()
                }
            }
            chipViews.add(chip)
            chipRow.addView(chip)
        }
        updateChipStyles()
        chipScroll.addView(chipRow)
        root.addView(chipScroll)

        radarStatusText = TextView(context).apply {
            text = lastOcrStatus
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }
        root.addView(radarStatusText)

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        radarResultsList = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        scroll.addView(radarResultsList)
        root.addView(scroll)

        return root
    }

    private fun refreshRadarResults() {
        val tag = selectedTag
        val q = lastSearchQuery.trim()

        val filteredByTag = if (tag == null) {
            encounters
        } else {
            encounters.filter { enc ->
                enc.options.any { opt -> opt.tags.any { it.equals(tag, ignoreCase = true) } }
            }
        }

        if (q.length >= 2) {
            val matches = fuzzyMatcher.match(q, filteredByTag, maxResults = 3, minThreshold = 0.30)
            radarStatusText.text = if (matches.isEmpty()) {
                "Tidak ada hasil untuk \"$q\""
            } else {
                "Menampilkan ${matches.size} hasil teratas"
            }
            renderEncounterMatches(matches)
        } else {
            val list = filteredByTag.take(10).map { EncounterMatch(it, 1.0) }
            radarStatusText.text = if (tag != null) {
                "Filter tag: $tag (${filteredByTag.size} encounter)"
            } else {
                "Database: ${encounters.size} encounter (ketik 2+ huruf atau Scan)"
            }
            renderEncounterMatches(list, showPercent = false)
        }
    }

    private fun renderEncounterMatches(matches: List<EncounterMatch>, showPercent: Boolean = true) {
        radarResultsList.removeAllViews()
        val showIcons = prefs.showIconsInOverlay

        if (matches.isEmpty()) {
            radarResultsList.addView(TextView(context).apply {
                text = "Belum ada encounter yang cocok."
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
            return
        }

        matches.forEach { match ->
            val enc = match.encounter
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                background = roundedBg(color(R.color.bg_surface), dp(10).toFloat(), color(R.color.border_subtle))
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }

            val titleRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val titleTv = TextView(context).apply {
                text = enc.title
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            titleRow.addView(titleTv)
            if (showPercent) {
                titleRow.addView(TextView(context).apply {
                    text = "${match.percent}%"
                    setTextColor(color(R.color.accent_primary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    typeface = Typeface.DEFAULT_BOLD
                })
            }
            card.addView(titleRow)

            enc.options.forEach { opt ->
                val optBox = LinearLayout(context).apply {
                    orientation = VERTICAL
                    background = roundedBg(color(R.color.bg_surface_alt), dp(8).toFloat(), color(R.color.border_subtle))
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                    }
                }

                optBox.addView(TextView(context).apply {
                    text = "▸ ${opt.choice}"
                    setTextColor(color(R.color.text_primary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                })

                // Yellow condition badge + optional 28dp equipment icon
                if (!opt.condition.isNullOrBlank()) {
                    val condRow = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = roundedBg(color(R.color.status_warn_bg), dp(6).toFloat(), color(R.color.status_warn))
                        setPadding(dp(5), dp(2), dp(6), dp(2))
                        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(3)
                        }
                    }

                    val eqIcon = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        layoutParams = LayoutParams(dp(24), dp(24)).apply {
                            marginEnd = dp(4)
                        }
                    }
                    val hasEqIcon = showIcons && !opt.conditionIconId.isNullOrBlank() &&
                        iconStore.hasIcon(IconCategory.EQUIPMENT, opt.conditionIconId, opt.condition)
                    if (hasEqIcon) {
                        iconStore.bindIcon(
                            eqIcon,
                            IconCategory.EQUIPMENT,
                            opt.conditionIconId,
                            opt.condition,
                            iconsEnabled = true,
                            hideIfMissing = true
                        )
                        condRow.addView(eqIcon)
                    }

                    condRow.addView(TextView(context).apply {
                        text = opt.condition
                        setTextColor(color(R.color.status_warn))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    })
                    optBox.addView(condRow)
                }

                optBox.addView(TextView(context).apply {
                    text = opt.outcome
                    setTextColor(color(R.color.text_secondary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(2)
                    }
                })

                if (opt.tags.isNotEmpty()) {
                    val tagRow = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(3)
                        }
                    }
                    opt.tags.forEach { t ->
                        val (fg, bg) = tagColors(t)
                        tagRow.addView(TextView(context).apply {
                            text = t
                            setTextColor(fg)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                            background = roundedBg(bg, dp(6).toFloat(), fg)
                            setPadding(dp(5), dp(1), dp(5), dp(1))
                            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                                marginEnd = dp(4)
                            }
                        })
                    }
                    optBox.addView(tagRow)
                }

                card.addView(optBox)
            }

            radarResultsList.addView(card)
        }
    }

    private fun tagColors(tag: String): Pair<Int, Int> {
        return when (tag.lowercase()) {
            "curse", "stress", "penalty" -> color(R.color.status_danger) to color(R.color.status_danger_bg)
            "divine", "epiphany", "copy", "equipment", "buff", "reward" -> color(R.color.status_ok) to color(R.color.status_ok_bg)
            else -> color(R.color.status_neutral) to color(R.color.status_neutral_bg)
        }
    }

    // -------------------------------------------------------------------------
    // TAB B — SAVE DATA TRACKER (3 INDEPENDENT COMBATANTS)
    // -------------------------------------------------------------------------
    private fun buildSaveTab(): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
        }

        val ruleBadge = TextView(context).apply {
            text = "Rules: ${rules.version}"
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }
        root.addView(ruleBadge)

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        saveCardsHost = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        scroll.addView(saveCardsHost)
        root.addView(scroll)
        return root
    }

    private fun renderSaveCards() {
        saveCardsHost.removeAllViews()
        val showIcons = prefs.showIconsInOverlay

        for (i in combatants.indices) {
            val state = calculator.normalize(combatants[i])
            combatants[i] = state
            val breakdown = calculator.calculate(state)

            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                background = roundedBg(color(R.color.bg_surface), dp(10).toFloat(), color(R.color.border_subtle))
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }

            // Header: 34dp avatar + editable name + reset button
            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val avatar = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LayoutParams(dp(34), dp(34)).apply {
                    marginEnd = dp(6)
                }
            }
            iconStore.bindIcon(
                avatar,
                IconCategory.COMBATANTS,
                state.iconId,
                state.name,
                iconsEnabled = showIcons,
                hideIfMissing = false
            )

            val nameInput = makeCompactEditText("Nama Combatant").apply {
                setText(state.name)
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        combatants[i] = combatants[i].copy(name = s?.toString().orEmpty().ifBlank { "Combatant ${i + 1}" })
                        prefs.saveCombatants(combatants)
                    }
                })
            }

            val resetBtn = TextView(context).apply {
                text = "Reset"
                setTextColor(color(R.color.status_danger))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(dp(6), dp(3), dp(6), dp(3))
                background = roundedBg(color(R.color.status_danger_bg), dp(6).toFloat(), color(R.color.status_danger))
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(6)
                }
                setOnClickListener {
                    combatants[i] = prefs.defaultCombatant(i)
                    prefs.saveCombatants(combatants)
                    renderSaveCards()
                }
            }

            header.addView(avatar)
            header.addView(nameInput)
            header.addView(resetBtn)
            card.addView(header)

            // Displayed Cap + used/cap label
            val capRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(5)
                }
            }
            val capLabel = TextView(context).apply {
                text = "Cap:"
                setTextColor(color(R.color.text_secondary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            }
            val capInput = makeCompactEditText("80").apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(state.displayedCap.toString())
                layoutParams = LayoutParams(dp(56), LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(4)
                }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        val cap = s?.toString()?.toIntOrNull()?.coerceAtLeast(0) ?: return
                        combatants[i] = combatants[i].copy(displayedCap = cap)
                        prefs.saveCombatants(combatants)
                        updateBudgetSummary(card, combatants[i])
                    }
                })
            }
            val usedText = TextView(context).apply {
                tag = "used_label"
                text = "${breakdown.totalUsed} / ${breakdown.displayedCap}"
                setTextColor(if (breakdown.isOverCap) color(R.color.status_danger) else color(R.color.accent_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.END
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            capRow.addView(capLabel)
            capRow.addView(capInput)
            capRow.addView(usedText)
            card.addView(capRow)

            // Progress bar
            val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                tag = "budget_bar"
                max = breakdown.displayedCap.coerceAtLeast(1)
                progress = breakdown.totalUsed.coerceAtMost(max)
                progressTintList = android.content.res.ColorStateList.valueOf(
                    if (breakdown.isOverCap) color(R.color.status_danger) else color(R.color.accent_primary)
                )
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(6)).apply {
                    topMargin = dp(3)
                    bottomMargin = dp(4)
                }
            }
            card.addView(progressBar)

            val noteTv = TextView(context).apply {
                tag = "forbidden_note"
                text = "⚠ Forbidden card tetap tersimpan walau lewat cap."
                setTextColor(color(R.color.status_warn))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                visibility = if (breakdown.hasForbiddenOverCapNote) View.VISIBLE else View.GONE
            }
            card.addView(noteTv)

            val c = rules.costs
            // Steppers
            card.addView(makeStepperRow("Neutral (+${c.neutralCard})", state.neutralCards) { delta ->
                updateCombatant(i) { it.copy(neutralCards = it.neutralCards + delta) }
            })
            card.addView(makeStepperRow("Forbidden (+${c.forbiddenCard})", state.forbiddenCards) { delta ->
                updateCombatant(i) { it.copy(forbiddenCards = it.forbiddenCards + delta) }
            })
            card.addView(makeStepperRow("Monster Common (+${c.monsterCommon})", state.monsterCommon) { delta ->
                updateCombatant(i) { it.copy(monsterCommon = it.monsterCommon + delta) }
            })
            card.addView(makeStepperRow("Monster Rare (+${c.monsterRare})", state.monsterRare) { delta ->
                updateCombatant(i) { it.copy(monsterRare = it.monsterRare + delta) }
            })
            card.addView(makeStepperRow("Monster Legend (+${c.monsterLegendary})", state.monsterLegendary) { delta ->
                updateCombatant(i) { it.copy(monsterLegendary = it.monsterLegendary + delta) }
            })
            card.addView(makeStepperRow("Divine Epiphany (+${c.divineEpiphany})", state.divineEpiphanies) { delta ->
                updateCombatant(i) { it.copy(divineEpiphanies = it.divineEpiphanies + delta) }
            })
            card.addView(makeStepperRow("Refinement (+${c.equipmentRefinement})", state.refinements) { delta ->
                updateCombatant(i) { it.copy(refinements = it.refinements + delta) }
            })
            card.addView(makeStepperRow(
                "Total Removals (max ${rules.limits.maxRemovals})",
                state.totalRemovals
            ) { delta ->
                updateCombatant(i) { st ->
                    val newTotal = (st.totalRemovals + delta).coerceIn(0, rules.limits.maxRemovals)
                    val newStarting = st.startingCardsRemoved.coerceAtMost(newTotal)
                    st.copy(totalRemovals = newTotal, startingCardsRemoved = newStarting)
                }
            })
            card.addView(makeStepperRow(
                "Starting Removed (+${c.startingCardRemoved})",
                state.startingCardsRemoved
            ) { delta ->
                updateCombatant(i) { st ->
                    val newStarting = (st.startingCardsRemoved + delta).coerceIn(0, rules.limits.maxRemovals)
                    val newTotal = maxOf(st.totalRemovals, newStarting).coerceAtMost(rules.limits.maxRemovals)
                    st.copy(startingCardsRemoved = newStarting, totalRemovals = newTotal)
                }
            })
            card.addView(makeStepperRow(
                "Duplicates (cost ${breakdown.duplicationCost})",
                state.duplicateCount
            ) { delta ->
                updateCombatant(i) { st ->
                    st.copy(duplicateCount = (st.duplicateCount + delta).coerceIn(0, rules.limits.maxDuplicates))
                }
            })

            saveCardsHost.addView(card)
        }
    }

    private fun updateBudgetSummary(card: LinearLayout, state: CombatantState) {
        val b = calculator.calculate(state)
        val usedTv = card.findViewWithTag<TextView>("used_label")
        usedTv?.text = "${b.totalUsed} / ${b.displayedCap}"
        usedTv?.setTextColor(if (b.isOverCap) color(R.color.status_danger) else color(R.color.accent_primary))

        val bar = card.findViewWithTag<ProgressBar>("budget_bar")
        bar?.max = b.displayedCap.coerceAtLeast(1)
        bar?.progress = b.totalUsed.coerceAtMost(b.displayedCap.coerceAtLeast(1))
        bar?.progressTintList = android.content.res.ColorStateList.valueOf(
            if (b.isOverCap) color(R.color.status_danger) else color(R.color.accent_primary)
        )

        val note = card.findViewWithTag<TextView>("forbidden_note")
        note?.visibility = if (b.hasForbiddenOverCapNote) View.VISIBLE else View.GONE
    }

    private fun updateCombatant(index: Int, transform: (CombatantState) -> CombatantState) {
        combatants[index] = calculator.normalize(transform(combatants[index]))
        prefs.saveCombatants(combatants)
        renderSaveCards()
    }

    private fun makeStepperRow(label: String, value: Int, onDelta: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            }
        }
        val tv = TextView(context).apply {
            text = label
            setTextColor(color(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val minusBtn = makeStepperButton("−") { onDelta(-1) }
        val countTv = TextView(context).apply {
            text = value.toString()
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(dp(24), LayoutParams.WRAP_CONTENT)
        }
        val plusBtn = makeStepperButton("+") { onDelta(1) }

        row.addView(tv)
        row.addView(minusBtn)
        row.addView(countTv)
        row.addView(plusBtn)
        return row
    }

    private fun makeStepperButton(symbol: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = symbol
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedBg(color(R.color.bg_surface_alt), dp(6).toFloat(), color(R.color.border_subtle))
            layoutParams = LayoutParams(dp(24), dp(22))
            setOnClickListener { onClick() }
        }
    }

    // -------------------------------------------------------------------------
    // TAB C — DECK NOTES
    // -------------------------------------------------------------------------
    private fun buildDecksTab(): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
        }

        deckFilterInput = makeCompactEditText("Filter nama Combatant...").apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderDeckNotes(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(deckFilterInput)

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        decksResultsList = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        scroll.addView(decksResultsList)
        root.addView(scroll)
        return root
    }

    private fun renderDeckNotes(filter: String) {
        decksResultsList.removeAllViews()
        val q = filter.trim().lowercase()
        val showIcons = prefs.showIconsInOverlay
        val filtered = if (q.isEmpty()) decks else decks.filter { it.combatant.lowercase().contains(q) }

        if (filtered.isEmpty()) {
            decksResultsList.addView(TextView(context).apply {
                text = "Tidak ada catatan deck."
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            })
            return
        }

        filtered.forEach { deck ->
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                background = roundedBg(color(R.color.bg_surface), dp(10).toFloat(), color(R.color.border_subtle))
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }

            // Header: 36dp avatar + combatant name
            val header = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                }
            }
            val avatar = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LayoutParams(dp(36), dp(36)).apply {
                    marginEnd = dp(8)
                }
            }
            iconStore.bindIcon(
                avatar,
                IconCategory.COMBATANTS,
                deck.iconId,
                deck.combatant,
                iconsEnabled = showIcons,
                hideIfMissing = false
            )
            header.addView(avatar)
            header.addView(TextView(context).apply {
                text = deck.combatant
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
            })
            card.addView(header)

            if (deck.copyPriority.isNotEmpty()) {
                card.addView(makeSectionLabel("Prioritas Copy"))
                deck.copyPriority.forEach { item ->
                    card.addView(makeNamedItemRow(item, IconCategory.CARDS, showIcons))
                }
            }
            if (deck.removePriority.isNotEmpty()) {
                card.addView(makeSectionLabel("Hapus Kartu Awal"))
                deck.removePriority.forEach { item ->
                    card.addView(makeNamedItemRow(item, IconCategory.CARDS, showIcons))
                }
            }
            if (deck.epiphanyTargets.isNotEmpty()) {
                card.addView(makeSectionLabel("Target Epiphany / Divine"))
                card.addView(TextView(context).apply {
                    text = deck.epiphanyTargets.joinToString(" • ")
                    setTextColor(color(R.color.status_ok))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                })
            }
            if (deck.equipmentTargets.isNotEmpty()) {
                card.addView(makeSectionLabel("Equipment Incaran"))
                deck.equipmentTargets.forEach { item ->
                    card.addView(makeNamedItemRow(item, IconCategory.EQUIPMENT, showIcons))
                }
            }
            if (deck.notes.isNotBlank()) {
                card.addView(TextView(context).apply {
                    text = deck.notes
                    setTextColor(color(R.color.text_muted))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4)
                    }
                })
            }

            decksResultsList.addView(card)
        }
    }

    private fun makeSectionLabel(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextColor(color(R.color.accent_primary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        }
    }

    private fun makeNamedItemRow(item: NamedItem, category: IconCategory, showIcons: Boolean): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2)
            }
        }
        val hasLocal = showIcons && iconStore.hasIcon(category, item.iconId, item.name)
        if (hasLocal) {
            val thumb = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LayoutParams(dp(28), dp(28)).apply {
                    marginEnd = dp(6)
                }
            }
            iconStore.bindIcon(thumb, category, item.iconId, item.name, iconsEnabled = true, hideIfMissing = true)
            row.addView(thumb)
        }
        row.addView(TextView(context).apply {
            text = "• ${item.name}"
            setTextColor(color(R.color.text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        })
        return row
    }

    // -------------------------------------------------------------------------
    // UI HELPERS
    // -------------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun makeCompactEditText(hintText: String): EditText {
        return EditText(context).apply {
            hint = hintText
            setHintTextColor(color(R.color.text_muted))
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            background = roundedBg(color(R.color.bg_surface_alt), dp(8).toFloat(), color(R.color.border_subtle))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            isSingleLine = true
            setOnTouchListener { v, _ ->
                onRequestFocusMode(true)
                v.requestFocus()
                false
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onRequestFocusMode(true)
            }
        }
    }

    private fun makeTabButton(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(5), dp(6), dp(5))
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                onRequestFocusMode(false)
                onClick()
            }
        }
    }

    private fun makeSmallIconButton(label: String, textColor: Int = color(R.color.text_secondary), onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedBg(color(R.color.bg_surface_alt), dp(6).toFloat(), color(R.color.border_subtle))
            layoutParams = LayoutParams(dp(26), dp(24))
            setOnClickListener { onClick() }
        }
    }

    private fun spacerHorizontal(widthPx: Int): View = View(context).apply {
        layoutParams = LayoutParams(widthPx, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun roundedBg(fillColor: Int, radiusPx: Float, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = radiusPx
            setStroke(dp(1), strokeColor)
        }
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(context, resId)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
