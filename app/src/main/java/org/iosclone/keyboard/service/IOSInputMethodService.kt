package org.iosclone.keyboard.service

import kotlin.math.roundToInt
import org.iosclone.keyboard.i18n.tr

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.iosclone.keyboard.audio.AudioHapticFeedback
import org.iosclone.keyboard.audio.SoundType
import org.iosclone.keyboard.clipboard.ClipboardManagerHelper
import org.iosclone.keyboard.dictation.DictationPermissionActivity
import org.iosclone.keyboard.dictation.VoiceDictationEngine
import org.iosclone.keyboard.dictionary.DictionaryEngine
import org.iosclone.keyboard.dictionary.Trie
import org.iosclone.keyboard.layout.KeyDefinition
import org.iosclone.keyboard.layout.KeyType
import org.iosclone.keyboard.layout.KeyboardLayoutFactory
import org.iosclone.keyboard.layout.KeyboardMode
import org.iosclone.keyboard.dictionary.inWord
import org.iosclone.keyboard.layout.LanguageLayout
import org.iosclone.keyboard.layout.OneHandedMode
import org.iosclone.keyboard.settings.KeyboardPreferences
import org.iosclone.keyboard.settings.SettingsActivity
import org.iosclone.keyboard.theme.KeyboardTheme
import org.iosclone.keyboard.theme.ThemeColors
import org.iosclone.keyboard.view.ClipboardDrawerView
import org.iosclone.keyboard.view.EmojiPickerView
import org.iosclone.keyboard.view.IOSContextMenu
import org.iosclone.keyboard.view.IOSKeyboardView
import org.iosclone.keyboard.view.SuggestionStripView
import org.iosclone.keyboard.writingtools.WritingToolsPanelView

class IOSInputMethodService : InputMethodService(), KeyboardActionListener {

    private val tag = "IOSInputMethodService"
    private val bottomGapDrawable = BottomGapDrawable()
    private val locationBuf = IntArray(2)
    private val screenBuf = IntArray(2)
    private var underSystemStrip = false
    private var gapRetryPending = false
    private var lastLoggedOverlap = Int.MIN_VALUE
    private var lastLoggedBelowWindow = Int.MIN_VALUE
    private var lastLoggedContentBottom = Int.MIN_VALUE
    private lateinit var preferences: KeyboardPreferences
    private lateinit var themeResolver: KeyboardTheme
    private lateinit var audioHapticFeedback: AudioHapticFeedback
    private lateinit var dictionaryEngine: DictionaryEngine
    private lateinit var clipboardHelper: ClipboardManagerHelper
    private lateinit var voiceDictationEngine: VoiceDictationEngine
    private val liveDictation = org.iosclone.keyboard.dictation.LiveDictationWriter { currentInputConnection }
    private val mainHandler = Handler(Looper.getMainLooper())

    // Views
    private var rootFrame: FrameLayout? = null
    private var rootLayout: LinearLayout? = null
    private var panelDrawable: LiquidGlassPanelDrawable? = null
    private var keyPopupOverlayView: org.iosclone.keyboard.view.KeyPopupOverlayView? = null
    private var suggestionStripView: SuggestionStripView? = null
    /** Holds the prediction bar and, over it, the password-manager accounts. */
    private var predictionBarHost: FrameLayout? = null
    private var autofillBar: org.iosclone.keyboard.view.InlineAutofillBar? = null
    private var contentContainer: LinearLayout? = null
    private var keyboardView: IOSKeyboardView? = null
    private var emojiPickerView: EmojiPickerView? = null
    private var clipboardDrawerView: ClipboardDrawerView? = null
    private var writingToolsView: WritingToolsPanelView? = null
    private var wtDescribeActive = false
    private var wtSource = ""
    private var wtSelection = false
    private var appearanceCache: org.iosclone.keyboard.theme.AppearanceConfig? = null

    /** Appearance settings, parsed once and refreshed when preferences change. */
    private fun appearance() = appearanceCache ?: themeResolver.appearance().also { appearanceCache = it }
    private var openMenu: IOSContextMenu? = null

    // State
    private var currentMode = KeyboardMode.LOWERCASE

    /** Whether the current text field is suitable for auto-capitalization (no passwords/URIs/e-mails). */
    private var autoCapEligibleField = false
    /** Link / email / plain field (KeyboardLayoutFactory.FIELD_*): web fields get "/" "@" and .com keys. */
    private var fieldKind = KeyboardLayoutFactory.FIELD_TEXT
    /** The number pad this field gets instead of the 123 page, or null. */
    private var fieldPad: org.iosclone.keyboard.layout.NumberPad.Kind? = null
    private var currentLanguage = LanguageLayout.QWERTY
    private var oneHandedMode = OneHandedMode.NORMAL
    private var currentTheme: ThemeColors = ThemeColors.Light
    private var emojiSearchActive = false
    private var gifPanelView: org.iosclone.keyboard.view.GifPanelView? = null
    private var gifSearchActive = false
    /** The clipboard page's search or Rename field is taking the keys. */
    private val clipInputActive get() = clipboardDrawerView?.inputMode != null
    /** Tests swap these for canned answers; nothing is called while GIFs are off or have no key. */
    var gifFetch: org.iosclone.keyboard.gif.GifFetch = org.iosclone.keyboard.gif.HttpGifFetch
    var gifDownload: (String) -> ByteArray? = { url -> org.iosclone.keyboard.view.GifPanelView.download(url) }
    /** Link of a GIF the app couldn't take; tapping the bar note types it. */
    private var gifLinkOffer: String? = null

    private val wordBuffer = StringBuilder()
    private val currentWordTouches = mutableListOf<org.iosclone.keyboard.dictionary.TouchPoint>()
    private var lastShiftPressTime = 0L
    private var lastSpacePressTime = 0L
    private var returnActionId = EditorInfo.IME_ACTION_NONE
    private var returnActionLabel = "return"

    /** Settings changed while the keyboard is up (e.g. from the settings preview): restyle live. */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        mainHandler.removeCallbacks(refreshFromPrefs)
        mainHandler.postDelayed(refreshFromPrefs, 120)
    }
    private val refreshFromPrefs = Runnable {
        appearanceCache = null
        if (rootLayout?.isAttachedToWindow == true) {
            applyNonVisualSettings()
            currentTheme = themeResolver.resolveTheme(preferences.themeMode)
            configureWindowTranslucency(window?.window)
            expandSoftInputWindow(rootFrame)
            applyCurrentTheme()
            updateKeyboardLayout()
            rootFrame?.post { updateBottomGap() }
            // Prediction / autocorrect toggles show straight away in the bar.
            if (!preferences.predictiveTextEnabled) suggestionStripView?.clearSuggestions()
            else if (wordBuffer.isEmpty()) { if (!offerGlideAgain()) updateNextWordPredictions() } else updateSuggestions()
        }
    }

    /**
     * Settings that aren't drawn (languages, one-handed side, dictation and translation
     * options): applied when the keyboard opens and again whenever a setting changes
     * while it's open, so every toggle takes effect immediately.
     */
    private fun updateSecondaryLanguages() {
        val langs = preferences.enabledLanguages
        dictionaryEngine.setSecondaryLanguages(
            when {
                !preferences.multilingualTyping -> emptyList()
                currentLanguage.isLatin -> langs.filter { it.isLatin }
                // Russian, Ukrainian, Kazakh… share an alphabet and mix the same way.
                currentLanguage.isCyrillic -> langs.filter { it.isCyrillic }
                else -> emptyList()
            }
        )
    }

    private fun applyNonVisualSettings() {
        dictionaryEngine.conservativePortuguese = preferences.conservativePortuguese
        dictionaryEngine.setLearningSpeed(preferences.learningSpeed)
        suggestionStripView?.onSwipe = if (preferences.swipeUndoRedo) { dir -> undoRedo(redo = dir > 0) } else null
        // Keep the language inside the user's keyboard list.
        val langs = preferences.enabledLanguages
        // Settings switched the keyboard language (App Language follows through to here).
        val active = preferences.activeLanguage
        if (active != currentLanguage && active in langs) {
            if (isComposing()) resetComposition(commit = true)
            currentLanguage = active
            dictionaryEngine.setLanguage(currentLanguage)
        }
        if (currentLanguage !in langs) {
            currentLanguage = langs.first()
            dictionaryEngine.setLanguage(currentLanguage)
        }
        ensureLanguagePacks(currentLanguage)
        oneHandedMode = preferences.oneHandedMode
        audioHapticFeedback.soundPack = preferences.soundPack
        audioHapticFeedback.followSilentMode = preferences.followSilentMode
        audioHapticFeedback.readRingerMode()
        audioHapticFeedback.hapticPattern = preferences.hapticPattern
        audioHapticFeedback.customPulseMs = preferences.hapticCustomMs
        updateSecondaryLanguages()
        voiceDictationEngine.autoCapitalize = preferences.dictationAutoPunctuation
        if (!preferences.dictationEnabled && voiceDictationEngine.isDictationActive) { voiceDictationEngine.stopListening(); setDictationUi(false) }
        if (!preferences.translationEnabled && translateActive) endTranslate()
        applyIncognito()
    }

    override fun onCreate() {
        super.onCreate()
        running = java.lang.ref.WeakReference(this)
        org.iosclone.keyboard.view.Motion.fontDir = org.iosclone.keyboard.settings.CustomFonts.dir(this)
        preferences = KeyboardPreferences(this)
        org.iosclone.keyboard.settings.FirstRun.decide(this, preferences)
        themeResolver = KeyboardTheme(this)
        audioHapticFeedback = AudioHapticFeedback(this)
        dictionaryEngine = DictionaryEngine.shared(this)
        // A language that just finished loading (e.g. right after its download): the bar was
        // empty while it loaded, so show its predictions now if nothing is being typed.
        dictionaryEngine.onLanguageLoaded = { lang ->
            mainHandler.post { if (lang == currentLanguage && wordBuffer.isEmpty() && !offerGlideAgain()) updateNextWordPredictions() }
        }
        clipboardHelper = ClipboardManagerHelper(this)
        voiceDictationEngine = VoiceDictationEngine(this)

        preferences.setUpKeyboardLanguageOnce()
        currentLanguage = preferences.activeLanguage
        oneHandedMode = preferences.oneHandedMode
        dictionaryEngine.setLanguage(currentLanguage)
        getSharedPreferences("ios_keyboard_prefs", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)

        org.iosclone.keyboard.settings.UpdateJobService.sync(this)
        clipboardHelper.historyEnabled = { preferences.clipboardHistoryEnabled }
        // Listens for the keyboard's whole life (copies made while it is hidden reach the
        // history); the Paste chip itself only shows while the keyboard is up.
        clipboardHelper.onClipChanged = { mainHandler.post { refreshQuickPaste() } }
        // Copied photos: kept only with history on and not in incognito.
        clipboardHelper.imagesAllowed = { preferences.clipboardHistoryEnabled && !isIncognito() }
        clipboardHelper.onImageSaved = {
            clipboardDrawerView?.takeIf { it.visibility == View.VISIBLE }?.refreshClips()
            offerPhoto()
        }
        org.iosclone.keyboard.clipboard.ClipboardManagerHelper.onPhotoPicked = {
            clipboardDrawerView?.refreshClips()
        }
        clipboardHelper.startListening()
        clipboardHelper.removeOrphanFiles()

        // Dictation
        voiceDictationEngine.textBeforeProvider = {
            liveDictation.clearLive()
            try { currentInputConnection?.getTextBeforeCursor(64, 0)?.toString() ?: "" } catch (_: Exception) { "" }
        }
        voiceDictationEngine.onTextRecognized = { text ->
            liveDictation.final(text)
            updateNextWordPredictions()
        }
        voiceDictationEngine.onCommandRecognized = { command ->
            val ic = currentInputConnection
            // The spoken command itself may be showing as live words: take those away first.
            if (command != VoiceDictationEngine.VoiceCommand.STOP) liveDictation.clearLive()
            when (command) {
                VoiceDictationEngine.VoiceCommand.DELETE_LAST_WORD -> {
                    val before = ic?.getTextBeforeCursor(50, 0)?.toString() ?: ""
                    val trimmed = before.trimEnd()
                    val lastWord = trimmed.substringAfterLast(' ', trimmed)
                    if (lastWord.isNotEmpty()) ic?.deleteSurroundingText(before.length - trimmed.length + lastWord.length, 0)
                }
                VoiceDictationEngine.VoiceCommand.SELECT_ALL -> ic?.performContextMenuAction(android.R.id.selectAll)
                VoiceDictationEngine.VoiceCommand.CLEAR_ALL -> {
                    ic?.performContextMenuAction(android.R.id.selectAll)
                    ic?.commitText("", 1)
                }
                VoiceDictationEngine.VoiceCommand.NEW_LINE -> ic?.commitText("\n", 1)
                VoiceDictationEngine.VoiceCommand.NEW_PARAGRAPH -> ic?.commitText("\n\n", 1)
                VoiceDictationEngine.VoiceCommand.STOP -> setDictationUi(false)
            }
        }
        voiceDictationEngine.onPartialTextRecognized = { partial ->
            suggestionStripView?.setDictationStatus(partial)
            // iOS: the words appear in the field as they're spoken.
            if (!wtDescribeActive && !emojiSearchActive && !gifSearchActive && !clipInputActive) liveDictation.partial(partial)
        }
        voiceDictationEngine.onStatusChanged = { status ->
            if (voiceDictationEngine.isDictationActive) suggestionStripView?.setDictationStatus(status)
        }
        voiceDictationEngine.onPermissionNeeded = { requestAudioPermission() }
        voiceDictationEngine.enginePreference = {
            org.iosclone.keyboard.dictation.VoskModels.preferHighAccuracy = preferences.voskHighAccuracy
            preferences.dictationEngine
        }
        voiceDictationEngine.onUnavailable = { message ->
            setDictationUi(false)
            showStripMessage(message)
        }
        voiceDictationEngine.onDictationStateChanged = { listening -> if (!listening) setDictationUi(false) }
    }

    override fun onConfigureWindow(win: Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        super.onConfigureWindow(win, isFullscreen, isCandidatesOnly)
        configureWindowTranslucency(win)
    }

    private fun configureWindowTranslucency(win: Window?) {
        if (win == null) return
        win.setFormat(PixelFormat.TRANSLUCENT)
        // Transparent everywhere except the strip *below* our content (the system
        // navigation-bar / gesture-handle area), which gets the keyboard colour so the
        // keyboard visually reaches the bottom edge instead of floating over a gap.
        val bg = if (useWindowBlur()) blurShapeDrawable() else bottomGapDrawable
        windowBackground = bg
        win.setBackgroundDrawable(bg)
        win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                // Never blur the whole screen; only the window background (keyboard area).
                win.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                // The blur covers the whole window, so it is only switched on once the
                // window is known to be keyboard-sized (see checkBlurWindowSize).
                win.setBackgroundBlurRadius(if (useWindowBlur() && blurWindowVerified) blurRadiusPx() else 0)
                watchBlurWindowSize(win)
                listenForSystemBlurChanges()
            } catch (_: Throwable) {}
        }
    }

    private fun blurRadiusPx() = (30 * resources.displayMetrics.density).toInt()

    /** Battery Saver, "Reduce transparency" etc. switch cross-window blur on/off: follow live. */
    private var blurListener: java.util.function.Consumer<Boolean>? = null

    private fun listenForSystemBlurChanges() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blurListener != null) return
        val wm = getSystemService(WindowManager::class.java) ?: return
        val l = java.util.function.Consumer<Boolean> { _ ->
            mainHandler.post {
                configureWindowTranslucency(window?.window)
                expandSoftInputWindow(rootFrame)
                applyCurrentTheme()
            }
        }
        try { wm.addCrossWindowBlurEnabledListener(mainExecutor, l); blurListener = l } catch (_: Throwable) {}
        listenForHeat()
    }

    /**
     * Live blur is the keyboard's biggest steady cost: the graphics chip redoes it for every
     * frame the app behind draws. While the phone reports being warm the glass is frosted
     * instead, and the blur comes back once it has cooled down completely.
     */
    private var phoneIsWarm = false
    private var heatListener: android.os.PowerManager.OnThermalStatusChangedListener? = null

    fun onHeat(status: Int) {
        val warm = if (phoneIsWarm) status > android.os.PowerManager.THERMAL_STATUS_NONE else status >= android.os.PowerManager.THERMAL_STATUS_MODERATE
        if (warm == phoneIsWarm) return
        phoneIsWarm = warm
        configureWindowTranslucency(window?.window)
        expandSoftInputWindow(rootFrame)
        applyCurrentTheme()
    }

    private fun listenForHeat() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || heatListener != null) return
        val pm = getSystemService(android.os.PowerManager::class.java) ?: return
        val l = android.os.PowerManager.OnThermalStatusChangedListener { s -> mainHandler.post { onHeat(s) } }
        try { pm.addThermalStatusListener(mainExecutor, l); heatListener = l } catch (_: Throwable) {}
    }

    /** Window blur verified to cover only the keyboard on this device (this session). */
    private var blurWindowVerified = false
    private var blurSizeWatcherAdded = false

    /**
     * Some systems (Xiaomi HyperOS / MIUI and others) keep the IME window taller than the
     * keyboard even when it asks to wrap its content; window blur there would blur the
     * app above the keyboard too. Measured each session once the window has really been
     * asked to wrap (an earlier version measured too early, flagged every phone and
     * stored it — that stored flag is ignored now). Those phones get the backdrop blur.
     */
    private var windowTooTall = false

    private fun watchBlurWindowSize(win: Window) {
        if (blurSizeWatcherAdded) return
        blurSizeWatcherAdded = true
        win.decorView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val content = rootLayout ?: return@addOnLayoutChangeListener
            if (content.height > 0 && v.height > 0) checkBlurWindowSize(v.height, content.height)
            updateBlurBackdrop()
        }
    }

    /**
     * Called with the IME window's and the keyboard's laid-out heights. [wrapRequested]:
     * the window has been asked to wrap the keyboard (else this is the old full-height
     * layout and says nothing about the phone).
     */
    fun checkBlurWindowSize(windowHeight: Int, keyboardHeight: Int,
                            wrapRequested: Boolean = window?.window?.attributes?.height == ViewGroup.LayoutParams.WRAP_CONTENT) {
        blurDebug = "window ${windowHeight}px, keyboard ${keyboardHeight}px" + if (!wrapRequested) ", not wrapped yet" else ""
        if (!blurWanted() || windowTooTall || !wrapRequested) return
        val win = window?.window
        if (blurFitsWindow(windowHeight, keyboardHeight, resources.displayMetrics.density)) {
            if (!blurWindowVerified) {
                blurWindowVerified = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) try { win?.setBackgroundBlurRadius(blurRadiusPx()) } catch (_: Throwable) {}
                mainHandler.post { applyCurrentTheme() }
            }
        } else {
            android.util.Log.i("IOSKeyboard", "IME window ${windowHeight}px for a ${keyboardHeight}px keyboard: using the backdrop blur")
            windowTooTall = true
            blurWindowVerified = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) try { win?.setBackgroundBlurRadius(0) } catch (_: Throwable) {}
            mainHandler.post {
                configureWindowTranslucency(window?.window)
                expandSoftInputWindow(rootFrame)
                applyCurrentTheme()
            }
        }
    }

    private val blurBackdrop by lazy { BlurBackdrop(this) }
    private var backdropRefused = false

    /**
     * Phones that keep the keyboard window full-screen get the blur from a keyboard-sized
     * window behind the keyboard instead (see BlurBackdrop).
     */
    private fun useBackdropBlur(): Boolean {
        if (backdropRefused) return false
        return windowTooTall && blurWanted()
    }

    private var backdropPlacePending = false

    /**
     * Keeps the backdrop exactly under the keyboard panel. Layout passes (Return, caps,
     * the prediction bar, the app resizing its text box) are coalesced into one move per
     * frame, and a half-laid-out moment never tears the backdrop down: that used to drop
     * the blur, switch the glass to its frosted colour and fade the blur back in — a dark
     * shade flashing over the keys on every Return (1.5.8 bug, video). It is hidden only
     * when the keyboard itself hides (onFinishInputView / onWindowHidden) or blur goes off.
     */
    private fun updateBlurBackdrop() {
        if (!useBackdropBlur()) {
            if (blurBackdrop.isShowing) blurBackdrop.hide()
            return
        }
        if (backdropPlacePending) return
        val content = rootLayout ?: return
        backdropPlacePending = true
        content.postOnAnimation { backdropPlacePending = false; placeBlurBackdrop() }
    }

    private fun placeBlurBackdrop() {
        val content = rootLayout ?: return
        if (!useBackdropBlur()) { if (blurBackdrop.isShowing) blurBackdrop.hide(); return }
        // Mid-layout or hidden for a moment: leave the backdrop as it is.
        if (!(inputViewShownForTest ?: isInputViewShown) || !content.isShown || content.height == 0 || content.width == 0) return
        val wasShowing = blurBackdrop.isShowing
        val loc = IntArray(2); content.getLocationOnScreen(loc)
        val r = android.graphics.Rect(loc[0], loc[1], loc[0] + content.width, loc[1] + content.height)
        if (!blurBackdrop.show(window?.window?.decorView?.windowToken ?: backdropTokenForTest, r, 26f * resources.displayMetrics.density, blurRadiusPx())) {
            blurDebug += ", backdrop refused"
            backdropRefused = true
            applyCurrentTheme()
        } else if (!wasShowing) applyCurrentTheme() // the glass can clear up now that the blur is there
    }

    /** Tests: backdrop window state. */
    fun backdropForTest(): Pair<Boolean, Int> = blurBackdrop.isShowing to blurBackdrop.createdCount
    /** Tests: the harness has no real IME window (no token, never "shown"). */
    var backdropTokenForTest: android.os.IBinder? = null
    var inputViewShownForTest: Boolean? = null


    /** Tests: dictation shows [partial] live, then recognises [final] (commands included). */
    fun dictateForTest(partial: String, final: String) {
        voiceDictationEngine.onPartialTextRecognized?.invoke(partial)
        voiceDictationEngine.speakForTest(final)
    }

    /**
     * A blur is really behind the glass right now: the window blur once the window was
     * measured keyboard-sized (and the radius set), or the backdrop window while it shows.
     * Until then the glass stays frosted — "blur allowed" alone used to make the panel
     * 88% see-through with nothing blurring behind it (it looked like plain transparency).
     */
    private fun hasRealBlur() = isWindowBlurActive() || (useBackdropBlur() && blurBackdrop.isShowing)

    /** For the Settings status line: what the glass is doing on this phone right now. */
    enum class BlurStatus { WORKING, WAITING, OFF_IN_SETTINGS, OFF_BY_ANDROID, WARM, UNSUPPORTED }

    /** Short technical note for testers (Settings shows it when blur isn't running). */
    @Volatile var blurDebug: String = "keyboard not measured yet"
        private set

    fun blurStatus(): BlurStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return BlurStatus.UNSUPPORTED
        if (!::themeResolver.isInitialized) return BlurStatus.WAITING
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur) return BlurStatus.OFF_IN_SETTINGS
        if (phoneIsWarm) return BlurStatus.WARM
        if (!blurWanted()) return BlurStatus.OFF_BY_ANDROID
        return if (hasRealBlur()) BlurStatus.WORKING else BlurStatus.WAITING
    }

    /** Tests: pretend the system does (or doesn't) support cross-window blur. */
    var crossWindowBlurForTest: Boolean? = null

    /** True when the blur rectangle (the window) is about the keyboard's size. */
    fun isWindowBlurActive(): Boolean = useWindowBlur() && blurWindowVerified

    /** Tests: the blur that applies now ("window", "backdrop" or "none"). */
    fun blurModeForTest(): String = when { useWindowBlur() -> "window"; useBackdropBlur() -> "backdrop"; else -> "none" }

    /** Tests: the panel colour actually drawn behind the keys. */
    fun panelFillForTest(): Int = panelDrawable?.fillColor ?: 0

    /**
     * Liquid Glass blur: Android 12+ can blur what is behind a window (the app under the
     * keyboard). It needs the window to be exactly keyboard-sized, so in this mode the
     * IME window wraps its content instead of using the full-height window from the
     * bottom-gap fix. Off when the user turns blur off, when Liquid Glass is off, or when
     * the system disables cross-window blur (e.g. battery saver).
     */
    private fun useWindowBlur(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !::themeResolver.isInitialized) return false
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur || isFloating()) return false
        return blurWanted() && !windowTooTall
    }

    /** Liquid Glass with blur is on and the system allows cross-window blur right now. */
    private fun blurWanted(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !::themeResolver.isInitialized) return false
        val cfg = appearance()
        if (!cfg.glassBackground || !cfg.glassBlur || isFullscreenMode) return false
        crossWindowBlurForTest?.let { return it }
        val wm = getSystemService(WindowManager::class.java) ?: return false
        if (phoneIsWarm) return false
        return try { wm.isCrossWindowBlurEnabled } catch (_: Throwable) { false }
    }

    /**
     * Blur mode window background: the nearly transparent rounded shape the system blur
     * follows, with the bottom-gap fill on top so the strip under the keys (gesture handle
     * area) gets the glass panel colour instead of reading as black.
     */
    private fun blurShapeDrawable(): android.graphics.drawable.Drawable {
        val shape = android.graphics.drawable.GradientDrawable().apply {
            setColor(0x01FFFFFF)
            cornerRadius = 26f * resources.displayMetrics.density
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(shape, bottomGapDrawable))
    }

    /** Tests: the drawable last set as the window background, and the bottom fill. */
    private var windowBackground: android.graphics.drawable.Drawable? = null
    internal fun windowBackgroundForTest(): android.graphics.drawable.Drawable? { configureWindowTranslucency(window?.window); return windowBackground }
    internal fun bottomGapDrawableForTest(): android.graphics.drawable.Drawable = bottomGapDrawable
    internal fun bottomGapColorForTest(): Int = bottomGapDrawable.color
    internal fun navAreaForTest(inWindow: Boolean) { navAreaInWindow = inWindow; applySystemBarColors() }
    internal fun bottomGapFillTopForTest(): Int = bottomGapDrawable.fillTop

    /** The navigation area is part of the keyboard's window (measured in [updateBottomGap]). */
    private var navAreaInWindow = false

    @Suppress("DEPRECATION")
    private fun applySystemBarColors() {
        val win = window?.window ?: return
        // Solid keyboards: opaque so the navigation-bar area cannot read as a gap.
        // Liquid Glass: the same see-through glass colour as the panel.
        val glass = appearance().glassBackground
        val bg = if (glass) panelDrawable?.fillColor ?: currentTheme.keyboardBackground else opaqueBackground()
        bottomGapDrawable.color = bg
        // Pre-Android 15: the system draws the nav bar outside our window, so tint it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // The nav area inside our window is already filled by the panel or the bottom fill;
            // a second coat of see-through glass made the strip darker than the keys above it.
            win.navigationBarColor = if (glass && navAreaInWindow) Color.TRANSPARENT else bg
        }
        WindowInsetsControllerCompat(win, win.decorView).isAppearanceLightNavigationBars = !currentTheme.isDark
    }

    /** App language the keyboard's own text (panels, menus) was built in. */
    private var builtLanguage = ""

    override fun onCreateInputView(): View {
        org.iosclone.keyboard.i18n.I18n.init(this)
        builtLanguage = org.iosclone.keyboard.i18n.I18n.current
        // Panels are built lazily inside the old view tree: start them afresh.
        emojiPickerView = null; clipboardDrawerView = null; writingToolsView = null; translatePanel = null; gifPanelView = null; gifSearchActive = false
        configureWindowTranslucency(window?.window)
        currentTheme = themeResolver.resolveTheme(preferences.themeMode)
        val density = resources.displayMetrics.density

        val frame = org.iosclone.keyboard.view.DismissibleKeyboardFrame(this).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        rootFrame = frame

        panelDrawable = LiquidGlassPanelDrawable(density)
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
            background = panelDrawable
        }
        // The backdrop follows the panel through every layout (coalesced per frame).
        rootLayout?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBlurBackdrop() }
        frame.addView(rootLayout)

        keyPopupOverlayView = org.iosclone.keyboard.view.KeyPopupOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            setTheme(currentTheme)
        }
        frame.addView(keyPopupOverlayView)

        // Language data downloading (tiny APK): covers the keyboard, swallows touches.
        languageOverlay = org.iosclone.keyboard.view.LanguageDownloadOverlay(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM)
            applyTheme(currentTheme)
            onRetry = { ensureLanguagePacks(currentLanguage) }
            onUsePrevious = { languageBeforeDownload?.let { prev -> languageBeforeDownload = null; onLanguageSelected(prev) } }
        }
        frame.addView(languageOverlay)
        rootLayout?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> sizeLanguageOverlay(v) }

        // 0. Grab handle (floating keyboard only): drag it to move the keyboard anywhere.
        floatHandle = FloatHandleView(this).apply {
            // A generous grab area (the pill is small, the strip you can drag is not).
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (26 * density).toInt())
            visibility = View.GONE
            onMoved = { dx, dy -> moveFloatingKeyboard(dx, dy) }
            onReleased = { saveFloatingPosition() }
        }
        rootLayout?.addView(floatHandle)

        // 1. Prediction bar
        predictionBarHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (46 * density).toInt())
            clipChildren = false
        }
        suggestionStripView = SuggestionStripView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            onTransientChanged = { syncAutofillBar() }
            onCandidateSelected = { candidate -> commitCandidate(candidate) }
            onCandidateHeld = { candidate, slot -> openWordMenu(candidate, slot) }
            onQuickPasteSelected = { pasteRecent() }
            onClipboardRequested = { showClipboardDrawer() }
            onToolsRequested = { showToolsBar(null) }
            onStatusTapped = {
                // tr("Download the offline voice model…") and similar hints open Settings.
                val link = gifLinkOffer
                if (link != null && photoStatus != null) {
                    gifLinkOffer = null
                    currentInputConnection?.commitText(link, 1)
                    mainHandler.removeCallbacks(clearPhotoStatus)
                    clearPhotoStatus.run()
                } else if (!voiceDictationEngine.isDictationActive && photoStatus == null) openSettings()
            }
            onWritingToolsRequested = { openWritingTools() }
            onBarButton = { id -> runTool(id) }
            onSwipe = if (preferences.swipeUndoRedo) { dir -> undoRedo(redo = dir > 0) } else null
        }
        predictionBarHost?.addView(suggestionStripView)
        autofillBar = org.iosclone.keyboard.view.InlineAutofillBar(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
            onContentChanged = { syncAutofillBar() }
            onPaste = { pasteRecent() }
            applyTheme(currentTheme)
        }
        predictionBarHost?.addView(autofillBar)
        rootLayout?.addView(predictionBarHost)

        // 3. Content: emoji / clipboard panels stacked above the key area
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        keyboardView = IOSKeyboardView(this).apply {
            actionListener = this@IOSInputMethodService
            audioHapticFeedback = this@IOSInputMethodService.audioHapticFeedback
            preferences = this@IOSInputMethodService.preferences
            popupOverlay = keyPopupOverlayView
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        contentContainer?.addView(keyboardView)
        rootLayout?.addView(contentContainer)

        val container = rootFrame ?: rootLayout!!
        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            container.post { updateBottomGap() }
            insets
        }
        container.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBottomGap() }
        // Android shows its own buttons again now and then; hidden stays hidden.
        container.viewTreeObserver.addOnGlobalLayoutListener { if (preferences.hideSystemButtons) window?.window?.let { systemButtonsHidden(it) } }
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                ViewCompat.requestApplyInsets(v)
                v.post { updateBottomGap() }
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })

        frame.bar = predictionBarHost
        frame.keys = keyboardView
        frame.slide = rootLayout
        frame.canClose = { canSwipeClose() }
        frame.glideTyping = { preferences.gestureTypingEnabled }
        frame.longPressMs = { preferences.longPressDelayMs }
        frame.onClose = { requestHideSelf(0) }

        updateKeyboardLayout()
        applyCurrentTheme()
        return container
    }

    /** Swipe Down to Close: on, and only over the plain keys (no page, accent bar or loupe up). */
    private fun canSwipeClose(): Boolean {
        val strip = suggestionStripView ?: return false
        return preferences.swipeDownToClose && keyboardView?.visibility == View.VISIBLE &&
            keyboardView?.isTrackpadMode != true && !strip.showsTransientContent && strip.isShown &&
            !translateActive && !emojiSearchActive && !gifSearchActive && !clipInputActive && languageOverlay?.visibility != View.VISIBLE
    }

    /** Tests: the root frame (pull down to close). */
    fun dismissFrameForTest() = rootFrame as? org.iosclone.keyboard.view.DismissibleKeyboardFrame
    fun autofillBarForTest() = autofillBar

    // ---------------------------------------------------------------- password managers (Android 11+)

    /**
     * Accounts cover the bar; a pinned icon alone sits at the right end and the predictions
     * stay. The accent bar, dictation status and trackpad loupe always win.
     */
    private fun syncAutofillBar() {
        val bar = autofillBar ?: return
        val strip = suggestionStripView ?: return
        val lp = bar.layoutParams as? FrameLayout.LayoutParams ?: return
        val transient = strip.showsTransientContent
        when {
            bar.hasAccounts && !transient -> {
                if (lp.width != FrameLayout.LayoutParams.MATCH_PARENT) { lp.width = FrameLayout.LayoutParams.MATCH_PARENT; bar.layoutParams = lp }
                bar.visibility = View.VISIBLE
                strip.autofillActive = true
                strip.reservedRight = 0
            }
            bar.pinnedOnly && !transient -> {
                val w = bar.pinnedWidth
                if (lp.width != w) { lp.width = w; bar.layoutParams = lp }
                bar.visibility = View.VISIBLE
                strip.autofillActive = false
                strip.reservedRight = w
            }
            else -> {
                bar.visibility = View.GONE
                strip.autofillActive = false
                strip.reservedRight = 0
            }
        }
    }

    private fun clearAutofill() {
        autofillBar?.clear()
        syncAutofillBar()
    }

    private fun autofillChipHeight(): Int {
        val d = resources.displayMetrics.density
        val bar = predictionBarHost?.height?.takeIf { it > 0 } ?: (46 * d).toInt()
        return bar - (10 * d).toInt()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: android.os.Bundle): android.view.inputmethod.InlineSuggestionsRequest? {
        return try {
            val d = resources.displayMetrics.density
            val chipHeight = autofillChipHeight()
            val gap = (6 * d).toInt()
            val pad = (12 * d).toInt()
            val t = currentTheme
            val bg = android.graphics.drawable.Icon.createWithResource(this, org.iosclone.keyboard.R.drawable.ic_chip_glass)
                .setTint(t.keyBackground)
            val chip = androidx.autofill.inline.common.ViewStyle.Builder().setBackground(bg).setPadding(pad, 0, pad, 0).build()
            val single = androidx.autofill.inline.common.ViewStyle.Builder().setBackground(
                android.graphics.drawable.Icon.createWithResource(this, org.iosclone.keyboard.R.drawable.ic_chip_glass).setTint(t.keyBackground)
            ).setPadding((7 * d).toInt(), 0, (7 * d).toInt(), 0).build()
            val icon = (18 * d).toInt()
            val style = androidx.autofill.inline.v1.InlineSuggestionUi.newStyleBuilder()
                .setSingleIconChipStyle(single)
                .setSingleIconChipIconStyle(androidx.autofill.inline.common.ImageViewStyle.Builder()
                    .setMaxWidth(icon).setMaxHeight(icon).build())
                .setChipStyle(chip)
                .setStartIconStyle(androidx.autofill.inline.common.ImageViewStyle.Builder()
                    .setMaxWidth(icon).setMaxHeight(icon).setLayoutMargin(0, 0, gap, 0).build())
                .setTitleStyle(androidx.autofill.inline.common.TextViewStyle.Builder()
                    .setTextColor(t.textPrimary).setTextSize(15f).setTypeface("sans-serif-medium", android.graphics.Typeface.NORMAL).build())
                .setSubtitleStyle(androidx.autofill.inline.common.TextViewStyle.Builder().setLayoutMargin(gap, 0, 0, 0)
                    .setTextColor(t.textSecondary).setTextSize(12f).build())
                .setEndIconStyle(androidx.autofill.inline.common.ImageViewStyle.Builder()
                    .setMaxWidth(icon).setMaxHeight(icon).setLayoutMargin(gap, 0, 0, 0).build())
                .build()
            val spec = android.widget.inline.InlinePresentationSpec.Builder(
                android.util.Size((32 * d).toInt(), chipHeight),
                android.util.Size((resources.displayMetrics.widthPixels * 0.7f).toInt(), chipHeight)
            ).setStyle(androidx.autofill.inline.UiVersions.newStylesBuilder().addStyle(style).build()).build()
            android.view.inputmethod.InlineSuggestionsRequest.Builder(listOf(spec))
                .setMaxSuggestionCount(android.view.inputmethod.InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED)
                .setSupportedLocales(android.os.LocaleList.getDefault())
                .build()
        } catch (_: RuntimeException) { null }
    }

    /** The keyboard never reads the credentials: tapping a chip is handled by the provider. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: android.view.inputmethod.InlineSuggestionsResponse): Boolean {
        val bar = autofillBar ?: return false
        bar.show(response.inlineSuggestions, autofillChipHeight())
        return true
    }

    override fun setInputView(view: View?) {
        super.setInputView(view)
        expandSoftInputWindow(view)
    }

    /**
     * Expands the SoftInputWindow to the full screen height and bottom-anchors the
     * input area, the approach used by simple-keyboard / HeliBoard / OpenBoard.
     *
     * Depending on Android version, OEM and navigation mode, the system may place the
     * IME window above the system navigation bar, leaving a transparent system-owned
     * strip under the keyboard that cannot be painted from inside the IME (issue #1).
     * A full-height window always reaches the physical bottom edge, and with the
     * keyboard content bottom-anchored inside it, the whole area under the key rows
     * belongs to our own view tree and is painted by the keyboard background itself.
     */
    private fun expandSoftInputWindow(inputView: View?) {
        val win = window?.window ?: return
        val blur = useWindowBlur()
        val winParams = win.attributes
        val winHeight = if (blur) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        if (winParams.height != winHeight) {
            winParams.height = winHeight
            win.attributes = winParams
        }
        if (inputView == null) return
        // In non-fullscreen mode the input area and our input view expand to the whole
        // window and sit at its bottom; in fullscreen mode they stay wrap-content so the
        // extracted-text area can coexist above. See setInputView and the framework's
        // internal input_method layout.
        val layoutHeight =
            if (isFullscreenMode || blur) ViewGroup.LayoutParams.WRAP_CONTENT
            else ViewGroup.LayoutParams.MATCH_PARENT
        val inputArea = win.findViewById<View?>(android.R.id.inputArea)
        if (inputArea != null) {
            anchorInputAreaToBottom(inputArea, layoutHeight)
        }
        val lp = inputView.layoutParams
        if (lp != null && lp.height != layoutHeight) {
            lp.height = layoutHeight
            inputView.layoutParams = lp
        }
    }

    private fun anchorInputAreaToBottom(inputArea: View, height: Int) {
        when (val lp = inputArea.layoutParams) {
            is LinearLayout.LayoutParams -> {
                if (lp.height != height || lp.gravity != Gravity.BOTTOM) {
                    lp.height = height
                    lp.gravity = Gravity.BOTTOM
                    inputArea.layoutParams = lp
                }
            }
            is FrameLayout.LayoutParams -> {
                if (lp.height != height || lp.gravity != Gravity.BOTTOM) {
                    lp.height = height
                    lp.gravity = Gravity.BOTTOM
                    inputArea.layoutParams = lp
                }
            }
            else -> {
                if (lp.height != height) {
                    lp.height = height
                    inputArea.layoutParams = lp
                }
            }
        }
    }

    /** The keyboard's last laid-out height, for insets asked before the next layout. */
    private var lastKeyboardHeight = 0

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        // The window now covers the whole screen (see expandSoftInputWindow); apps must
        // still be told that only the region below the keyboard content is occupied, and
        // only that region may intercept touches, so taps above the keyboard reach the
        // app and adjust-resize apps only shrink by the visible keyboard height.
        val content = rootLayout ?: return
        if (!content.isAttachedToWindow || content.height == 0) {
            // Not laid out yet: report the height it's about to have, so apps (Instagram's
            // comment box…) move up with the keyboard right away instead of a moment later.
            val decorH = window?.window?.decorView?.height ?: 0
            // Never fall back to the framework's guess here: with our full-height window it
            // can claim the whole screen for a moment, and apps that move their text box
            // only while the keyboard slides in (Instagram) then put it in the wrong place.
            val expected = content.measuredHeight.takeIf { it > 0 } ?: lastKeyboardHeight.takeIf { it > 0 } ?: return
            val top = (if (window?.window?.attributes?.height == ViewGroup.LayoutParams.MATCH_PARENT) decorH - expected else 0).coerceAtLeast(0)
            if (isFloating() || decorH == 0) return
            outInsets.contentTopInsets = top
            outInsets.visibleTopInsets = top
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, top, content.measuredWidth, top + expected)
            return
        }
        content.getLocationInWindow(locationBuf)
        if (isFloating()) {
            // Floating: the app keeps its full height and stays usable around the keyboard;
            // only the keyboard itself catches touches.
            val full = window?.window?.decorView?.height ?: return
            outInsets.contentTopInsets = full
            outInsets.visibleTopInsets = full
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(locationBuf[0], locationBuf[1], locationBuf[0] + content.width, locationBuf[1] + content.height)
            return
        }
        val visibleTop = locationBuf[1].coerceAtLeast(0)
        val visibleBottom = visibleTop + content.height
        lastKeyboardHeight = content.height
        outInsets.contentTopInsets = visibleTop
        outInsets.visibleTopInsets = visibleTop
        if (content.isShown) {
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
            outInsets.touchableRegion.set(0, visibleTop, content.width, visibleBottom)
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        punctSpaceRemoved = null
        if (!restarting) { lastKeyWasSpace = false; autoSpaced = false }
        super.onStartInput(attribute, restarting)
        // A new field, or the app set this one's text itself: the word being composed isn't ours any more.
        if (isComposing()) { dropComposition(); if (restarting) currentInputConnection?.finishComposingText() }
        cursorWordFix = null
        if (!restarting) { selectMode = false; hardwareKeys.reset(); closeHeldAccents() }
        // Some apps restart the field after every letter: the word goes on (checked in onStartInputView).
        if (restarting) return
        dictionaryEngine.undoManager.reset()
        keptAfterUndo = null // a word undone in a private field must not count in the next one
        editingFrom = null
        wordBuffer.clear()
        currentWordTouches.clear()
        suggestionStripView?.clearSuggestions()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        if (!restarting) editHistory.clear()
        ensureLanguagePacks(currentLanguage)
        if (!restarting) {
            org.iosclone.keyboard.settings.FirstRun.restoreAfterUpdate(this, preferences)
            org.iosclone.keyboard.settings.Packs.refreshAfterUpdate(this, preferences) { path ->
                if (path in DictionaryEngine.packsFor(currentLanguage)) dictionaryEngine.reloadLanguage(currentLanguage)
            }
        }
        if (!restarting) editingFrom = null
        // App Language changed in Settings: rebuild the keyboard's text in the new language.
        org.iosclone.keyboard.i18n.I18n.init(this)
        if (org.iosclone.keyboard.i18n.I18n.current != builtLanguage && rootLayout != null) setInputView(onCreateInputView())
        super.onStartInputView(info, restarting)
        appearanceCache = null
        if (currentLanguage == LanguageLayout.VIETNAMESE) VietnameseWords.preload(this)
        warmUpSound()
        if (!restarting) clearStalePress()
        rootFrame?.post { updateBottomGap() }
        if (barOnly() != (keyboardView?.visibility == View.GONE) && !panelOpen()) showKeys()

        val imeAction = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        returnActionId = if (noEnterAction) EditorInfo.IME_ACTION_NONE else imeAction
        returnActionLabel = when (returnActionId) {
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_DONE -> "done"
            else -> "return"
        }

        val inputType = info?.inputType ?: 0
        val isCapSentences = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0
        val isCapWords = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_WORDS) != 0
        val isCapCharacters = (inputType and EditorInfo.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
        val inputClass = inputType and EditorInfo.TYPE_MASK_CLASS
        val inputVariation = inputType and EditorInfo.TYPE_MASK_VARIATION
        val noCapVariation = inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        autoCapEligibleField = inputClass == EditorInfo.TYPE_CLASS_TEXT && !noCapVariation
        fieldPassword = inputVariation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD || inputVariation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            (inputClass == EditorInfo.TYPE_CLASS_NUMBER && (inputType and EditorInfo.TYPE_MASK_VARIATION) == EditorInfo.TYPE_NUMBER_VARIATION_PASSWORD)
        // Search boxes (Google, web search pages) ask for no suggestions because they show their
        // own list; iOS still predicts and corrects there. Links get words, but no corrections.
        val noSuggestions = (inputType and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        val webAddress = inputClass == EditorInfo.TYPE_CLASS_TEXT && inputVariation == EditorInfo.TYPE_TEXT_VARIATION_URI
        val searchBox = autoCapEligibleField && imeAction == EditorInfo.IME_ACTION_SEARCH
        fieldAsTyped = info?.privateImeOptions == AS_TYPED
        privateInput = fieldAsTyped || !(webAddress || autoCapEligibleField)
        // Other boxes that ask for no suggestions still get words in the bar. Their words are only
        // replaced where people write messages, never in names, codes and the like.
        val message = isCapSentences || (inputType and EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT) != 0 || imeAction == EditorInfo.IME_ACTION_SEND ||
            inputVariation == EditorInfo.TYPE_TEXT_VARIATION_SHORT_MESSAGE || inputVariation == EditorInfo.TYPE_TEXT_VARIATION_LONG_MESSAGE
        fieldNoFixes = noSuggestions && !searchBox && !message
        fieldKeepsQuiet = noSuggestions || webAddress
        fieldNoLearning = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        if (!restarting) fieldIncognitoOff = false
        fieldKind = if (inputClass != EditorInfo.TYPE_CLASS_TEXT) KeyboardLayoutFactory.FIELD_TEXT else when (inputVariation) {
            EditorInfo.TYPE_TEXT_VARIATION_URI -> KeyboardLayoutFactory.FIELD_URL
            EditorInfo.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> KeyboardLayoutFactory.FIELD_EMAIL
            else -> KeyboardLayoutFactory.FIELD_TEXT
        }
        val autoCapWanted = preferences.autoCapitalizationEnabled && autoCapEligibleField
        val textBeforeCursor = try { currentInputConnection?.getTextBeforeCursor(48, 0)?.toString() } catch (e: Exception) { null }

        // Number / phone fields open on the 123 page like iOS.
        fieldPad = if (preferences.numberPad) org.iosclone.keyboard.layout.NumberPad.kindFor(inputType) else null
        val numericField = fieldPad != null || inputClass == EditorInfo.TYPE_CLASS_NUMBER || inputClass == EditorInfo.TYPE_CLASS_PHONE
        currentMode = when {
            // The app restarted the same field while typing: stay on the 123 page.
            restarting && inputType == startedType && (currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL) -> currentMode
            numericField -> KeyboardMode.NUMERIC
            currentLanguage.caseless -> KeyboardMode.LOWERCASE
            // Auto-Capitalization off wins over the app's own caps hints (issue #5).
            !autoCapWanted -> KeyboardMode.LOWERCASE
            isCapCharacters -> KeyboardMode.CAPS_LOCK
            isCapWords -> KeyboardMode.UPPERCASE
            isCapSentences || autoCapWanted ->
                if (isAtSentenceStart(textBeforeCursor)) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
            else -> KeyboardMode.LOWERCASE
        }

        applyNonVisualSettings()

        currentTheme = themeResolver.resolveTheme(preferences.themeMode)
        configureWindowTranslucency(window?.window)
        expandSoftInputWindow(rootFrame)
        applyCurrentTheme()
        updateKeyboardLayout()
        showMainKeyboard()
        startedType = inputType
        if (restarting && goOnWithWord()) updateSuggestions() else updateNextWordPredictions()
        inputViewActive = true
        org.iosclone.keyboard.codes.CodeBox.onNew = { refreshQuickPaste() }
        refreshQuickPaste()
        // Coming back from the microphone permission screen: start what the user asked for.
        if (dictationAfterPermission && voiceDictationEngine.hasAudioPermission()) {
            dictationAfterPermission = false
            mainHandler.postDelayed({ startDictation() }, 250)
        }
    }

    private var startedType = 0

    /**
     * After an app restarted the field: the word at the cursor is still the one being typed.
     * False when there is none.
     */
    private fun goOnWithWord(): Boolean {
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        if (wordBuffer.isNotEmpty() && before.takeLastWhile { it.inWord() } == wordBuffer.toString()) return true
        wordBuffer.clear()
        currentWordTouches.clear()
        editingFrom = null
        if (ic == null || composerLanguage()) return false
        val word = before.takeLastWhile { it.inWord() }
        if (word.isEmpty() || word.length > 32 || ic.getTextAfterCursor(1, 0)?.firstOrNull()?.inWord() == true) return false
        wordBuffer.append(word)
        return true
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (preferences.swipeUndoRedo) recordHistory()
        // "word ." → "word." leaves the cursor where it was; any other move ends the backspace undo.
        if (punctSpaceRemoved != null && (newSelStart != oldSelStart || newSelEnd != newSelStart)) punctSpaceRemoved = null
        // Cursor moved away from a word being composed (Korean / Japanese / Chinese): keep it as it is.
        // It is already in the field, or the app took it out (a sent message): never type it again (#31).
        if (isComposing() && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) {
            dropComposition()
            currentInputConnection?.finishComposingText()
        }
        // Cursor moved by the user while live dictation words are showing: they step aside.
        if (liveDictation.showingLive && (newSelStart != newSelEnd || newSelEnd != candidatesEnd)) liveDictation.userEdited()
        if (keyboardView?.isTrackpadMode == true) return
        noticeAppPaste()
        // The app changed the text under the word being typed (a clear button, a sent message,
        // a tap elsewhere): start afresh, or the next word is never checked.
        if (wordBuffer.isNotEmpty() && !isComposing() && newSelStart != oldSelStart) {
            val before = currentInputConnection?.getTextBeforeCursor(wordBuffer.length, 0)?.toString()
            if (before != null && before != wordBuffer.toString()) {
                wordBuffer.clear()
                currentWordTouches.clear()
                editingFrom = null
                updateSuggestions()
            }
        }
        if (newSelStart == newSelEnd && wordBuffer.isEmpty()) {
            checkCursorWordForSuggestions()
            refreshAutoCapitalization()
        }
    }

    // ---------------------------------------------------------------- learning from fixes

    /** A typo the user backspaced into to fix by hand (set when the word is reopened). */
    private var editingFrom: String? = null

    /**
     * The user fixed [editingFrom] themselves and ended up with [finalWord]: if the old
     * one wasn't a word and the new one is (and they start alike), learn that fix.
     */
    private fun learnFromEdit(finalWord: String) {
        val from = editingFrom ?: return
        editingFrom = null
        val to = finalWord.trim()
        if (to.isEmpty() || from.equals(to, true) || to.any { !it.inWord() }) return
        if (from[0].lowercaseChar() != to[0].lowercaseChar()) return
        if (dictionaryEngine.isKnownWord(from) || !dictionaryEngine.isKnownWord(to)) return
        dictionaryEngine.learnFix(from, to)
    }

    // ---------------------------------------------------------------- paste offer

    /** The keyboard is up in a field (the Paste chip shows only then). */
    private var inputViewActive = false
    private var pasteOffer: ClipboardManagerHelper.Offer? = null
    /** Copy time of the last clip pasted: it isn't offered again (after page switches too). */
    private var pastedAt = 0L
    private val expireQuickPaste = Runnable { clearQuickPaste() }

    private fun clearQuickPaste() {
        mainHandler.removeCallbacks(expireQuickPaste)
        pasteOffer = null
        suggestionStripView?.hidePasteChip()
        autofillBar?.setPasteChip(null, false)
    }

    /** A private field: a copy first seen here is pasted without being shown. */
    private fun clipIsPrivate() = fieldPassword || fieldNoLearning

    /** A photo copied in the last two minutes (Paste Photo), with its thumbnail. */
    private var photoOffer: org.iosclone.keyboard.clipboard.ClipboardEntry? = null
    private var photoOfferAt = 0L
    private var photoThumb: android.graphics.Bitmap? = null
    /** Set while the keyboard itself puts a photo on the clipboard: that isn't a new copy. */
    private var selfPhotoCopyAt = 0L

    /** A copied photo was just saved: offer it in the bar for two minutes. */
    private fun offerPhoto() {
        if (selfPhotoCopyAt != 0L && android.os.SystemClock.elapsedRealtime() - selfPhotoCopyAt < 3000) return
        val clip = clipboardHelper.latestImage() ?: return
        val path = clip.imagePath ?: return
        java.util.concurrent.Executors.newSingleThreadExecutor().execute {
            val thumb = try {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(path, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 96 && o.outHeight / (sample * 2) >= 96) sample *= 2
                android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Throwable) { null }
            mainHandler.post {
                photoOffer = clip
                photoOfferAt = android.os.SystemClock.elapsedRealtime()
                photoThumb = thumb
                refreshQuickPaste()
            }
        }
    }

    private fun photoOfferLive(): Boolean {
        val p = photoOffer ?: return false
        val left = ClipboardManagerHelper.OFFER_FOR_MS - (android.os.SystemClock.elapsedRealtime() - photoOfferAt)
        return left > 0 && p.imagePath?.let { java.io.File(it).isFile } == true && !clipIsPrivate()
    }

    /** Offers a copy made in the last two minutes: text, a code, a private clip, or a photo. */
    private fun refreshQuickPaste() {
        if (!inputViewActive || !::clipboardHelper.isInitialized) return
        codeOffer()?.let { code ->
            val label = "${tr("Paste code")} $code"
            suggestionStripView?.showPasteChip(code, label, false)
            autofillBar?.setPasteChip(label, false)
            mainHandler.removeCallbacks(expireQuickPaste)
            mainHandler.postDelayed(expireQuickPaste, org.iosclone.keyboard.codes.CodeBox.remaining())
            return
        }
        if (!preferences.clipboardAutoSuggest) return clearQuickPaste()
        val offer = clipboardHelper.currentOffer(clipIsPrivate())
        if ((offer == null || offer.copiedAt == pastedAt) && photoOfferLive()) {
            pasteOffer = null
            val label = tr("Paste Photo")
            suggestionStripView?.showPasteChip(null, label, false, photoThumb)
            autofillBar?.setPasteChip(label, false)
            mainHandler.removeCallbacks(expireQuickPaste)
            mainHandler.postDelayed(expireQuickPaste, ClipboardManagerHelper.OFFER_FOR_MS - (android.os.SystemClock.elapsedRealtime() - photoOfferAt))
            return
        }
        if (offer == null || offer.copiedAt == pastedAt) return clearQuickPaste()
        val remaining = offer.remaining()
        if (remaining <= 0) return clearQuickPaste()
        // An address bar takes the link out of a longer copy ("Look at this: https://…").
        val link = offer.text?.takeIf { fieldKind == KeyboardLayoutFactory.FIELD_URL }?.let { org.iosclone.keyboard.view.ClipKind.linkIn(it) }
        pasteOffer = if (link != null) offer.copy(text = link) else offer
        val label = pasteLabel(pasteOffer!!)
        val private = offer.kind == ClipboardManagerHelper.PRIVATE
        suggestionStripView?.showPasteChip(pasteOffer?.text, label, private)
        autofillBar?.setPasteChip(label, private)
        mainHandler.removeCallbacks(expireQuickPaste)
        mainHandler.postDelayed(expireQuickPaste, remaining)
    }

    /** A login code that just came in a notification (off by default). Never over the lock screen. */
    private fun codeOffer(): String? {
        if (!preferences.codesFromNotifications) return null
        val code = org.iosclone.keyboard.codes.CodeBox.current() ?: return null
        return code.takeIf { getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked != true }
    }

    private fun pasteLabel(offer: ClipboardManagerHelper.Offer): String {
        val text = offer.text?.replace('\n', ' ')?.replace('\r', ' ')
        return when {
            offer.kind == ClipboardManagerHelper.CODE && text != null -> "${tr("Paste code")} $text"
            text != null -> "${tr("Paste")} “${text.take(24)}${if (text.length > 24) "…" else ""}”"
            else -> tr("Paste")
        }
    }

    /** The Paste chip was tapped. A private clip is pasted by the app itself, never read here. */
    private fun pasteRecent() {
        codeOffer()?.let { code ->
            if (currentInputConnection?.commitText(code, 1) != true) return
            org.iosclone.keyboard.codes.CodeBox.clear()
            wordBuffer.clear()
            currentWordTouches.clear()
            editingFrom = null
            dictionaryEngine.undoManager.reset()
            suggestionStripView?.clearSuggestions()
            refreshQuickPaste()
            return
        }
        if (pasteOffer == null && photoOfferLive()) {
            val clip = photoOffer!!
            photoOffer = null; photoThumb = null
            clearQuickPaste()
            pasteImageClip(clip)
            return
        }
        val offer = pasteOffer ?: return
        val ic = currentInputConnection ?: return
        val pasted = offer.text?.let { ic.commitText(it, 1) } ?: ic.performContextMenuAction(android.R.id.paste)
        if (!pasted) return
        wordBuffer.clear()
        currentWordTouches.clear()
        editingFrom = null
        dictionaryEngine.undoManager.reset()
        clipPasted(offer.text.orEmpty())
        suggestionStripView?.clearSuggestions()
    }

    /** A clip was pasted (bar, clipboard page or the app's own Paste): stop offering it. */
    private fun clipPasted(@Suppress("UNUSED_PARAMETER") text: String) {
        pasteOffer?.let { pastedAt = it.copiedAt }
        clearQuickPaste()
    }

    /** The app pasted the offered clip itself (its own Paste menu): it shows up before the cursor. */
    private fun noticeAppPaste() {
        val offered = pasteOffer?.text ?: return
        val probe = offered.takeLast(64)
        val before = try { currentInputConnection?.getTextBeforeCursor(probe.length, 0)?.toString() } catch (_: Exception) { null } ?: return
        if (before == probe) clipPasted(offered)
    }

    /** A photo from the clipboard page: sent to the app, or copied when the app doesn't take photos. */
    private fun pasteImageClip(clip: org.iosclone.keyboard.clipboard.ClipboardEntry) {
        val file = clip.imagePath?.let { java.io.File(it) }?.takeIf { it.isFile } ?: return
        val mime = clip.mime ?: "image/png"
        val sent = org.iosclone.keyboard.clipboard.RichContent.commitImage(this, currentInputConnection, currentInputEditorInfo,
            file, mime, clip.label ?: "Photo")
        showMainKeyboard()
        if (sent) return
        copyImageClip(clip)
        showPhotoStatus(tr("This app doesn’t take photos from keyboards. Copied: hold the text box and tap Paste."))
    }

    /** Puts a clipboard photo on the system clipboard (through our file provider). */
    private fun copyImageClip(clip: org.iosclone.keyboard.clipboard.ClipboardEntry) {
        val file = clip.imagePath?.let { java.io.File(it) }?.takeIf { it.isFile } ?: return
        try {
            val uri = org.iosclone.keyboard.clipboard.RichContent.uriFor(this, file)
            val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
            selfPhotoCopyAt = android.os.SystemClock.elapsedRealtime()
            cm.setPrimaryClip(android.content.ClipData.newUri(contentResolver, "Photo", uri))
        } catch (_: Exception) {}
    }

    /** A short note in the prediction bar (3 seconds); tapping it does nothing. */
    private var photoStatus: String? = null
    private val clearPhotoStatus = Runnable {
        if (photoStatus != null && !voiceDictationEngine.isDictationActive) suggestionStripView?.setDictationStatus(null)
        photoStatus = null
    }
    private fun showPhotoStatus(text: String) {
        photoStatus = text
        suggestionStripView?.setDictationStatus(text)
        mainHandler.removeCallbacks(clearPhotoStatus)
        mainHandler.postDelayed(clearPhotoStatus, 3000)
    }
    fun photoStatusForTest() = photoStatus
    fun clipboardDrawerForTest() = clipboardDrawerView

    /** Tests: the clip the bar is offering (null for none or a private clip). */
    fun quickPasteForTest(): String? = pasteOffer?.text
    fun photoOfferForTest() = photoOffer?.takeIf { photoOfferLive() }
    /** Tests: the offer itself (kind TEXT, CODE or PRIVATE). */
    fun pasteOfferForTest(): ClipboardManagerHelper.Offer? = pasteOffer

    /** Word around the cursor whose fixes are showing in the prediction bar. */
    private var cursorWordFix: Pair<Int, Int>? = null // (chars before cursor, chars after)

    /**
     * Cursor moved into a misspelled word (or one that was just autocorrected): show
     * fixes in the prediction bar — tapping one replaces the whole word. No pop-ups.
     */
    private fun checkCursorWordForSuggestions() {
        cursorWordFix = null
        if (currentLanguage.spaceless) return
        if (privateInput || !preferences.predictiveTextEnabled) return
        try {
            val ic = currentInputConnection ?: return
            val textBefore = ic.getTextBeforeCursor(40, 0)?.toString() ?: ""
            val textAfter = ic.getTextAfterCursor(40, 0)?.toString() ?: ""
            val wordBefore = textBefore.takeLastWhile { it.inWord() }
            val wordAfter = textAfter.takeWhile { it.inWord() }
            val currentWord = wordBefore + wordAfter
            if (currentWord.length < 2 || wordAfter.isEmpty() && wordBefore.isEmpty()) return
            // Only inside a word (not right after it while typing on).
            if (wordAfter.isEmpty()) return
            val original = dictionaryEngine.undoManager.originalFor(currentWord)
            if (dictionaryEngine.isKnownWord(currentWord) && original == null) return
            val fixes = dictionaryEngine.getFuzzySuggestions(currentWord, limit = 3).toMutableList()
            original?.let { if (it !in fixes) fixes.add(0, it) }
            if (fixes.isEmpty()) return
            cursorWordFix = wordBefore.length to wordAfter.length
            suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
                centerCandidate = fixes[0], leftCandidate = fixes.getOrNull(1) ?: "", rightCandidate = fixes.getOrNull(2) ?: "",
                isExactMatch = true, rawTypedWord = ""
            ))
        } catch (e: Exception) {
            Log.e(tag, "checkCursorWordForSuggestions handled safely", e)
        }
    }

    /**
     * Fixes the keyboard "floating" above the bottom of the screen (issue #1, follow-up).
     *
     * The framework does not place the navigation-bar area consistently across Android
     * versions, OEMs and navigation modes:
     *  - Android 13+ gesture nav (Pixel, GrapheneOS, ...): a transparent navigation-bar
     *    frame is reserved *inside* the IME window below our input view.
     *  - Other builds / navigation modes: the IME window already ends above the system
     *    navigation bar, which the system draws below our window.
     *
     * The previous window-relative math could not tell these two cases apart: when the
     * window already ended above the navigation bar it re-added the navigation inset as
     * padding, inflating the empty strip under the key rows (reported on Pixel 7 /
     * GrapheneOS even with 3-button navigation). All geometry is therefore measured
     * on screen now:
     *  1. lift the key rows only over the part that really overlaps the system
     *     navigation area,
     *  2. paint everything below our view that lives inside our window with an opaque
     *     keyboard colour (the semi-transparent canvas colour read as an empty strip
     *     over app content), and
     *  3. log the measured geometry, including the system-owned distance between our
     *     window and the physical screen bottom that cannot be painted from inside the
     *     IME, so remaining cases can be diagnosed straight from a bug report.
     *
     * Together with expandSoftInputWindow() the window itself always covers the strip
     * under the key rows, so case 2 applies everywhere.
     */
    private fun updateBottomGap() {
        val win = window?.window ?: return
        val decor = win.decorView
        val frame = rootFrame ?: return
        val root = rootLayout ?: return
        if (!frame.isAttachedToWindow || frame.height == 0 || decor.height == 0) {
            // Views are not laid out yet; retry on the next frame (guarded so a
            // never-laid-out window cannot loop forever).
            if (!gapRetryPending) {
                gapRetryPending = true
                decor.post {
                    gapRetryPending = false
                    updateBottomGap()
                }
            }
            return
        }

        val buttonsHidden = systemButtonsHidden(win)
        if (isFloating()) {
            if (root.paddingBottom != 0) root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, 0)
            // The navigation bar's height is only known once the window is up.
            (root.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val max = maxFloatingBottom(root, root.width)
                if (lp.bottomMargin > max) lp.bottomMargin = max
                root.layoutParams = lp
            }
            if (bottomGapDrawable.fillTop != Int.MAX_VALUE) { bottomGapDrawable.fillTop = Int.MAX_VALUE; bottomGapDrawable.invalidateSelf() }
            return
        }
        frame.getLocationOnScreen(screenBuf)
        val contentScreenBottom = screenBuf[1] + frame.height
        decor.getLocationOnScreen(screenBuf)
        val decorScreenBottom = screenBuf[1] + decor.height
        val screenBottom = realScreenHeight()

        // Navigation-bar inset as observed inside our window (0 when the system keeps
        // the navigation bar outside of the IME window).
        val navInset = ViewCompat.getRootWindowInsets(decor)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        if (navAreaInWindow != navInset > 0) { navAreaInWindow = navInset > 0; applySystemBarColors() }

        // 1. Pad only the part of our view that really sits under the system nav area —
        //    unless the user asked the keys to use that space (gesture navigation only).
        val navOverlap = (contentScreenBottom - (screenBottom - navInset)).coerceIn(0, navInset)
        // Without Android's own buttons only the gesture handle needs room there.
        val strip = if (buttonsHidden) minOf(navOverlap, (GESTURE_HANDLE_DP * resources.displayMetrics.density).toInt()) else navOverlap
        val overlap = (strip * gestureAreaKept()).roundToInt()
        if (root.paddingBottom != overlap) {
            root.setPadding(root.paddingLeft, root.paddingTop, root.paddingRight, overlap)
        }

        // 2. Fill everything below our content that is still inside our window.
        frame.getLocationInWindow(locationBuf)
        val contentBottom = locationBuf[1] + frame.height
        if (bottomGapDrawable.fillTop != contentBottom) {
            bottomGapDrawable.fillTop = contentBottom
            bottomGapDrawable.invalidateSelf()
        }

        // 3. Diagnostics (issue #1): log the measured geometry whenever it changes.
        //    Capture with: adb logcat -s IOSInputMethodService
        val belowWindow = (screenBottom - decorScreenBottom).coerceAtLeast(0)
        if (overlap != lastLoggedOverlap || belowWindow != lastLoggedBelowWindow ||
            contentScreenBottom != lastLoggedContentBottom
        ) {
            Log.i(
                tag,
                "updateBottomGap: view=${frame.width}x${frame.height} " +
                    "contentBottomOnScreen=$contentScreenBottom " +
                    "decorBottomOnScreen=$decorScreenBottom screenBottom=$screenBottom " +
                    "navInset=$navInset keyLiftPadding=$overlap belowWindowUnpaintable=$belowWindow"
            )
            lastLoggedOverlap = overlap
            lastLoggedBelowWindow = belowWindow
            lastLoggedContentBottom = contentScreenBottom
        }
    }

    /**
     * Share of the gesture-bar area kept empty under the keys (Space Below the Keys). With
     * the three navigation buttons that space belongs to the buttons, so it's always kept.
     */
    // ---------------------------------------------------------------- floating keyboard

    private var floatHandle: FloatHandleView? = null

    /** Floating keyboard (Settings › Size & Position, or the keyboard menu); phones only. */
    fun isFloating(): Boolean = preferences.floatingKeyboard && !isWideScreen()

    /** Size, position and look for docked or floating mode. */
    private fun applyFloating() {
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val floating = isFloating()
        val d = resources.displayMetrics.density
        floatHandle?.visibility = if (floating) View.VISIBLE else View.GONE
        if (floating) {
            val sw = resources.displayMetrics.widthPixels
            val w = (sw * preferences.floatingWidthPercent / 100f).toInt()
            lp.width = w
            lp.gravity = Gravity.BOTTOM or Gravity.START
            lp.leftMargin = ((sw - w) * preferences.floatingX).toInt()
            lp.bottomMargin = (preferences.floatingBottomDp * d).toInt().coerceIn(0, maxFloatingBottom(root, w))
        } else {
            lp.width = FrameLayout.LayoutParams.MATCH_PARENT
            lp.gravity = Gravity.BOTTOM
            lp.leftMargin = 0; lp.bottomMargin = 0
        }
        root.layoutParams = lp
        floatHandle?.dark = currentTheme.isDark
        panelDrawable?.roundAllCorners = floating
        rootFrame?.post { updateBottomGap() }
    }

    /**
     * How far up the floating keyboard may sit with all of it still on screen. A place picked
     * in portrait is too high for landscape; the saved place itself is kept for turning back.
     */
    private fun maxFloatingBottom(root: View, width: Int): Int {
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val screen = resources.displayMetrics.heightPixels
        val top = (32 * resources.displayMetrics.density).toInt()   // status bar
        val nav = window?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        return minOf((screen * 0.6f).toInt(), screen - top - nav - root.measuredHeight).coerceAtLeast(0)
    }

    private fun moveFloatingKeyboard(dx: Float, dy: Float) {
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val sw = resources.displayMetrics.widthPixels
        val maxBottom = maxFloatingBottom(root, root.width)
        lp.leftMargin = (lp.leftMargin + dx.toInt()).coerceIn(0, (sw - root.width).coerceAtLeast(0))
        lp.bottomMargin = (lp.bottomMargin - dy.toInt()).coerceIn(0, maxBottom)
        root.layoutParams = lp
    }

    private fun saveFloatingPosition() {
        val root = rootLayout ?: return
        val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return
        val free = resources.displayMetrics.widthPixels - root.width
        preferences.floatingX = if (free > 0) lp.leftMargin.toFloat() / free else 0.5f
        preferences.floatingBottomDp = (lp.bottomMargin / resources.displayMetrics.density).toInt()
    }

    fun rootLayoutForTest(): View? = rootLayout

    /** Tests: where the keyboard panel is, in window pixels (left, top, width, height). */
    fun keyboardRectForTest(): IntArray {
        val r = rootLayout ?: return intArrayOf()
        val loc = IntArray(2); r.getLocationInWindow(loc)
        return intArrayOf(loc[0], loc[1], r.width, r.height)
    }

    /**
     * Hide System Buttons (#30): with gesture navigation Android adds a strip with ⌄ and ⌨ to
     * the keyboard's own window. Applies the setting; true when the strip is there and hidden.
     */
    private fun systemButtonsHidden(win: android.view.Window): Boolean {
        val strip = (win.decorView as? ViewGroup)?.let { g ->
            (0 until g.childCount).map { g.getChildAt(it) }.firstOrNull { it.javaClass.name.endsWith("NavigationBarFrame") }
        } ?: return false
        val hide = preferences.hideSystemButtons
        val want = if (hide) View.GONE else View.VISIBLE
        // Only ever undoes its own hiding: Android may have hidden the strip itself.
        if (strip.visibility != want && (hide || strip.tag === HIDDEN_BY_US)) { strip.visibility = want; strip.alpha = if (hide) 0f else 1f; strip.tag = if (hide) HIDDEN_BY_US else null }
        // Android keeps our keys above the strip; without its buttons they may use that room.
        val under = hide && !isFloating()
        if (under != underSystemStrip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            underSystemStrip = under
            win.setDecorFitsSystemWindows(!under)
        }
        return hide
    }

    fun gestureAreaKept(): Float =
        if (gestureNavigationNow()) preferences.spaceBelowPercent / 100f else 1f

    /**
     * Gesture navigation, from what the window reports: a navigation area with no tappable
     * buttons in it is a gesture handle (works on every brand), else the system setting.
     */
    private fun gestureNavigationNow(): Boolean {
        gestureNavigationForTest?.let { return it }
        val insets = window?.window?.decorView?.let { ViewCompat.getRootWindowInsets(it) }
        if (insets != null) {
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val tappable = insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom
            if (nav > 0) return tappable == 0
        }
        return usesGestureNavigation(this)
    }

    /** Physical height, in pixels, of the display this IME is currently shown on. */
    @Suppress("DEPRECATION")
    private fun realScreenHeight(): Int {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return resources.displayMetrics.heightPixels
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.maximumWindowMetrics.bounds.height()
        } else {
            val metrics = DisplayMetrics()
            wm.defaultDisplay?.getRealMetrics(metrics)
            if (metrics.heightPixels > 0) metrics.heightPixels else resources.displayMetrics.heightPixels
        }
    }

    /**
     * Opaque variant of the (semi-transparent) keyboard background, used for the
     * navigation-bar area: compositing the canvas colour over white/black gives the
     * strip the same solid look as the keyboard instead of a see-through wash.
     */
    private fun opaqueBackground(): Int = ColorUtils.compositeColors(
        currentTheme.keyboardBackground,
        if (currentTheme.isDark) Color.BLACK else Color.WHITE
    )

    /** The prediction bar (and its host, which holds the password-manager accounts). */
    private fun setBarVisible(show: Boolean) {
        val v = if (show) View.VISIBLE else View.GONE
        suggestionStripView?.visibility = v
        predictionBarHost?.visibility = v
    }

    private fun applyCurrentTheme() {
        autofillBar?.applyTheme(currentTheme)
        updateBlurBackdrop()
        val appearance = appearance()
        panelDrawable?.apply {
            // Without any blur, see-through glass would show sharp text behind the keys:
            // keep it frosted, but still follow the Transparency slider (default look as
            // before, 100% → about 30% opaque).
            fillColor = if (appearance.glassBackground) glassFill(currentTheme, appearance.glassTransparency, hasRealBlur())
                else currentTheme.keyboardBackground
            highlightColor = currentTheme.panelHighlight
            topShine = appearance.glassTopShine
            // Your background picture, under a layer that keeps the keys readable.
            image = org.iosclone.keyboard.theme.KeyboardBackgrounds.bitmap(this@IOSInputMethodService,
                resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            imageScrim = org.iosclone.keyboard.theme.ColorMath.withAlpha(
                if (currentTheme.isDark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), preferences.backgroundDim * 255 / 100)
        }
        rootLayout?.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        rootLayout?.clipToOutline = true
        applySystemBarColors()

        keyboardView?.applyTheme(currentTheme)
        keyboardView?.appearance = appearance()
        suggestionStripView?.applyTheme(currentTheme)
        suggestionStripView?.leftButton = barButton(preferences.barLeftButton)
        suggestionStripView?.rightButton = barButton(preferences.barRightButton)
        suggestionStripView?.showToolsButton = preferences.toolsButtonInBar
        emojiPickerView?.applyTheme(currentTheme)
        gifPanelView?.applyTheme(currentTheme)
        emojiPickerView?.showMic = preferences.dictationEnabled && preferences.showMicKey
        clipboardDrawerView?.historyEnabled = preferences.clipboardHistoryEnabled
        clipboardDrawerView?.applyTheme(currentTheme)
        writingToolsView?.applyTheme(currentTheme)
        translatePanel?.applyTheme(currentTheme)
        keyPopupOverlayView?.setTheme(currentTheme)
    }

    private fun isShortLandscape() =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
            resources.configuration.screenHeightDp < 500

    /**
     * Foldable inner screens and tablets. Landscape phones are wide too, but should keep a
     * full-width keyboard like the iPhone, so this looks at the smallest screen side.
     */
    private fun isWideScreen() = resources.configuration.smallestScreenWidthDp >= 600

    private fun languageTag(lang: LanguageLayout) = when (lang) {
        LanguageLayout.CHINESE_PINYIN -> "拼"
        LanguageLayout.JAPANESE -> "日"
        LanguageLayout.KOREAN -> "한"
        else -> lang.localeCode.substringBefore('_').uppercase()
    }

    private fun updateKeyboardLayout() {
        val langs = preferences.enabledLanguages
        val multi = langs.size > 1
        val shortLand = isShortLandscape()
        val wide = isWideScreen()
        val split = if (wide) preferences.splitKeyboard else preferences.splitLandscape && !isFloating() &&
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val tools = toolsKeyOn(shortLand)
        val spots = preferences.buttonSpots
        val plan = org.iosclone.keyboard.layout.ButtonPlan.of(spots, below = preferences.keysBelowKeyboard, emojiPref = preferences.emojiKeyInRow,
            globePref = preferences.showGlobeInRow, tools = tools, mic = micSlotShown(), multi = multi, shortLand = shortLand)
        org.iosclone.keyboard.view.Motion.apply(preferences.animationSpeed, preferences.keyFont)
        // Not while the keys type into one of the keyboard's own search boxes.
        val pad = fieldPad.takeIf { !emojiSearchActive && !gifSearchActive && !clipInputActive && !translateActive && !wtDescribeActive }
        val layout = KeyboardLayoutFactory.createLayout(
            pad = pad,
            short = shortLand,
            language = currentLanguage,
            mode = currentMode,
            oneHandedMode = if (wide || isFloating()) OneHandedMode.NORMAL else oneHandedMode,
            returnKeyLabel = when {
                emojiSearchActive || gifSearchActive || clipboardDrawerView?.inputMode == "search" -> "search"
                clipboardDrawerView?.inputMode == "rename" -> "done"
                translateActive -> "insert"
                wtDescribeActive -> "go"
                else -> returnActionLabel
            },
            // VNI types tones with the digits: the Vietnamese keyboard always shows them.
            showNumberRow = preferences.showNumberRow || (currentLanguage == LanguageLayout.VIETNAMESE && preferences.viMethod == "vni"),
            showPeriodKey = preferences.showPeriodKey,
            showCommaKey = preferences.showCommaKey,
            emojiInRow = plan.emojiInRow,
            dictationInRow = plan.micInRow,
            globeInRow = plan.globeInRow,
            spots = spots,
            barUsable = preferences.keysBelowKeyboard && !shortLand,
            numberHints = preferences.longPressNumbers,
            split = split,
            remap = preferences.keyRemap,
            customSymbols = preferences.customSymbols,
            gboardSymbols = preferences.gboardSymbols,
            customRows = preferences.customLetterRows(currentLanguage),
            fieldKind = if (preferences.webKeys && !emojiSearchActive && !gifSearchActive && !clipInputActive && !translateActive && !wtDescribeActive) fieldKind else KeyboardLayoutFactory.FIELD_TEXT,
            flick = preferences.jaMethod == "kana",
            symbolHints = preferences.symbolHints,
            customHints = preferences.customHints,
            customLetters = preferences.customPage("letters_" + currentLanguage.name),
            customNumbers = preferences.customPage("numbers"),
            customSymbolPage = preferences.customPage("symbols"),
            persianDigits = preferences.faPersianDigits,
            wideMarks = japaneseOrChinese() && composerLanguage(),
            region = if (currentLanguage == LanguageLayout.QWERTY) preferences.englishRegion else ""
        ).apply {
            // Space Below the Keys also tightens the bar of icons under the keys (46 → 32 dp;
            // the icons shrink with it).
            barHeightDp = if (shortLand) 0f else 32f + 14f * preferences.spaceBelowPercent / 100f
            barLeftKey = plan.barLeft
            barShowsMic = plan.barMic
            useSpots(spots)
            micIsTranslate = !tools && translateKeyOn()
            micIsTools = tools
            barShowsLayoutMenu = wide
            // Nothing left in the bar under the keys (emoji key moved in, mic hidden): collapse it.
            if (!shortLand && barLeftKey == null && !barShowsMic && barKeys.isEmpty() && !wide) barHeightDp = 14f * preferences.spaceBelowPercent / 100f
            if (isPad) {
                // The bar's buttons have no use for numbers: its room goes to the pad's last row.
                heightBarDp = barHeightDp
                barLeftKey = null; barShowsMic = false; barShowsLayoutMenu = false
                barHeightDp = minOf(barHeightDp, 8f)
            }
            autoNarrow = wide && !preferences.keyboardWidthManual
            originalKeySize = preferences.originalKeySize
            keysBottomPaddingDp = 2f + 4f * preferences.spaceBelowPercent / 100f
            widthFraction = preferences.keyboardWidthPercent / 100f
            horizontalBias = preferences.keyboardHorizontalBias / 100f
            spaceText = preferences.spaceLabel(currentLanguage)
            spaceTag = if (multi && spaceText == null) languageTag(currentLanguage) else null
            val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            extraSideDp = (if (land && preferences.landscapeSidePaddingDp >= 0) preferences.landscapeSidePaddingDp else preferences.sidePaddingDp).toFloat()
        }
        keyboardView?.layout = layout
        applyFloating()
    }

    // ---------------------------------------------------------------- panels

    /** Height the emoji / clipboard panels take so the keyboard does not jump. */
    private fun panelHeight(): Int {
        val strip = suggestionStripView?.height?.takeIf { it > 0 } ?: (46 * resources.displayMetrics.density).toInt()
        val keys = keyboardView?.height?.takeIf { it > 0 } ?: keyboardView?.measuredHeight ?: 0
        return if (keys > 0) strip + keys else (300 * resources.displayMetrics.density).toInt()
    }

    private fun setPanelHeight(v: View?, h: Int) {
        val lp = v?.layoutParams ?: return
        if (lp.height != h) { lp.height = h; v.layoutParams = lp }
    }

    // ---------------------------------------------------------------- lazily built pages
    // The emoji page loads a 34 MB colour-emoji font and the other pages are rarely used,
    // so none of them are created until first opened (faster start, less memory).

    private fun ensureEmojiPicker(): EmojiPickerView {
        emojiPickerView?.let { return it }
        val density = resources.displayMetrics.density
        emojiPickerView = EmojiPickerView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (300 * density).toInt())
            setRecents(preferences.recentEmojis)
            onRecentsChanged = { used -> if (!isIncognito()) used.forEach { preferences.recordEmojiUse(it) } }
            onEmojiSelected = { emoji -> currentInputConnection?.commitText(emoji, 1) }
            onEmojiLarpRequested = { emoji ->
                val handled = org.iosclone.keyboard.emoji.EmojiStickerHelper.commitEmojiSticker(
                    this@IOSInputMethodService, currentInputConnection, currentInputEditorInfo, emoji
                )
                if (!handled && org.iosclone.keyboard.emoji.EmojiStickerHelper.copyStickerToClipboard(this@IOSInputMethodService, emoji)) {
                    android.widget.Toast.makeText(this@IOSInputMethodService, tr("Emoji sticker copied"), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            onBackspaceClicked = { onDelete() }
            onBackToAlphaClicked = { showMainKeyboard() }
            onGlobeClicked = {
                if (preferences.enabledLanguages.size > 1) { showMainKeyboard(); onLanguageSwitch() } else showMainKeyboard()
            }
            onDictationClicked = { showMainKeyboard(); toggleDictation() }
            onSearchRequested = { startEmojiSearch() }
            onSearchClosed = { endEmojiSearch() }
            onGifClicked = { showGifPanel() }
        }

        contentContainer?.addView(emojiPickerView, 0)
        emojiPickerView!!.applyTheme(currentTheme)
        emojiPickerView!!.showMic = preferences.dictationEnabled && preferences.showMicKey
        return emojiPickerView!!
    }

    private fun ensureClipboard(): ClipboardDrawerView {
        clipboardDrawerView?.let { return it }
        val density = resources.displayMetrics.density
        clipboardDrawerView = ClipboardDrawerView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (300 * density).toInt())
            bindHelper(clipboardHelper)
            onClipSelected = { text ->
                currentInputConnection?.commitText(text, 1)
                clipPasted(text)
                showMainKeyboard()
            }
            onImageSelected = { clip -> pasteImageClip(clip) }
            linkOnly = { fieldKind == KeyboardLayoutFactory.FIELD_URL }
            onImageCopy = { clip -> copyImageClip(clip) }
            onCloseRequested = { showMainKeyboard() }
            onInputRequested = { startClipInput() }
            onInputClosed = { keep -> endClipInput(keep) }
            onAddPhoto = { pickClipPhoto() }
        }

        contentContainer?.addView(clipboardDrawerView, 0)
        clipboardDrawerView!!.historyEnabled = preferences.clipboardHistoryEnabled
        clipboardDrawerView!!.applyTheme(currentTheme)
        return clipboardDrawerView!!
    }

    private fun ensureWritingTools(): WritingToolsPanelView {
        writingToolsView?.let { return it }
        val v = WritingToolsPanelView(this).apply {
            speller = dictionaryEngine.proofreadSpeller()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (300 * resources.displayMetrics.density).toInt())
            applyTheme(currentTheme)
            onClose = { showMainKeyboard() }
            onDescribeRequested = { startWritingToolsDescribe() }
            onReplace = { result -> replaceWithWritingToolsResult(result) }
        }
        writingToolsView = v
        contentContainer?.addView(v, 0)
        return v
    }

    /** The field's text Writing Tools works on when nothing is selected: before and after the cursor. */
    private var wtBefore = ""
    private var wtAfter = ""

    /** Siri button: Writing Tools page for the selection or the paragraph the cursor is in. */
    private fun openWritingTools() {
        val ic = currentInputConnection
        val selected = ic?.getSelectedText(0)?.toString().orEmpty()
        wtSelection = selected.isNotBlank()
        // The current paragraph, so long documents are not sent whole. All of it, wherever the
        // cursor is: stopping at the cursor cut words in two.
        val before = ic?.getTextBeforeCursor(1500, 0)?.toString().orEmpty()
        val after = ic?.getTextAfterCursor(1000, 0)?.toString().orEmpty()
        wtBefore = before.substring(before.lastIndexOf("\n\n").let { if (it < 0) 0 else it + 2 })
        wtAfter = after.substringBefore("\n\n")
        if ((wtBefore + wtAfter).isBlank()) {
            // On an empty line: the paragraph above it.
            val end = before.trimEnd().length
            wtBefore = before.substring(before.lastIndexOf("\n\n", (end - 1).coerceAtLeast(0)).let { if (it < 0 || it >= end) 0 else it + 2 })
            wtAfter = ""
        }
        wtSource = if (wtSelection) selected else (wtBefore + wtAfter).trim()
        val v = ensureWritingTools()
        v.open(wtSource)
        showPanel(v)
    }

    fun writingToolsSourceForTest() = wtSource
    fun openWritingToolsForTest(): WritingToolsPanelView { openWritingTools(); return writingToolsView!! }

    private fun replaceWithWritingToolsResult(result: String) {
        val ic = currentInputConnection ?: return
        if (wtSelection || wtSource.isEmpty()) {
            ic.commitText(result, 1)
        } else {
            val here = ic.getTextBeforeCursor(wtBefore.length, 0)?.toString() == wtBefore &&
                ic.getTextAfterCursor(wtAfter.length, 0)?.toString().orEmpty() == wtAfter
            ic.beginBatchEdit()
            // Only what was read is replaced; if the field changed meanwhile, nothing is deleted.
            if (here) ic.deleteSurroundingText(wtBefore.length, wtAfter.length)
            ic.commitText(if (here) (wtBefore + wtAfter).takeWhile { it.isWhitespace() } + result else result, 1)
            ic.endBatchEdit()
        }
        wordBuffer.clear()
        showMainKeyboard()
        updateNextWordPredictions()
    }

    private fun startWritingToolsDescribe() {
        val v = writingToolsView ?: return
        wtDescribeActive = true
        v.beginDescribe()
        v.setPadding(0, 0, 0, 0)
        setPanelHeight(v, (108 * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        showKeys()
    }

    private fun endWritingToolsDescribe(submit: Boolean) {
        if (!wtDescribeActive) return
        wtDescribeActive = false
        val v = writingToolsView ?: return
        updateKeyboardLayout()
        showPanel(v)
        if (submit) v.submitInstruction() else v.endDescribe()
    }

    /** Shows one full-size page (emoji / clipboard / Writing Tools) in place of the keys. */
    private fun showPanel(panel: View) {
        val h = panelHeight()
        val inset = keyboardView?.let { (it.bottomInset + preferences.bottomSpacingDp * resources.displayMetrics.density).toInt() } ?: 0
        setPanelHeight(panel, h)
        panel.setPadding(0, 0, 0, inset)
        for (other in listOf(emojiPickerView, clipboardDrawerView, writingToolsView, gifPanelView)) if (other !== panel) other?.visibility = View.GONE
        keyboardView?.visibility = View.GONE
        setBarVisible(false)
        translatePanel?.visibility = View.GONE
        panel.visibility = View.VISIBLE
    }

    private fun showMainKeyboard() {
        if (emojiSearchActive) endEmojiSearch(relayout = false)
        if (gifSearchActive) endGifSearch(keep = false, relayout = false)
        if (clipInputActive) endClipInput(keep = false, relayout = false)
        if (wtDescribeActive) { wtDescribeActive = false; updateKeyboardLayout() }
        writingToolsView?.close()
        showKeys()
        emojiPickerView?.visibility = View.GONE
        clipboardDrawerView?.visibility = View.GONE
        writingToolsView?.visibility = View.GONE
        gifPanelView?.visibility = View.GONE
        setBarVisible(!translateActive)
        translatePanel?.visibility = if (translateActive) View.VISIBLE else View.GONE
    }

    private fun showEmojiPicker() {
        val picker = ensureEmojiPicker()
        picker.setRecents(preferences.recentEmojis.take(32))
        picker.showGlobe = preferences.enabledLanguages.size > 1 &&
            (preferences.keysBelowKeyboard || preferences.showGlobeInRow)
        picker.showGif = preferences.gifsEnabled
        picker.showFromStart()
        showPanel(picker)
    }

    // ---------------------------------------------------------------- GIFs (own key, off by default)

    private fun ensureGifPanel(): org.iosclone.keyboard.view.GifPanelView {
        gifPanelView?.let { return it }
        val density = resources.displayMetrics.density
        val v = org.iosclone.keyboard.view.GifPanelView(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (300 * density).toInt())
            onBackToAlphaClicked = { showMainKeyboard() }
            onBackspaceClicked = { onDelete() }
            onSearchRequested = { startGifSearch() }
            onSearchClosed = { endGifSearch(keep = false) }
            onGifSelected = { sendGif(it) }
        }
        contentContainer?.addView(v, 0)
        v.applyTheme(currentTheme)
        gifPanelView = v
        return v
    }

    private fun gifProvider() = org.iosclone.keyboard.gif.GifSecrets.provider(this, preferences.gifsEnabled,
        preferences.gifRating, currentLanguage.localeCode.substringBefore('_'), gifFetch, preferences.gifProvider)

    private fun showGifPanel() {
        if (!preferences.gifsEnabled) return
        cleanGifCache(all = false)
        val v = ensureGifPanel()
        v.provider = gifProvider()
        showPanel(v)
        v.open()
    }

    private fun startGifSearch() {
        val v = gifPanelView ?: return
        gifSearchActive = true
        v.beginSearch()
        v.setPadding(0, 0, 0, 0)
        setPanelHeight(v, (132 * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        showKeys()
    }

    private fun endGifSearch(keep: Boolean, relayout: Boolean = true) {
        if (!gifSearchActive) return
        gifSearchActive = false
        gifPanelView?.endSearch(keep)
        updateKeyboardLayout()
        if (relayout) gifPanelView?.let { showPanel(it) }
    }

    /** Sends a GIF as content, or offers its link when the app doesn't take GIFs. */
    private fun sendGif(item: org.iosclone.keyboard.gif.GifItem) {
        val info = currentInputEditorInfo
        if (!org.iosclone.keyboard.clipboard.RichContent.accepts(info, item.sendMime)) {
            gifLinkOffer = item.pageUrl
            showPhotoStatus(tr("This app doesn’t take GIFs from keyboards. Tap here to insert the link."))
            return
        }
        val dir = java.io.File(cacheDir, "gifs").apply { mkdirs() }
        val file = java.io.File(dir, item.id.filter { it.isLetterOrDigit() }.ifEmpty { "gif" } + ".gif")
        val download = gifDownload
        java.util.concurrent.Executors.newSingleThreadExecutor().execute {
            val bytes = download(item.sendUrl)
            val ok = bytes != null && try { file.writeBytes(bytes); true } catch (_: Exception) { false }
            mainHandler.post {
                if (!ok) { showPhotoStatus(org.iosclone.keyboard.view.GifPanelView.errorText(org.iosclone.keyboard.gif.GifError.Offline())); return@post }
                val sent = org.iosclone.keyboard.clipboard.RichContent.commitImage(this, currentInputConnection, currentInputEditorInfo,
                    file, item.sendMime, item.title.ifBlank { "GIF" })
                if (!sent) {
                    gifLinkOffer = item.pageUrl
                    showPhotoStatus(tr("This app doesn’t take GIFs from keyboards. Tap here to insert the link."))
                }
                // GIPHY's rules: no long-term storage. Gone after 10 minutes.
                mainHandler.postDelayed({ file.delete() }, GIF_KEEP_MS)
            }
        }
    }

    /** Deletes sent GIFs older than 10 minutes (or all of them). */
    private fun cleanGifCache(all: Boolean) {
        val dir = java.io.File(cacheDir, "gifs")
        val cutoff = System.currentTimeMillis() - GIF_KEEP_MS
        dir.listFiles()?.forEach { if (all || it.lastModified() < cutoff) it.delete() }
    }

    fun gifPanelForTest() = gifPanelView
    fun gifSearchActiveForTest() = gifSearchActive
    fun gifLinkOfferForTest() = gifLinkOffer

    /** Search or Rename on the clipboard page: the keys show under a short page and type into the field. */
    private fun startClipInput() {
        val v = clipboardDrawerView ?: return
        v.setPadding(0, 0, 0, 0)
        setPanelHeight(v, (150 * resources.displayMetrics.density).toInt())
        currentMode = if (v.inputMode == "rename") KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        showKeys()
    }

    private fun endClipInput(keep: Boolean, relayout: Boolean = true) {
        val v = clipboardDrawerView ?: return
        if (v.inputMode == null) return
        v.endInput(keep)
        updateKeyboardLayout()
        if (relayout) showPanel(v)
    }

    /** The clipboard page's photo button: the system photo picker adds one. */
    private fun pickClipPhoto() {
        if (!preferences.clipboardHistoryEnabled || isIncognito()) return
        try {
            startActivity(android.content.Intent(this, org.iosclone.keyboard.clipboard.ClipPhotoPickerActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    fun clipInputActiveForTest() = clipInputActive

    private fun showClipboardDrawer() {
        val c = ensureClipboard()
        c.refreshClips()
        showPanel(c)
    }

    /** iOS emoji search: search field + one row of results above the letter keyboard. */
    private fun startEmojiSearch() {
        emojiSearchActive = true
        ensureEmojiPicker().beginSearch()
        emojiPickerView?.setPadding(0, 0, 0, 0)
        setPanelHeight(emojiPickerView, (104 * resources.displayMetrics.density).toInt())
        currentMode = KeyboardMode.LOWERCASE
        updateKeyboardLayout()
        showKeys()
    }

    private fun endEmojiSearch(relayout: Boolean = true) {
        if (!emojiSearchActive) return
        emojiSearchActive = false
        emojiPickerView?.endSearch()
        if (relayout) {
            updateKeyboardLayout()
            showEmojiPicker()
        } else {
            updateKeyboardLayout()
        }
    }

    // ---------------------------------------------------------------- KeyboardActionListener

    override fun onKey(key: KeyDefinition) {
        if (translateActive) {
            when (key.keyType) {
                KeyType.SPACE -> { ownBox()?.type(" "); retranslate() }
                KeyType.RETURN -> insertTranslation()
                else -> Unit
            }
            if (key.keyType == KeyType.SPACE || key.keyType == KeyType.RETURN) return
        }
        val ic = currentInputConnection ?: return

        if (wtDescribeActive) {
            when (key.keyType) {
                KeyType.SPACE -> ownBox()?.type(" ")
                KeyType.RETURN -> endWritingToolsDescribe(submit = true)
                else -> Unit
            }
            return
        }
        if (emojiSearchActive) {
            when (key.keyType) {
                KeyType.SPACE -> ownBox()?.type(" ")
                KeyType.RETURN -> endEmojiSearch()
                else -> Unit
            }
            return
        }
        if (gifSearchActive) {
            when (key.keyType) {
                KeyType.SPACE -> ownBox()?.type(" ")
                KeyType.RETURN -> endGifSearch(keep = true)
                else -> Unit
            }
            return
        }
        if (clipInputActive) {
            when (key.keyType) {
                KeyType.SPACE -> ownBox()?.type(" ")
                KeyType.RETURN -> endClipInput(keep = true)
                else -> Unit
            }
            return
        }

        if ((key.keyType == KeyType.SPACE || key.keyType == KeyType.RETURN) && composeEnd(space = key.keyType == KeyType.SPACE)) {
            // Korean types its space there: it counts as the first of two (double-space period).
            if (key.keyType == KeyType.SPACE && currentLanguage == LanguageLayout.KOREAN) noteSpace(afterWord = true)
            return
        }
        if (key.keyType == KeyType.SPACE || key.keyType == KeyType.RETURN) learnEmailBeforeCursor()

        when (key.keyType) {
            KeyType.SPACE -> {
                val now = android.os.SystemClock.uptimeMillis()
                // Double tap space for period
                val spaceBefore = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                // Our own record of "the last key was a space right after a word" decides; what the
                // app reports only vetoes when it clearly disagrees (some apps answer late).
                val appAgrees = spaceBefore.length < 2 || (spaceBefore[1] == ' ' && endsSentence(spaceBefore[0]))
                if (preferences.doubleSpacePeriodEnabled && lastKeyWasSpace && spaceFollowedWord && (now - lastSpacePressTime < 700) &&
                    wordBuffer.isEmpty() && appAgrees) {
                    ic.deleteSurroundingText(1, 0)
                    ic.commitText(if (japaneseOrChinese()) "。" else ". ", 1)
                    lastSpacePressTime = 0
                    spaceFollowedWord = false
                    currentMode = sentenceCapMode()
                    updateKeyboardLayout()
                    updateNextWordPredictions()
                    return
                }
                // A tapped suggestion or a swipe already typed its space: this press is that space, not
                // one more, so a second press still makes the period (#31).
                if (autoSpaced && spaceBefore.lastOrNull() == ' ' && wordBuffer.isEmpty()) {
                    autoSpaced = false
                    noteSpace(afterWord = spaceBefore.length == 2 && endsSentence(spaceBefore[0]))
                    return
                }
                noteSpace(afterWord = !lastKeyWasSpace && (wordBuffer.isNotEmpty() || spaceBefore.lastOrNull()?.let { endsSentence(it) } == true))
                // iOS: a space after punctuation typed on the 123 / #+= page goes back to letters
                // (after digits it stays, for "10 20 30").
                if ((currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL) &&
                    spaceBefore.lastOrNull()?.let { !it.isDigit() && !it.isWhitespace() } == true) {
                    currentMode = KeyboardMode.LOWERCASE
                    updateKeyboardLayout()
                }

                if (expandShortcut(" ") || autocorrectPendingWord(" ")) return
                val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
                val previousWords = extractPreviousWords(textBefore)

                learnTypedWord(textBefore, previousWords)
                ic.commitText(" ", 1)
                applyContextFix()
                wordBuffer.clear()
                currentWordTouches.clear()
                updateNextWordPredictions()
                refreshAutoCapitalization()
            }

            KeyType.RETURN -> {
                lastKeyWasSpace = false
                if (!expandShortcut("") && !autocorrectPendingWord("")) learnTypedWord(ic.getTextBeforeCursor(100, 0)?.toString().orEmpty())
                if (returnActionId != EditorInfo.IME_ACTION_NONE && returnActionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    ic.performEditorAction(returnActionId)
                } else {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                }
                wordBuffer.clear()
                currentWordTouches.clear()
                suggestionStripView?.clearSuggestions()
                // New line (or the field sent and cleared): sentence-start predictions, like iOS,
                // once the app has applied the Enter.
                keyboardView?.post { refreshAutoCapitalization(); updateNextWordPredictions() }
            }

            KeyType.DICTATION -> if (keyboardView?.layout?.micIsTools == true) showToolsBar(key) else if (translateKeyOn()) { if (translateActive) endTranslate() else startTranslate() } else toggleDictation()

            else -> {}
        }
    }

    override fun onText(text: String, touchX: Float, touchY: Float) {
        selectMode = false
        lastGlideWord = null
        if (keyboardView?.layout?.isFlick == true && flickKey(text)) return
        cursorWordFix = null
        ownBox()?.let { box ->
            box.type(text)
            if (translateActive) retranslate()
            if (currentMode == KeyboardMode.UPPERCASE && !emojiSearchActive) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
            return
        }
        // Before composing: Vietnamese and Korean letters end the run of spaces too (#31).
        lastKeyWasSpace = false; autoSpaced = false
        if (composeText(text)) return
        // Typing while dictating (iOS): keep listening; the live words step aside.
        if (voiceDictationEngine.isDictationActive) liveDictation.userEdited()
        val ic = currentInputConnection ?: return
        punctSpaceRemoved = null
        // "word ." → "word.": punctuation typed after a space hugs the word (iOS / Gboard), so
        // a space from a suggestion, glide or autocorrect never ends up before it. French keeps
        // its space before ! and ? (French typography); ; and : are left alone so ":)" still works. Backspace right after puts the space back.
        if (text.length == 1 && text[0] in SPACE_HUGGING_PUNCT && wordBuffer.isEmpty() &&
            !(preferences.activeLanguage == LanguageLayout.AZERTY && text[0] in "!?")) {
            val before = ic.getTextBeforeCursor(3, 0)?.toString().orEmpty()
            val selected = ic.getSelectedText(0)
            if (before.length >= 2 && before.last() == ' ' && before[before.length - 2].let { it.isLetterOrDigit() || it in ")\"'’”»" } &&
                selected.isNullOrEmpty()) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(text, 1)
                ic.endBatchEdit()
                punctSpaceRemoved = text[0]
                wordBuffer.clear(); currentWordTouches.clear()
                if (isSentenceEnd(text[0]) && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL) {
                    currentMode = sentenceCapMode(); updateKeyboardLayout()
                } else refreshAutoCapitalization()
                updateNextWordPredictions()
                return
            }
        }
        // Punctuation ends the word: autocorrect it first ("helo," → "hello,").
        if (text.length == 1 && (isSentenceEnd(text[0]) || isClauseMark(text[0]))) {
            if (expandShortcut(text) || autocorrectPendingWord(text)) {
                if (isSentenceEnd(text[0]) && currentMode != KeyboardMode.NUMERIC && currentMode != KeyboardMode.SYMBOL) { currentMode = sentenceCapMode(); updateKeyboardLayout() }
                return
            }
            learnTypedWord(ic.getTextBeforeCursor(100, 0)?.toString().orEmpty())
        }
        if (text.length == 1 && currentLanguage.isEthiopic && ic.getSelectedText(0).isNullOrEmpty()) {
            org.iosclone.keyboard.ime.Ethiopic.join(ic.getTextBeforeCursor(1, 0)?.lastOrNull(), text[0])?.let { joined ->
                ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(joined.toString(), 1); ic.endBatchEdit()
                // One letter, two taps: the taps no longer match the word letter for letter.
                if (wordBuffer.isNotEmpty()) wordBuffer.setCharAt(wordBuffer.length - 1, joined)
                currentWordTouches.clear()
                updateSuggestions()
                return
            }
        }
        ic.commitText(text, 1)
        if (text.length == 1 && (text[0] in ".,!?" || text[0] == '؟' || text[0] == '،')) applyContextFix()

        if (text.length == 1 && text[0].inWord()) {
            wordKeyMatrix()
            // The app changed the text under the word, or the cursor was put at its end: go on with all of it.
            if (wordBuffer.isEmpty()) ic.getTextBeforeCursor(40, 0)?.toString()?.dropLast(1)?.takeLastWhile { it.inWord() }
                ?.takeIf { it.isNotEmpty() && it.length <= 32 }?.let { wordBuffer.append(it) }
            if (touchX >= 0f && touchY >= 0f) {
                currentWordTouches.add(org.iosclone.keyboard.dictionary.TouchPoint(text[0], touchX, touchY))
            }
            wordBuffer.append(text)
            updateSuggestions()

            if (currentMode == KeyboardMode.UPPERCASE) {
                currentMode = KeyboardMode.LOWERCASE
                updateKeyboardLayout()
            }
        } else {
            wordBuffer.clear()
            currentWordTouches.clear()
            updateNextWordPredictions()
            // iOS returns to letters after typing a space-ending symbol like "'" on the 123 page
            if (currentMode == KeyboardMode.NUMERIC && text == "'") onModeChange(KeyboardMode.LOWERCASE)
            refreshAutoCapitalization()
        }
    }

    /** Kana keyboard: the cursor keys and the key that changes the kana just typed (は → ば → ぱ). */
    private fun flickKey(text: String): Boolean {
        val flick = org.iosclone.keyboard.layout.KanaFlick
        when (text) {
            flick.LEFT, flick.RIGHT -> {
                if (ownBox() != null) return true
                if (isComposing()) resetComposition(commit = true)
                onCursorMoved(if (text == flick.LEFT) -1 else 1)
            }
            flick.FORMS -> {
                val box = ownBox()
                val last = (if (box != null) box.text().lastOrNull() else reading.lastOrNull()) ?: return true
                val next = flick.nextForm(last) ?: return true
                if (box != null) { box.backspace(); box.type(next.toString()); if (translateActive) retranslate() }
                else { reading.setCharAt(reading.length - 1, next); showComposition() }
            }
            else -> return false
        }
        return true
    }

    /** The punctuation that just took the place of a space ("word ." → "word."), for backspace. */
    private var punctSpaceRemoved: Char? = null

    override fun onDelete() {
        cursorWordFix = null
        lastKeyWasSpace = false; autoSpaced = false
        ownBox()?.let { box ->
            box.backspace()
            if (translateActive) retranslate()
            return
        }
        if (composeDelete()) return
        if (voiceDictationEngine.isDictationActive) liveDictation.userEdited()
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        // Backspace right after "word ." became "word.": back to "word " (the space comes back).
        punctSpaceRemoved?.let { p ->
            punctSpaceRemoved = null
            if (textBefore.endsWith(p) && ic.getSelectedText(0).isNullOrEmpty()) {
                ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(" ", 1); ic.endBatchEdit()
                refreshAutoCapitalization()
                updateNextWordPredictions()
                return
            }
        }

        // iOS: backspace right after an autocorrection restores what was typed
        // The typed word is only kept (and learned) once the user goes on with it: deleting it
        // instead means they just wanted it gone, so one backspace never blocks a fix for good.
        keptAfterUndo?.let { w ->
            keptAfterUndo = null
            if (newlyIgnored) dictionaryEngine.undoManager.forgetForNow(w)
        }
        if (undoShortcut()) return
        val undoRecord = dictionaryEngine.undoManager.shouldUndoOnDelete(textBefore, remember = false)
        if (undoRecord != null) {
            val len = undoRecord.autocorrectedTo.length + undoRecord.separator.length
            ic.deleteSurroundingText(len, 0)
            ic.commitText(undoRecord.originalTyped, 1)
            if (!dictionaryEngine.incognito) dictionaryEngine.dropFixFor(undoRecord.originalTyped)
            // Private fields leave nothing behind: there only [keptAfterUndo] keeps the word as typed.
            newlyIgnored = !dictionaryEngine.incognito && dictionaryEngine.undoManager.ignoreForNow(undoRecord.originalTyped)
            wordBuffer.clear()
            currentWordTouches.clear()
            if (composerLanguage()) {
                // Built letter by letter: nothing is taken up again, the word is just left alone from now on.
                if (newlyIgnored) dictionaryEngine.undoManager.ignoreWordPermanently(undoRecord.originalTyped)
                suggestionStripView?.clearSuggestions()
                return
            }
            keptAfterUndo = undoRecord.originalTyped
            wordBuffer.append(undoRecord.originalTyped)
            updateSuggestions()
            return
        }

        val selected = ic.getSelectedText(0)
        var deleted = 0
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else if (textBefore.isEmpty()) {
            // Nothing before the cursor (or the app hides it): send a real DEL key event.
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        } else {
            // An emoji goes whole, also a family, a flag or one with a skin tone (iOS); letters
            // with separate accents still lose the accent first.
            val last = textBefore.substring(stepFrom(textBefore.length, -1, 0 to textBefore))
            val count = if (last.any { it.isSurrogate() || it == '\uFE0F' || it == '\u20E3' }) last.length else 1
            ic.deleteSurroundingText(count, 0)
            deleted = count
        }

        if (currentWordTouches.isNotEmpty()) currentWordTouches.removeAt(currentWordTouches.size - 1)
        if (wordBuffer.isNotEmpty()) {
            wordBuffer.deleteCharAt(wordBuffer.length - 1)
            updateSuggestions()
        } else {
            // Backspacing into a word (e.g. to fix a typo): it's the word being typed again,
            // so the bar shows fixes and completions for it instead of next-word guesses (iOS).
            val now = if (deleted > 0) textBefore.dropLast(deleted) else ""
            val after = try { ic.getTextAfterCursor(1, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
            val word = now.takeLastWhile { it.inWord() }
            if (word.isNotEmpty() && word.length <= 32 && (after.isEmpty() || !after[0].inWord()) && !composerLanguage()) {
                currentWordTouches.clear()
                if (editingFrom == null) editingFrom = word
                wordBuffer.append(word)
                updateSuggestions()
            } else {
                updateNextWordPredictions()
            }
            keyboardView?.post { refreshAutoCapitalization() }
        }
    }

    override fun onShiftToggle() {
        val now = System.currentTimeMillis()
        currentMode = when (currentMode) {
            KeyboardMode.LOWERCASE -> KeyboardMode.UPPERCASE
            KeyboardMode.UPPERCASE -> if (now - lastShiftPressTime < 300) KeyboardMode.CAPS_LOCK else KeyboardMode.LOWERCASE
            KeyboardMode.CAPS_LOCK -> KeyboardMode.LOWERCASE
            else -> KeyboardMode.LOWERCASE
        }
        lastShiftPressTime = now
        updateKeyboardLayout()
    }

    /**
     * Returns true when the next typed letter should start a capitalized word:
     * at the start of a field or line, or right after sentence-ending punctuation.
     * Common abbreviations ("z.B.", "e.g.", "b.") are deliberately not treated as sentence ends.
     */
    /** Ends a sentence: . ! ? and the Arabic question mark ؟. */
    private fun isSentenceEnd(c: Char): Boolean = c == '。' || c == '！' || c == '？' || c == '.' || c == '!' || c == '?' || c == '؟' || c == '।' || c == '።' || c == '။' || c == '។' || c == '։'

    /** Separates clauses: , ; : and the Arabic comma ، and semicolon ؛. */
    private fun isClauseMark(c: Char): Boolean = c == ',' || c == ';' || c == ':' || c == '،' || c == '؛' || c == '፣' || c == '፤' || c == '၊'

    private fun isAtSentenceStart(textBefore: String?): Boolean {
        if (textBefore.isNullOrEmpty()) return true
        val trimmed = textBefore.trimEnd(' ')
        // The cursor must sit at a word boundary (text ends in a space or newline); otherwise we are mid-word
        if (trimmed.isEmpty()) return true
        if (trimmed.last() != '\n' && trimmed.length == textBefore.length) return false
        var i = trimmed.length - 1
        // Skip trailing closing quotes and brackets so `."` or `?)` still count as sentence ends
        while (i >= 0 && (trimmed[i] == '"' || trimmed[i] == '“' || trimmed[i] == '”' ||
                trimmed[i] == '»' || trimmed[i] == '›' || trimmed[i] == '’' ||
                trimmed[i] == '\'' || trimmed[i] == ')' || trimmed[i] == ']')
        ) i--
        if (i < 0) return false
        val c = trimmed[i]
        if (c == '\n') return true
        if (c == '!' || c == '?' || c == '…' || c == '‼' || c == '⁇' || c == '؟') return true
        if (c == '.') {
            // Heuristic abbreviation guard: ".<letter>." (z.B., e.g.) or single-letter "b."
            if (i >= 2 && trimmed[i - 1].isLetter() && trimmed[i - 2] == '.') return false
            if (i == 1 && trimmed[0].isLetter()) return false
            return true
        }
        return false
    }

    /**
     * Re-evaluates the shift state from the text around the cursor and lights the
     * shift key up when the next word should be capitalized (Gboard/iOS behaviour).
     * Manual CAPS_LOCK and symbol/number layouts are never touched.
     */
    /** Shift for a new sentence, except in scripts without capitals. */
    private fun sentenceCapMode() = if (currentLanguage.caseless) KeyboardMode.LOWERCASE else KeyboardMode.UPPERCASE

    private fun refreshAutoCapitalization() {
        if (currentMode == KeyboardMode.CAPS_LOCK ||
            currentMode == KeyboardMode.NUMERIC ||
            currentMode == KeyboardMode.SYMBOL
        ) return
        // Scripts without capitals: there shift types other letters (Korean ㄱ → ㄲ), so it is never turned on by itself.
        val wanted = preferences.autoCapitalizationEnabled && autoCapEligibleField && !currentLanguage.caseless
        val shouldCap = wanted && isAtSentenceStart(
            try {
                currentInputConnection?.getTextBeforeCursor(48, 0)?.toString()
            } catch (e: Exception) {
                null
            }
        )
        val newMode = if (shouldCap) KeyboardMode.UPPERCASE else KeyboardMode.LOWERCASE
        if (newMode != currentMode) {
            currentMode = newMode
            updateKeyboardLayout()
        }
    }

    override fun onModeChange(mode: KeyboardMode) {
        currentMode = mode
        updateKeyboardLayout()
    }

    /** Globe tap: next keyboard in the user's list (iOS). With one keyboard, open the menu. */
    override fun onLanguageSwitch() {
        if (isComposing()) resetComposition(commit = true)
        val langs = preferences.enabledLanguages
        if (langs.size <= 1) {
            keyboardView?.layout?.let { onGlobeLongPress(RectF(it.globeButtonBounds)) }
            return
        }
        val next = langs[(langs.indexOf(currentLanguage) + 1).mod(langs.size)]
        onLanguageSelected(next)
    }

    override fun onLanguageSelected(language: LanguageLayout) {
        if (isComposing()) resetComposition(commit = true)
        if (language != currentLanguage) {
            languageBeforeDownload = currentLanguage
            dictionaryEngine.keyboardSwitched(extractPreviousWords(currentInputConnection?.getTextBeforeCursor(100, 0)?.toString() ?: ""))
            wordBuffer.clear()
            currentWordTouches.clear()
            editingFrom = null
            dictionaryEngine.undoManager.reset()
            suggestionStripView?.clearSuggestions()
        }
        currentLanguage = language
        ensureLanguagePacks(language)
        preferences.activeLanguage = currentLanguage
        dictionaryEngine.setLanguage(currentLanguage)
        updateSecondaryLanguages()
        // Shift follows the new script: off in Korean (no capitals), back on at a sentence start in English.
        if (currentMode == KeyboardMode.UPPERCASE || currentMode == KeyboardMode.LOWERCASE) refreshAutoCapitalization()
        updateKeyboardLayout()
        if (dictionaryEngine.isReady && wordBuffer.isEmpty() && !offerGlideAgain()) updateNextWordPredictions()
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        // Follow the subtype selected in the system input settings (e.g. German).
        val locale = newSubtype?.let { it.languageTag.ifBlank { it.locale } }?.takeIf { it.isNotBlank() } ?: return
        val layout = LanguageLayout.fromLocale(locale)
        // English (UK) picked in Android's keyboard list: the £ number page (Settings › English can undo it).
        if (locale.replace('_', '-').equals("en-GB", ignoreCase = true) && preferences.englishRegion != "gb") {
            preferences.englishRegion = "gb"
            if (layout == currentLanguage) updateKeyboardLayout()
        }
        if (layout != currentLanguage) {
            val langs = preferences.enabledLanguages
            if (layout !in langs) preferences.enabledLanguages = langs + layout
            onLanguageSelected(layout)
        }
    }

    override fun onOneHandedModeChange(oneHandedMode: OneHandedMode) {
        this.oneHandedMode = oneHandedMode
        preferences.oneHandedMode = oneHandedMode
        updateKeyboardLayout()
    }

    override fun onEmojiPickerRequested() = showEmojiPicker()

    override fun onAccentBar(items: List<String>?, selectedIndex: Int) {
        suggestionStripView?.showAccentBar(items, selectedIndex)
    }

    override fun accentIndexAt(screenX: Float): Int? = suggestionStripView?.accentIndexAtScreenX(screenX)

    /** Globe / emoji held: the iOS keyboard menu (SS: Keyboard Settings…, languages, Emoji…). */
    override fun onGlobeLongPress(anchor: RectF) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        val menu = IOSContextMenu(this, currentTheme)
            .item(tr("Keyboard Settings…")) { openSettings() }
        for (lang in preferences.enabledLanguages) {
            menu.item(lang.localName, selected = lang == currentLanguage) { onLanguageSelected(lang) }
        }
        menu.item("Emoji") { showEmojiPicker() }
        if (preferences.translationEnabled) menu.item("Translate") { startTranslate() }
        if (preferences.dictationEnabled && !preferences.showMicKey) menu.item("Dictation") { startDictation() }
        menu.item("Clipboard") { showClipboardDrawer() }
        if (!isWideScreen()) menu.item(if (preferences.floatingKeyboard) "Dock Keyboard" else "Floating Keyboard") { toggleFloating() }
        menu.item(tr("Keyboard Feedback…")) {
            openUrl("https://github.com/qxmcu/ios-keyboard-android/issues")
        }
        if (!isWideScreen()) {
            menu.iconItem("ic_kb_left", oneHandedMode == OneHandedMode.LEFT_DOCKED, tr("Left-handed keyboard")) {
                onOneHandedModeChange(OneHandedMode.LEFT_DOCKED)
            }
            menu.iconItem("ic_kb_full", oneHandedMode == OneHandedMode.NORMAL, tr("Full keyboard")) {
                onOneHandedModeChange(OneHandedMode.NORMAL)
            }
            menu.iconItem("ic_kb_right", oneHandedMode == OneHandedMode.RIGHT_DOCKED, tr("Right-handed keyboard")) {
                onOneHandedModeChange(OneHandedMode.RIGHT_DOCKED)
            }
        }
        openMenu = menu
        menu.show(kv, anchor.left, anchor.top)
        // Keep the finger down and slide onto an item (iOS); lifting on it picks it.
        if (menu.isShowing) kv.menuDrag = menu
    }

    /** "⋯" on foldables / tablets: Split or Full keyboard (iPhone Duo style). */
    override fun onLayoutMenuRequested(anchor: RectF) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        val split = preferences.splitKeyboard
        val d = resources.displayMetrics.density
        openMenu = IOSContextMenu(this, currentTheme)
            .item("Full", selected = !split) { preferences.splitKeyboard = false; updateKeyboardLayout() }
            .item("Split", selected = split) { preferences.splitKeyboard = true; updateKeyboardLayout() }
            .also { it.show(kv, anchor.centerX() - 90 * d, anchor.top, widthDp = 180) }
    }

    /** Two-finger trackpad selection: the fixed end and the moving end (absolute offsets). */
    private var selectAnchor = -1
    private var selectEnd = -1
    /** Drag Selected Text: the block being moved, or null. */
    private var dragText: String? = null

    private fun selectionNow(): Triple<Int, Int, Int>? {
        val ex = currentInputConnection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return null
        val len = ex.startOffset + (ex.text?.length ?: return null)
        return Triple(ex.startOffset + ex.selectionStart, ex.startOffset + ex.selectionEnd, len)
    }

    override fun onTrackpadSelecting(active: Boolean) {
        if (!active) { selectAnchor = -1; selectEnd = -1; return }
        dragText = null
        val (a, b, _) = selectionNow() ?: return
        selectAnchor = minOf(a, b); selectEnd = maxOf(a, b)
    }

    /** Where the dragged text started, to tidy the spaces it leaves behind. */
    private var dragFrom = -1

    /** Dropping moved words: one space where they were, a space on each side where they land (iOS). */
    private fun finishTextDrag() {
        val text = dragText ?: return
        val from = dragFrom
        dragText = null; dragFrom = -1
        if (from < 0) return
        val st = fieldState() ?: return
        val at = minOf(st.selStart, st.selEnd)
        if (at == from || at < 0 || at + text.length > st.text.length || st.text.substring(at, at + text.length) != text) return
        val edits = org.iosclone.keyboard.service.MoveTidy.edits(st.text, at, text.length, from)
        if (edits.isEmpty()) return
        val ic = currentInputConnection ?: return
        var start = at
        ic.beginBatchEdit()
        for (e in edits) {
            ic.setSelection(e.pos, e.pos + e.delete)
            ic.commitText(e.insert, 1)
            if (e.pos < start || (e.pos == start && e.insert.isNotEmpty())) start += e.insert.length - e.delete
        }
        ic.setSelection(start, start + text.length)
        ic.endBatchEdit()
    }

    /** Moves the selected text by [steps] characters without touching the clipboard. */
    private fun dragSelection(steps: Int): Boolean {
        val text = dragText ?: return false
        val ic = currentInputConnection ?: return false
        val (a, b, len) = selectionNow() ?: return false
        val start = minOf(a, b)
        val (base, all) = textAround(ic) ?: return false
        // Where it can land: the text without the piece being dragged.
        val rest = all.removeRange((start - base).coerceIn(0, all.length), (start - base + text.length).coerceIn(0, all.length))
        val target = stepFrom(start, steps, base to rest).coerceIn(0, maxOf(0, len - text.length))
        if (target == start) return true
        ic.beginBatchEdit()
        ic.setSelection(start, start + text.length)
        ic.commitText("", 1)
        ic.setSelection(target, target)
        ic.commitText(text, 1)
        ic.setSelection(target, target + text.length)
        ic.endBatchEdit()
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        return true
    }

    private val editHistory = EditHistory()

    private fun fieldState(): EditHistory.State? {
        val req = android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 20_000 }
        val ex = currentInputConnection?.getExtractedText(req, 0) ?: return null
        if (ex.startOffset != 0 || ex.partialStartOffset > 0) return null
        val t = ex.text?.toString() ?: return null
        return EditHistory.State(t, ex.selectionStart, ex.selectionEnd)
    }

    private fun recordHistory() {
        if (!privateInput && !fieldNoLearning && !isIncognito()) fieldState()?.let { editHistory.observe(it) }
    }

    /**
     * Swipe Gestures: undo / redo one word, delete run or paste. Uses the keyboard's own
     * history of this field; falls back to the app's Ctrl+Z / Ctrl+Shift+Z.
     */
    fun undoRedo(redo: Boolean) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        val target = if (redo) editHistory.redo() else editHistory.undo()
        val current = fieldState()
        if (target != null && current != null) {
            ic.beginBatchEdit()
            ic.setSelection(0, current.text.length)
            ic.commitText(target.text, 1)
            ic.setSelection(target.selStart, target.selEnd)
            ic.endBatchEdit()
            wordBuffer.clear()
            mainHandler.postDelayed({ reopenWordOrPredict(); refreshAutoCapitalization() }, 40)
            return
        }
        val meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or
            (if (redo) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
        val now = android.os.SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_Z, 0, meta))
        wordBuffer.clear()
        mainHandler.postDelayed({ updateNextWordPredictions(); refreshAutoCapitalization() }, 40)
    }

    /**
     * After undo / redo the cursor can land right after a word: like backspacing into it,
     * the bar shows completions and fixes for that word; otherwise next-word predictions.
     */
    private fun reopenWordOrPredict() {
        val ic = currentInputConnection ?: return
        val before = try { ic.getTextBeforeCursor(40, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val after = try { ic.getTextAfterCursor(1, 0)?.toString().orEmpty() } catch (_: Exception) { "" }
        val word = before.takeLastWhile { it.inWord() }
        if (word.isNotEmpty() && word.length <= 32 && (after.isEmpty() || !after[0].inWord()) && !composerLanguage()) {
            currentWordTouches.clear()
            wordBuffer.clear(); wordBuffer.append(word)
            updateSuggestions()
        } else updateNextWordPredictions()
    }

    /** The text around the cursor or selection, and where it starts in the field. */
    private fun textAround(ic: android.view.inputmethod.InputConnection): Pair<Int, String>? {
        val (a, b, _) = selectionNow() ?: return null
        val before = ic.getTextBeforeCursor(1000, 0)?.toString().orEmpty()
        val selected = if (a != b) ic.getSelectedText(0)?.toString().orEmpty() else ""
        val after = ic.getTextAfterCursor(1000, 0)?.toString().orEmpty()
        return minOf(a, b) - before.length to before + selected + after
    }

    /**
     * [pos] moved by [steps] letters in [around] (where the text starts, and the text). An emoji
     * or a letter with its accents is one step: stopping inside one would break it.
     */
    private fun stepFrom(pos: Int, steps: Int, around: Pair<Int, String>): Int {
        val (base, text) = around
        val chars = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(text) }
        var at = (pos - base).coerceIn(0, text.length)
        repeat(kotlin.math.abs(steps)) {
            at = if (steps < 0) (if (at <= 0) 0 else chars.preceding(at)) else (if (at >= text.length) text.length else chars.following(at))
        }
        return base + at
    }

    override fun onCursorMoved(deltaSteps: Int) {
        val ic = currentInputConnection ?: return
        if (dragSelection(deltaSteps)) return
        if (selectAnchor >= 0) {
            val len = selectionNow()?.third ?: return
            val end = if (selectEnd > len) len else stepFrom(selectEnd, deltaSteps, textAround(ic) ?: return)
            if (end != selectEnd) {
                selectEnd = end
                ic.setSelection(minOf(selectAnchor, end), maxOf(selectAnchor, end))
                audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
            }
            return
        }
        val textBefore = ic.getTextBeforeCursor(1000, 0) ?: ""
        val textAfter = ic.getTextAfterCursor(1000, 0) ?: ""
        if (textBefore.isEmpty() && textAfter.isEmpty()) {
            // Apps that hide their text still understand arrow keys.
            val code = if (deltaSteps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(kotlin.math.abs(deltaSteps)) { sendDownUpKeyEvents(code) }
            return
        }
        val extracted = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
        val currentPos = extracted?.let { it.startOffset + it.selectionStart } ?: textBefore.length
        val base = currentPos - textBefore.length
        val target = stepFrom(currentPos, deltaSteps, base to "$textBefore$textAfter")
        if (target != currentPos) {
            ic.setSelection(target, target)
            if (keyboardView?.isTrackpadMode == true) mainHandler.post { updateLoupe() }
            audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        }
    }

    override fun onCursorMovedVertical(lines: Int) {
        val code = if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
        repeat(kotlin.math.abs(lines)) { sendDownUpKeyEvents(code) }
        mainHandler.postDelayed({ if (keyboardView?.isTrackpadMode == true) updateLoupe() }, 30)
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
    }

    /** Last caret position reported by the app (screen px): x, line top, line bottom. */
    private var caretOnScreen: FloatArray? = null
    private val caretBuf = FloatArray(2)

    /**
     * Refreshes the cursor loupe. When the app reports where its caret is, the loupe
     * floats right above it (iOS); otherwise it shows in the prediction bar.
     */
    private fun updateLoupe() {
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(24, 0)?.toString().orEmpty().dropWhile { it.isLowSurrogate() }
        val after = ic?.getTextAfterCursor(24, 0)?.toString().orEmpty().dropLastWhile { it.isHighSurrogate() }
        val caret = caretOnScreen
        val overlay = keyPopupOverlayView
        if (caret != null && overlay != null && overlay.isAttachedToWindow) {
            overlay.getLocationOnScreen(locationBuf)
            val top = caret[1] - locationBuf[1]
            // Only when the caret is above the keyboard (inside our full-height window).
            if (top >= 0f && top < (rootLayout?.top ?: 0)) {
                overlay.showCursorLoupe(caret[0] - locationBuf[0], top, caret[2] - caret[1], before, after)
                suggestionStripView?.showLoupe(null)
                return
            }
        }
        overlay?.hideCursorLoupe()
        suggestionStripView?.showLoupe(before, after)
    }

    override fun onUpdateCursorAnchorInfo(info: android.view.inputmethod.CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(info)
        val x = info.insertionMarkerHorizontal
        if (x.isNaN()) { caretOnScreen = null; return }
        // Local → screen coordinates with the app's matrix.
        val m = info.matrix
        caretBuf[0] = x; caretBuf[1] = info.insertionMarkerTop
        m.mapPoints(caretBuf)
        val sx = caretBuf[0]; val sTop = caretBuf[1]
        caretBuf[0] = x; caretBuf[1] = info.insertionMarkerBottom
        m.mapPoints(caretBuf)
        caretOnScreen = floatArrayOf(sx, sTop, caretBuf[1])
        if (keyboardView?.isTrackpadMode == true) updateLoupe()
    }

    /** Ask the app to report its caret position while the trackpad is on (and only then). */
    private fun monitorCursor(on: Boolean) {
        val ic = currentInputConnection ?: return
        try {
            ic.requestCursorUpdates(
                if (on) android.view.inputmethod.InputConnection.CURSOR_UPDATE_IMMEDIATE or
                    android.view.inputmethod.InputConnection.CURSOR_UPDATE_MONITOR else 0
            )
        } catch (_: Exception) {}
        if (!on) caretOnScreen = null
    }

    override fun onTrackpadStateChanged(active: Boolean) {
        monitorCursor(active)
        selectAnchor = -1; selectEnd = -1
        if (!active) finishTextDrag()
        dragText = if (active && preferences.dragSelectedText) currentInputConnection?.getSelectedText(0)?.toString()?.takeIf { it.isNotEmpty() } else null
        dragFrom = if (dragText != null) selectionNow()?.let { minOf(it.first, it.second) } ?: -1 else -1
        if (active) updateLoupe() else { suggestionStripView?.showLoupe(null); keyPopupOverlayView?.hideCursorLoupe() }
        if (!active) {
            wordBuffer.clear()
            currentWordTouches.clear()
            updateNextWordPredictions()
            refreshAutoCapitalization()
        }
    }

    /** Word inserted by the last swipe, so tapping an alternative in the bar swaps it. */
    private var lastGlideWord: String? = null

    override fun onGlideTypingCompleted(read: List<String>) {
        val candidates = read.filterNot { dictionaryEngine.isBlocked(it) }.ifEmpty { read }
        if (candidates.isEmpty()) return
        if (translateActive) {
            val p = translatePanel ?: return
            p.append((if (p.sourceText.isNotEmpty() && !p.sourceText.endsWith(" ")) " " else "") + candidates.first() + " ")
            retranslate()
            return
        }
        val ic = currentInputConnection ?: return
        if (currentMode == KeyboardMode.NUMERIC || currentMode == KeyboardMode.SYMBOL) {
            ic.commitText(candidates.first(), 1)
            return
        }
        fun cased(w: String) = when (currentMode) {
            KeyboardMode.CAPS_LOCK -> currentLanguage.capitals(w)
            KeyboardMode.UPPERCASE -> currentLanguage.capital(w)
            else -> if (w == "i" || w.startsWith("i'")) w.replaceFirstChar { it.uppercaseChar() } else w
        }
        val words = candidates.map { cased(it) }
        // A swiped word gets a space before it if it would otherwise touch the previous word.
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([{\"'“‘/@#") " " else ""
        val top = words.first()
        ic.commitText("$lead$top ", 1)
        lastGlideWord = "$top "
        autoSpaced = true; lastKeyWasSpace = false
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        dictionaryEngine.onWordCommitted(top, previousWords = extractPreviousWords(textBefore).dropLast(1))
        wordBuffer.clear()
        currentWordTouches.clear()
        if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
        // iOS shows the other guesses so a wrong swipe is one tap to fix.
        val alts = words.drop(1)
        if (alts.isNotEmpty() && preferences.predictiveTextEnabled) {
            suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
                centerCandidate = alts.getOrNull(0) ?: "", leftCandidate = top, rightCandidate = alts.getOrNull(1) ?: "",
                isExactMatch = true, rawTypedWord = ""
            ))
        } else {
            updateNextWordPredictions()
        }
    }

    /**
     * The language was switched right after a swipe: the swipe is read again in the new language
     * and the bar offers what it says there. Nothing changes until one of them is tapped.
     */
    private fun offerGlideAgain(): Boolean {
        val typed = lastGlideWord ?: return false
        if (!preferences.predictiveTextEnabled || privateInput) return false
        if (currentInputConnection?.getTextBeforeCursor(typed.length, 0)?.toString() != typed) return false
        val word = typed.trim()
        val capital = word.first().isUpperCase()
        val words = keyboardView?.readGlideAgain().orEmpty().filterNot { dictionaryEngine.isBlocked(it) }
            .map { if (capital) currentLanguage.capital(it) else it }.distinct()
        if (words.isEmpty() || words.first() == word) return false
        suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
            centerCandidate = words[0], leftCandidate = words.getOrElse(1) { "" }, rightCandidate = words.getOrElse(2) { "" },
            isExactMatch = true, rawTypedWord = ""))
        return true
    }

    override fun getGlideDecoder() = dictionaryEngine.glideDecoder()

    override fun getGlideContext(): ((String) -> Long)? {
        val textBefore = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString() ?: return null
        if (textBefore.isNotEmpty() && !textBefore.last().isWhitespace()) return null
        return dictionaryEngine.glideContext(extractPreviousWords(textBefore).lastOrNull())
    }

    override fun getDictionaryTrie(): Trie? {
        return dictionaryEngine.getTrie(currentLanguage)
    }

    /** iOS-style wrong-word fixes from context once a word ends ("your welcome" → "you're welcome"). */
    private fun applyContextFix() {
        if (privateInput || !autocorrectOn() || currentLanguage != LanguageLayout.QWERTY) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(60, 0)?.toString() ?: return
        val (n, repl) = org.iosclone.keyboard.dictionary.ContextFixes.fix(before) ?: return
        ic.beginBatchEdit(); ic.deleteSurroundingText(n, 0); ic.commitText(repl, 1); ic.endBatchEdit()
    }

    // Drag left from ⌫ to delete whole words.
    private var swipeAnchor = -1
    private var swipeLen = 0

    override fun onDeleteSwipe(words: Int) {
        val ic = currentInputConnection ?: return
        if (swipeAnchor < 0) {
            if (isComposing()) resetComposition(commit = true)
            val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
            swipeAnchor = if (et != null) et.startOffset + et.selectionEnd else -1
            if (swipeAnchor < 0) return
        }
        swipeLen = wordsBackLength(fullTextBeforeAnchor(ic), words)
        ic.setSelection(swipeAnchor - swipeLen, swipeAnchor)
    }

    override fun onDeleteSwipeEnd(delete: Boolean) {
        val ic = currentInputConnection
        if (ic != null && swipeAnchor >= 0) {
            if (delete && swipeLen > 0) { ic.setSelection(swipeAnchor - swipeLen, swipeAnchor); ic.commitText("", 1) }
            else ic.setSelection(swipeAnchor, swipeAnchor)
        }
        swipeAnchor = -1; swipeLen = 0
        wordBuffer.clear(); currentWordTouches.clear()
        updateNextWordPredictions()
        refreshAutoCapitalization()
    }

    private fun fullTextBeforeAnchor(ic: android.view.inputmethod.InputConnection): String {
        val et = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest().apply { hintMaxChars = 4000 }, 0) ?: return ""
        val end = (swipeAnchor - et.startOffset).coerceIn(0, et.text.length)
        return et.text.substring(0, end)
    }

    /** Length of the last [words] words (with the spaces before each) at the end of [before]. */
    private fun wordsBackLength(before: String, words: Int): Int {
        var i = before.length
        repeat(words) {
            while (i > 0 && before[i - 1].isWhitespace()) i--
            if (i > 0 && !before[i - 1].isLetterOrDigit()) { while (i > 0 && !before[i - 1].isLetterOrDigit() && !before[i - 1].isWhitespace()) i-- }
            else while (i > 0 && (before[i - 1].isLetterOrDigit() || before[i - 1] == '\'')) i--
        }
        return before.length - i
    }

    /** Set by the space bar, cleared by any other key (double-space period needs two in a row). */
    private var lastKeyWasSpace = false

    /**
     * Autocorrects the word being typed when it ends: on space, on punctuation (". , ! ? ; :")
     * and on return, like iOS. Commits the fix followed by [separator] and returns true when
     * it changed something (the caller then doesn't type the separator itself).
     */
    /** Letter positions the current word was typed on (the 123 page may be showing now). */
    private var letterKeyMatrix: Map<Char, org.iosclone.keyboard.dictionary.KeyCenter>? = null

    private fun wordKeyMatrix(): Map<Char, org.iosclone.keyboard.dictionary.KeyCenter>? {
        val l = keyboardView?.layout
        val letters = l != null && (l.mode == KeyboardMode.LOWERCASE || l.mode == KeyboardMode.UPPERCASE || l.mode == KeyboardMode.CAPS_LOCK)
        if (letters) letterKeyMatrix = l!!.keyMatrix
        return letterKeyMatrix ?: if (letters) l!!.keyMatrix else null
    }

    /** Autocorrect setting, except Vietnamese (1.7.0: composed words are never auto-replaced). */
    private fun autocorrectOn() = preferences.autocorrectEnabled && !fieldNoFixes && fieldKind != KeyboardLayoutFactory.FIELD_URL && currentLanguage != LanguageLayout.VIETNAMESE

    /** The last space typed came straight after a word (so a second one makes a period). */
    private var spaceFollowedWord = false

    /** The space before the cursor was typed by the keyboard, after a tapped suggestion or a swipe. */
    private var autoSpaced = false

    private fun noteSpace(afterWord: Boolean) {
        spaceFollowedWord = afterWord
        lastKeyWasSpace = true
        lastSpacePressTime = android.os.SystemClock.uptimeMillis()
        // Counted from when this space is really done: a slow app must not eat into the double tap.
        mainHandler.post { if (lastKeyWasSpace && lastSpacePressTime != 0L) lastSpacePressTime = android.os.SystemClock.uptimeMillis() }
    }

    /** Two spaces after this character make a period: letters with their vowel signs, digits, a closing mark, an emoji. */
    private fun endsSentence(c: Char): Boolean = c.isLetterOrDigit() || c in "'\"’”)]}%" || c.isSurrogate() || when (Character.getType(c)) {
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.OTHER_SYMBOL.toInt() -> true
        else -> false
    }

    private fun isStandaloneWord(textBefore: String, typed: String): Boolean {
        if (typed.isEmpty() || !textBefore.endsWith(typed)) return false
        val prefix = textBefore.dropLast(typed.length).takeLastWhile { !it.isWhitespace() }
        return prefix.none { it.isLetterOrDigit() || it in "@#/_=:" }
    }

    private fun learnTypedWord(textBefore: String, previousWords: List<String> = extractPreviousWords(textBefore)) {
        val typed = wordBuffer.toString()
        if (dictionaryEngine.incognito || !isStandaloneWord(textBefore, typed)) {
            editingFrom = null
            return
        }
        if (currentLanguage.spaceless) { learnThai(typed, previousWords); return }
        learnFromEdit(typed)
        dictionaryEngine.onWordCommitted(typed, previousWords = previousWords)
    }

    /** Thai: the words in [run] and what follows what; letters that make no word are not learned. */
    private fun learnThai(run: String, previousWords: List<String>) {
        editingFrom = null
        if (dictionaryEngine.incognito) return
        val before = ArrayList(previousWords)
        for (w in dictionaryEngine.thaiWords(run)) {
            if (dictionaryEngine.isThaiWord(w)) dictionaryEngine.onWordCommitted(w, previousWords = before.takeLast(4))
            before += w
        }
    }

    /**
     * The word just after the cursor when fixing a word in the middle of a sentence ("I [wnat] to"),
     * or null. Only read when the autocorrect score uses it.
     */
    private fun wordAfterCursor(ic: android.view.inputmethod.InputConnection): String? {
        if (dictionaryEngine.autocorrectTuning.nextWeight <= 0.0) return null
        val after = ic.getTextAfterCursor(40, 0)?.toString() ?: return null
        if (after.isEmpty() || !after[0].isWhitespace()) return null
        return after.trimStart().takeWhile { it.inWord() }.takeIf { it.isNotEmpty() }
    }

    /** A word just brought back by backspace (see onDelete); learned once the user types on. */
    private var keptAfterUndo: String? = null
    private var newlyIgnored = false

    /** The last Text Replacement, for one backspace right after it. */
    private class Expanded(val typed: String, val phrase: String, val separator: String, val at: Long = System.currentTimeMillis())
    private var expanded: Expanded? = null
    /** A shortcut brought back by that backspace: it stays as typed this once. */
    private var keptShortcut: String? = null

    /** Text Replacement: the shortcut before the cursor, with symbols and digits too ("#ad", ";aws"). */
    private fun shortcutBeforeCursor(next: String = ""): org.iosclone.keyboard.dictionary.TextReplacementManager.Match? {
        val manager = dictionaryEngine.textReplacementManager
        if (fieldPassword || fieldAsTyped || composerLanguage() || wordBuffer.isEmpty() && !manager.hasSymbolShortcuts) return null
        val before = try { currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() } catch (_: Exception) { null } ?: return null
        val m = manager.matchAtEnd(before, next) ?: return null
        // Plain words stay as typed in fields that keep every word as typed.
        return m.takeIf { !privateInput || !m.typed.all { c -> c.inWord() } }
    }

    private fun expandShortcut(separator: String): Boolean {
        val kept = keptShortcut; keptShortcut = null
        val m = shortcutBeforeCursor(separator) ?: return false
        if (m.typed == kept || m.typed == keptAfterUndo) return false
        replaceShortcut(m, separator)
        return true
    }

    private fun replaceShortcut(m: org.iosclone.keyboard.dictionary.TextReplacementManager.Match, separator: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        ic.deleteSurroundingText(m.typed.length, 0)
        ic.commitText(m.phrase + separator, 1)
        ic.endBatchEdit()
        expanded = Expanded(m.typed, m.phrase, separator)
        editingFrom = null
        wordBuffer.clear(); currentWordTouches.clear()
        updateNextWordPredictions()
        refreshAutoCapitalization()
    }

    /** Backspace right after a Text Replacement brings back what was typed (iOS). */
    private fun undoShortcut(): Boolean {
        val e = expanded ?: return false
        expanded = null
        val ic = currentInputConnection ?: return false
        val all = e.phrase + e.separator
        if (System.currentTimeMillis() - e.at > 5000 || ic.getTextBeforeCursor(all.length, 0)?.toString() != all) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(all.length, 0)
        ic.commitText(e.typed, 1)
        ic.endBatchEdit()
        keptShortcut = e.typed
        wordBuffer.clear(); currentWordTouches.clear()
        wordBuffer.append(e.typed.takeLastWhile { it.inWord() })
        if (wordBuffer.length == e.typed.length) { keptAfterUndo = e.typed; newlyIgnored = false }
        updateSuggestions()
        return true
    }

    /** The phrase of a shortcut with symbols shows in the bar as soon as it is typed. */
    private fun showShortcut(): Boolean {
        if (!dictionaryEngine.textReplacementManager.hasSymbolShortcuts || !preferences.predictiveTextEnabled) return false
        val m = shortcutBeforeCursor()?.takeIf { m -> m.typed != keptShortcut && !m.typed.all { it.inWord() } } ?: return false
        suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
            centerCandidate = m.phrase, leftCandidate = m.typed, rightCandidate = "", isExactMatch = false,
            rawTypedWord = m.typed, isAutocorrectCandidate = true, shortcutReplacement = m.phrase))
        return true
    }

    private fun autocorrectPendingWord(separator: String): Boolean {
        val ic = currentInputConnection ?: return false
        if (privateInput || !autocorrectOn() || wordBuffer.isEmpty()) return false
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        val typed = wordBuffer.toString()
        keptAfterUndo?.let { w -> keptAfterUndo = null; if (w == typed) {
            // Where nothing is learned, the word is only left alone this once.
            if (!dictionaryEngine.incognito) { dictionaryEngine.undoManager.ignoreWordPermanently(w); dictionaryEngine.learnWordNow(w) }
            return false } }
        if (!isStandaloneWord(textBefore, typed)) return false
        if (currentLanguage.spaceless) {
            val fixed = dictionaryEngine.thaiFix(typed, wordKeyMatrix()) ?: return false
            ic.beginBatchEdit()
            ic.deleteSurroundingText(typed.length, 0)
            ic.commitText(fixed + separator, 1)
            ic.endBatchEdit()
            dictionaryEngine.undoManager.recordReplacement(typed, fixed, separator)
            editingFrom = null
            wordBuffer.clear(); currentWordTouches.clear()
            updateNextWordPredictions()
            return true
        }
        val result = dictionaryEngine.getSuggestions(
            rawInput = typed,
            previousWords = previousWords,
            autocorrectEnabled = true,
            touchPoints = currentWordTouches.takeIf { it.size == wordBuffer.length },
            keyMatrix = wordKeyMatrix(),
            nextWord = wordAfterCursor(ic)
        )
        if (!result.isAutocorrectCandidate || result.centerCandidate.isEmpty() || result.centerCandidate == typed) return false
        // A corrected word at the start of a sentence gets its capital like the layout would give it.
        val replacement = if (isAtSentenceStart(textBefore.dropLast(typed.length)) && autoCapEligibleField)
            currentLanguage.capital(result.centerCandidate)
        else result.centerCandidate
        // Two-word places: "new york" → "New York", "san francisco" → "San Francisco".
        val prevWord = previousWords.lastOrNull()
        val before = textBefore.dropLast(typed.length)
        val fixPrev = replacement.first().isUpperCase() && dictionaryEngine.properForm(typed) != null &&
            prevWord != null && prevWord.lowercase() in PLACE_PREFIXES && prevWord == prevWord.lowercase() && before.endsWith("$prevWord ")
        ic.beginBatchEdit()
        if (fixPrev) {
            ic.deleteSurroundingText(typed.length + prevWord!!.length + 1, 0)
            ic.commitText(prevWord.replaceFirstChar { it.uppercaseChar() } + " " + replacement + separator, 1)
        } else {
            ic.deleteSurroundingText(typed.length, 0)
            ic.commitText(replacement + separator, 1)
        }
        ic.endBatchEdit()
        applyContextFix()
        dictionaryEngine.undoManager.recordReplacement(typed, replacement, separator)
        // A guess is not a correction taught by the user.
        if (currentLanguage != LanguageLayout.PORTUGUESE) dictionaryEngine.onWordCommitted(replacement, previousWords = previousWords)
        editingFrom = null
        wordBuffer.clear()
        currentWordTouches.clear()
        updateNextWordPredictions()
        refreshAutoCapitalization()
        return true
    }

    /** Holding a word in the bar: add it, forget it, or never suggest it again. Null when there is nothing to offer. */
    private fun openWordMenu(candidate: String, slot: RectF): IOSContextMenu? {
        val strip = suggestionStripView ?: return null
        val word = candidate.trim()
        val menu = IOSContextMenu(this, currentTheme)
        if (word.contains('@') && word in emailMemory.known()) {
            menu.item(tr("Forget “{0}”").replace("{0}", word)) { emailMemory.remove(word); refreshBar() }
        } else {
            if (word.length !in 2..32 || !word.all { it.inWord() }) return null
            if (currentLanguage == LanguageLayout.CHINESE_PINYIN || currentLanguage == LanguageLayout.JAPANESE) return null
            val known = dictionaryEngine.isKnownWord(word)
            if (!known) menu.item(tr("Add “{0}”").replace("{0}", word)) { dictionaryEngine.learnWordNow(word, asked = true); refreshBar() }
            else {
                if (dictionaryEngine.isLearned(word)) menu.item(tr("Forget “{0}”").replace("{0}", word)) { dictionaryEngine.forgetWord(word); refreshBar() }
                menu.item(tr("Don’t Suggest “{0}”").replace("{0}", word)) { dictionaryEngine.blockWord(word); refreshBar() }
            }
        }
        openMenu?.dismiss()
        openMenu = menu
        menu.show(strip, slot.left, slot.bottom, widthDp = 270, below = true)
        return menu.takeIf { it.isShowing }
    }

    /** The bar once more, after a word was added, forgotten or blocked. */
    private fun refreshBar() {
        if (isComposing()) return
        if (wordBuffer.isEmpty()) updateNextWordPredictions() else updateSuggestions()
    }

    private fun commitCandidate(candidate: String) {
        val ic = currentInputConnection ?: return
        if (dictionaryEngine.textReplacementManager.hasSymbolShortcuts) shortcutBeforeCursor()?.let { m ->
            if (candidate == m.phrase) { replaceShortcut(m, " "); return }
            // The shortcut itself tapped: it stays as typed.
            if (candidate == m.typed && !m.typed.all { it.inWord() }) {
                ic.commitText(" ", 1); wordBuffer.clear(); currentWordTouches.clear(); updateNextWordPredictions(); return
            }
        }
        if (commitEmailCandidate(candidate)) return
        if (composeSelect(candidate)) return
        // An emoji picked from the prediction bar counts as used too.
        if (candidate.isNotEmpty() && candidate.codePoints().allMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() || it == 0xFE0F || it == 0x200D || Character.getType(it) == Character.NON_SPACING_MARK.toInt() || it in 0x1F3FB..0x1F3FF })
            if (!isIncognito()) preferences.recordEmojiUse(candidate)
        cursorWordFix?.let { (before, after) ->
            // Replace the word the cursor is in.
            cursorWordFix = null
            ic.beginBatchEdit()
            ic.deleteSurroundingText(before, after)
            ic.commitText(candidate, 1)
            ic.endBatchEdit()
            dictionaryEngine.onWordCommitted(candidate)
            updateNextWordPredictions()
            return
        }
        if (currentLanguage.spaceless) {
            // No space: the pick takes the place of the end of what is typed, and typing goes on.
            val text = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
            val replaces = if (wordBuffer.isEmpty()) 0
                else dictionaryEngine.thaiPicks(wordBuffer.toString(), extractPreviousWords(text)).firstOrNull { it.text == candidate }?.replaces
                    ?: (minOf(candidate.length, wordBuffer.length) downTo 1).firstOrNull { candidate.startsWith(wordBuffer.substring(wordBuffer.length - it)) } ?: 0
            ic.beginBatchEdit()
            if (replaces > 0) ic.deleteSurroundingText(replaces, 0)
            ic.commitText(candidate, 1)
            ic.endBatchEdit()
            wordBuffer.setLength(wordBuffer.length - replaces); wordBuffer.append(candidate)
            currentWordTouches.clear()
            updateSuggestions()
            return
        }
        val glided = lastGlideWord
        lastGlideWord = null
        if (glided != null && wordBuffer.isEmpty() &&
            ic.getTextBeforeCursor(glided.length, 0)?.toString() == glided
        ) {
            // Swap the swiped word for the alternative the user picked.
            if (candidate == glided.trim()) { updateNextWordPredictions(); return }
            ic.deleteSurroundingText(glided.length, 0)
            ic.commitText("$candidate ", 1)
            autoSpaced = true; lastKeyWasSpace = false
            updateNextWordPredictions()
            return
        }
        // Tapping exactly what you typed (the quoted word in the bar) means "it's a word".
        if (wordBuffer.isNotEmpty() && candidate == wordBuffer.toString()) dictionaryEngine.learnWordNow(candidate)
        // Picking a fix for a non-word: remember it, so that typo is fixed by itself next time.
        else if (editingFrom == null && wordBuffer.isNotEmpty() && !dictionaryEngine.isKnownWord(wordBuffer.toString()) && candidate.all { it.inWord() })
            dictionaryEngine.learnFix(wordBuffer.toString(), candidate)
        learnFromEdit(candidate)
        if (wordBuffer.isNotEmpty()) {
            ic.deleteSurroundingText(wordBuffer.length, 0)
        }
        ic.commitText(candidate + " ", 1)
        autoSpaced = true; lastKeyWasSpace = false
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        dictionaryEngine.onWordCommitted(candidate, previousWords = previousWords.dropLast(1), picked = true)
        wordBuffer.clear()
        currentWordTouches.clear()
        updateNextWordPredictions()
    }

    private fun updateSuggestions() {
        tapContext = null
        if (showShortcut() || showEmailSuggestions()) return
        if (privateInput || !preferences.predictiveTextEnabled || wordBuffer.isEmpty()) {
            updateNextWordPredictions()
            return
        }
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        val previousWords = extractPreviousWords(textBefore)
        if (!currentLanguage.spaceless) tapContext = previousWords
        val keyMatrix = wordKeyMatrix()
        val result = dictionaryEngine.getSuggestions(
            rawInput = wordBuffer.toString(),
            previousWords = previousWords,
            autocorrectEnabled = autocorrectOn(),
            touchPoints = currentWordTouches.takeIf { it.size == wordBuffer.length },
            keyMatrix = keyMatrix,
            nextWord = wordAfterCursor(ic)
        )
        // A word that starts a known address offers it in the right slot (never autocorrected into it).
        val token = emailToken()
        val address = if (token.contains('@') || (token.length >= 3 && token.all { it.isLetterOrDigit() || it in "._%+-" }))
            emailMemory.matches(token, 1).firstOrNull() else null
        suggestionStripView?.setSuggestions(if (address != null) result.copy(rightCandidate = address, suggestedEmoji = null) else result)
    }

    // ---------------------------------------------------------------- learned email addresses

    private val emailMemory by lazy { org.iosclone.keyboard.dictionary.EmailMemory(this) }

    /** Never learned in incognito, private fields or password fields. */
    private fun mayLearnEmail() = !isIncognito() && !fieldNoLearning && !fieldPassword

    /** At the end of a word: an address right before the cursor is remembered. */
    private fun learnEmailBeforeCursor() {
        if (!mayLearnEmail()) return
        val before = try { currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() } catch (_: Exception) { null } ?: return
        org.iosclone.keyboard.dictionary.EmailMemory.addressAtEnd(before)?.let { emailMemory.record(it) }
    }

    /** What is typed since the last space (the start of an address). */
    private fun emailToken(): String {
        val before = try { currentInputConnection?.getTextBeforeCursor(80, 0)?.toString() } catch (_: Exception) { null } ?: return ""
        return before.takeLastWhile { !it.isWhitespace() && it !in "<([,;:\"'" }
    }

    /** Email fields: the bar offers up to three known addresses (empty field or the start of one). */
    private fun showEmailSuggestions(): Boolean {
        if (fieldKind != KeyboardLayoutFactory.FIELD_EMAIL || !preferences.predictiveTextEnabled) return false
        val token = emailToken()
        val picks = if (token.isEmpty()) emailMemory.known().take(3) else emailMemory.matches(token, 3)
        if (picks.isEmpty()) return false
        suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
            centerCandidate = picks[0], leftCandidate = picks.getOrElse(1) { "" }, rightCandidate = picks.getOrElse(2) { "" },
            isExactMatch = false, rawTypedWord = ""))
        return true
    }

    /** A learned address tapped in the bar: it replaces what was typed of it. */
    private fun commitEmailCandidate(candidate: String): Boolean {
        if (!candidate.contains('@') || candidate !in emailMemory.known()) return false
        val ic = currentInputConnection ?: return false
        if (isComposing()) resetComposition(commit = true)
        val token = emailToken()
        ic.beginBatchEdit()
        ic.finishComposingText()
        if (token.isNotEmpty() && candidate.startsWith(token, ignoreCase = true)) ic.deleteSurroundingText(token.length, 0)
        ic.commitText(candidate + if (fieldKind == KeyboardLayoutFactory.FIELD_EMAIL) "" else " ", 1)
        ic.endBatchEdit()
        wordBuffer.clear(); currentWordTouches.clear()
        if (mayLearnEmail()) emailMemory.record(candidate)
        suggestionStripView?.clearSuggestions()
        return true
    }

    fun emailMemoryForTest() = emailMemory

    /** The words before the one being typed, as of the last key; null = no predictions here. */
    private var tapContext: List<String>? = null

    override fun nextLetterChances(): Map<Char, Double>? {
        if (composerLanguage() || emojiSearchActive || gifSearchActive || clipInputActive || translateActive || wtDescribeActive) return null
        return dictionaryEngine.nextCharProbabilities(wordBuffer.toString(), tapContext ?: return null)
    }

    private fun updateNextWordPredictions() {
        tapContext = null
        if (showShortcut() || showEmailSuggestions()) return
        if (privateInput || !preferences.predictiveTextEnabled) {
            suggestionStripView?.clearSuggestions()
            return
        }
        val ic = currentInputConnection ?: return
        val textBefore = ic.getTextBeforeCursor(100, 0)?.toString() ?: ""
        // Mid-word (cursor right after letters) there is nothing to predict yet.
        if (textBefore.isNotEmpty() && (textBefore.last().isLetterOrDigit())) {
            suggestionStripView?.clearSuggestions()
            return
        }
        val previousWords = extractPreviousWords(textBefore)
        tapContext = previousWords
        val nextResult = dictionaryEngine.getSuggestions(
            rawInput = "",
            previousWords = previousWords,
            autocorrectEnabled = autocorrectOn()
        )
        suggestionStripView?.setSuggestions(nextResult)
    }

    /**
     * Context words for prediction: the words of the current sentence before the cursor,
     * without the word being typed (that one is what we are predicting). Works for
     * accented letters (é, ñ, ü …) too.
     */
    private fun extractPreviousWords(text: String): List<String> {
        var t = text
        val typing = wordBuffer.toString()
        if (typing.isNotEmpty() && t.endsWith(typing)) t = t.dropLast(typing.length)
        // Don't reuse fragments of links, handles or addresses as learned context.
        val boundary = t.indexOfLast { it in "@/=:#" }
        if (boundary >= 0) {
            val after = t.indexOf(' ', boundary)
            if (after < 0) return emptyList()
            t = t.substring(after + 1)
        }
        val sentenceStart = t.indexOfLast { it == '\n' || isSentenceEnd(it) }
        if (sentenceStart >= 0) t = t.substring(sentenceStart + 1)
        val words = t.split(WORD_SPLIT).filter { it.isNotBlank() }
        return (if (currentLanguage.spaceless) words.takeLast(4).flatMap { dictionaryEngine.thaiWords(it) } else words).takeLast(4)
    }

    companion object {
        /** Private IME option of this app's fields for shortcuts and codes: nothing is corrected or expanded there. */
        const val AS_TYPED = "org.iosclone.keyboard.asTyped"
        private const val GESTURE_HANDLE_DP = 24
        private val HIDDEN_BY_US = Any()
        const val GIF_KEEP_MS = 10 * 60 * 1000L
        /** Punctuation that takes the place of a space typed just before it ("word ." → "word."). */
        const val SPACE_HUGGING_PUNCT = ".,!?؟،"

        /** Gesture navigation (swipe bar) rather than the three navigation buttons. */
        @JvmStatic var gestureNavigationForTest: Boolean? = null

        fun usesGestureNavigation(context: Context): Boolean {
            gestureNavigationForTest?.let { return it }
            return try {
                android.provider.Settings.Secure.getInt(context.contentResolver, "navigation_mode", -1) == 2 ||
                    // Xiaomi / HyperOS full-screen gestures
                    android.provider.Settings.Global.getInt(context.contentResolver, "force_fsg_nav_bar", 0) == 1
            } catch (_: Exception) { false }
        }

        /** The keyboard while it runs (Settings shows its blur status). */
        @Volatile var running: java.lang.ref.WeakReference<IOSInputMethodService>? = null
            private set

        private val JA_PARTICLES = setOf("は", "を", "が", "に", "で", "と", "も", "の", "へ", "や", "か", "ね", "よ", "から", "まで", "より", "けど", "です", "ます")
        private val PLACE_PREFIXES = setOf("new", "san", "los", "las", "el", "hong", "saint", "st", "north", "south", "east", "west",
            "united", "sri", "costa", "puerto", "rio", "buenos", "abu", "kuala", "cape", "great", "santa", "le", "la", "de")

        /** The window may exceed the keyboard by the navigation bar, not by a screenful. */
        /** Lowest panel opacity with blur on (in case the phone doesn't really blur). */
        const val MIN_BLUR_ALPHA = 0x9E
        private const val MIN_DARK_ALPHA = 0xA8

        /** Panel opacity without blur (see [frostedAlpha]). */
        fun frostedAlpha(transparency: Float): Int {
            // Never so clear that sharp text behind reads through (that looks broken, not
            // like glass): 0% → opaque, default 45% → ~87%, 100% → ~58%.
            val t = transparency.coerceIn(0f, 1f)
            return (255 * (1f - 0.42f * t * kotlin.math.sqrt(t))).toInt().coerceIn(0x94, 0xFF)
        }

        /** The panel's colour with Liquid Glass on. */
        fun glassFill(theme: org.iosclone.keyboard.theme.ThemeColors, transparency: Float, blurred: Boolean): Int {
            val bg = theme.keyboardBackground
            val frosted = frostedAlpha(transparency)
            val alpha = when {
                // White text behind dark glass stands out more than dark text behind light glass.
                !blurred && theme.isDark -> 0xFF - (0xFF - frosted) / 2
                !blurred -> frosted
                // Dark glass over a white app: letting much of it through turned the keyboard pale
                // grey and the keys disappeared in it. iOS keeps it dark; so does this.
                theme.isDark -> maxOf(android.graphics.Color.alpha(bg), frosted - 0x10, MIN_DARK_ALPHA)
                // Even with blur "on", some phones (HyperOS) accept the blur and then don't draw
                // it; never so clear that sharp text behind reads through the keys. (Still a
                // little clearer than the frosted look, so the Transparency slider keeps working.)
                else -> maxOf(android.graphics.Color.alpha(bg), minOf(MIN_BLUR_ALPHA, frosted - 0x10))
            }
            return org.iosclone.keyboard.theme.ColorMath.withAlpha(bg, alpha)
        }

        fun blurFitsWindow(windowHeight: Int, keyboardHeight: Int, density: Float): Boolean =
            windowHeight - keyboardHeight <= (72 * density).toInt()
        private val WORD_SPLIT = Regex("[^\\p{L}\\p{M}\\u200D'0-9]+")
    }

    // ---------------------------------------------------------------- helpers

    /** Text of the sentence being typed (for inline translation). */
    // ---------------------------------------------------------------- Korean / Japanese / Chinese input

    private val hangul = org.iosclone.keyboard.ime.HangulComposer()
    /** Japanese: romaji (and leftover kana) being typed; Chinese: pinyin letters. */
    private val reading = StringBuilder()
    private var cjkCandidates: List<org.iosclone.keyboard.ime.SentenceConverter.Candidate> = emptyList()
    @Volatile private var jaDict: org.iosclone.keyboard.ime.SentenceConverter? = null
    @Volatile private var zhDict: org.iosclone.keyboard.ime.SentenceConverter? = null
    /** The word tables of 1.6 / 1.7.0, until the sentence ones are on the phone. */
    @Volatile private var oldDict: org.iosclone.keyboard.ime.CjkConverter? = null
    private val cjkLoading = java.util.concurrent.atomic.AtomicBoolean()
    private val cjkPool by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "converter").apply { isDaemon = true } } }
    /** What the pieces picked so far for one reading were, to remember them as one. */
    private val pickedReading = StringBuilder()
    private val pickedText = StringBuilder()
    private var candidateBar: org.iosclone.keyboard.view.CandidatesView? = null
    private var candidatePage: org.iosclone.keyboard.view.CandidatesView? = null

    private fun japaneseOrChinese() = currentLanguage == LanguageLayout.JAPANESE || currentLanguage == LanguageLayout.CHINESE_PINYIN

    private fun composerLanguage() = currentLanguage == LanguageLayout.KOREAN ||
        (japaneseOrChinese() && !fieldPassword && fieldKind != KeyboardLayoutFactory.FIELD_EMAIL) ||
        (currentLanguage == LanguageLayout.VIETNAMESE && vietEngineOn())

    fun isComposing() = !hangul.isEmpty || reading.isNotEmpty() || vietRaw.isNotEmpty()

    // ---------------------------------------------------------------- Vietnamese (Telex / VNI)

    /** Raw keys of the Vietnamese word being typed ("vieetj"). */
    private val vietRaw = StringBuilder()
    /** Password field: Telex / VNI is off there (plain letters). */
    private var fieldPassword = false

    private fun vietMethod() = if (preferences.viMethod == "vni") org.iosclone.keyboard.ime.VietnameseInput.Method.VNI else org.iosclone.keyboard.ime.VietnameseInput.Method.TELEX
    private fun vietStyle() = if (preferences.viToneStyle == "classic") org.iosclone.keyboard.ime.VietnameseInput.ToneStyle.CLASSIC else org.iosclone.keyboard.ime.VietnameseInput.ToneStyle.MODERN

    /**
     * Telex / VNI types plain letters in email and password fields. Address bars are search boxes
     * too, so it works there, except inside an address ([inAddress]).
     */
    private fun vietEngineOn() = (fieldKind == KeyboardLayoutFactory.FIELD_TEXT || fieldKind == KeyboardLayoutFactory.FIELD_URL) && !fieldPassword

    /** The cursor is in something that looks like an address ("vnexpress.net/the"). */
    private fun inAddress(before: String) = fieldKind == KeyboardLayoutFactory.FIELD_URL &&
        (before.takeLastWhile { !it.isWhitespace() }.any { it in "./:@?=&#%" })

    /** Right after a number, "_" or an email's "@" letters stay plain; "@Tú" is a name being tagged. */
    private fun vietPlainAfter(before: String): Boolean = when (before.lastOrNull()) {
        null -> false
        '@' -> before.dropLast(1).lastOrNull()?.let { it.isLetterOrDigit() || it in "._%+-" } == true
        '_' -> true
        else -> before.last().isDigit()
    }

    /** Tests: the raw keys of the word being composed. */
    fun vietRawForTest(): String = vietRaw.toString()

    private fun vietComposed(partial: Boolean) =
        org.iosclone.keyboard.ime.VietnameseInput.compose(vietRaw.toString(), vietMethod(), vietStyle(), partial) {
            if (partial) VietnameseWords.startsEnglish(it.lowercase()) else VietnameseWords.isEnglish(this, it.lowercase())
        }

    /**
     * The word being put together, underlined or not (Settings). Android underlines plain text by
     * itself; text that already has a mark of its own (here a see-through one) is left as it is.
     */
    private fun composingLook(s: CharSequence): CharSequence =
        if (s.isEmpty() || preferences.underlineComposing) s
        else android.text.SpannableString(s).apply {
            setSpan(android.text.style.BackgroundColorSpan(0), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or android.text.Spanned.SPAN_COMPOSING)
        }

    private fun showVietnamese() {
        val ic = currentInputConnection ?: return
        val word = vietComposed(partial = true)
        ic.beginBatchEdit()
        ic.setComposingText(composingLook(word), 1)
        ic.endBatchEdit()
        if (!preferences.predictiveTextEnabled) { suggestionStripView?.clearSuggestions(); return }
        // Raw keys on the left (in quotes), the Vietnamese word in the middle, a completion on the right.
        val raw = vietRaw.toString()
        val completion = try {
            dictionaryEngine.getSuggestions(word, emptyList(), autocorrectEnabled = false)
                .let { r -> listOf(r.centerCandidate, r.rightCandidate, r.leftCandidate) }
                .firstOrNull { it.isNotEmpty() && !it.equals(word, true) && !it.equals(raw, true) && it.startsWith(word, ignoreCase = true) } ?: ""
        } catch (_: Exception) { "" }
        suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
            centerCandidate = word, leftCandidate = if (raw != word) raw else "",
            rightCandidate = vietOffer(raw, word) ?: completion,
            isExactMatch = true, rawTypedWord = raw))
    }

    /** Fixes in Vietnamese go by the same switches as elsewhere ([autocorrectOn] leaves its composed words out). */
    private fun vietFixesOn() = preferences.autocorrectEnabled && !fieldNoFixes && !privateInput && fieldKind != KeyboardLayoutFactory.FIELD_URL

    private fun vietFixes(raw: String, shown: String): Pair<List<String>, Boolean> {
        val none = emptyList<String>() to false
        if (VietnameseWords.isEnglish(this, raw.lowercase()) || shown.any { !it.isLetter() } && vietMethod() != org.iosclone.keyboard.ime.VietnameseInput.Method.VNI) return none
        val before = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString() ?: return none
        val at = before.removeSuffix(shown)
        // A name in the middle of a sentence, a handle, part of a link: left alone.
        if (at.length == before.length || at.lastOrNull()?.let { !it.isWhitespace() && it !in "(\"“'" } == true) return none
        val start = isAtSentenceStart(at)
        if (shown.drop(1).any { it.isUpperCase() } || shown[0].isUpperCase() && !start) return none
        val (words, sure) = dictionaryEngine.vietnameseFixes(raw, shown, vietMethod(), vietStyle(), extractPreviousWords(at), wordKeyMatrix())
        return (if (shown[0].isUpperCase()) words.map { currentLanguage.capital(it) } else words) to sure
    }

    /** The bar's right slot: the word with its marks ("khong" → "không"), or what a slip was meant to be. */
    private fun vietOffer(raw: String, shown: String): String? {
        dictionaryEngine.vietnameseWithMarks(shown)?.let { return if (shown[0].isUpperCase()) currentLanguage.capital(it) else it }
        return if (vietFixesOn() && shown.length > 2 && !org.iosclone.keyboard.ime.VietnameseInput.isValidPrefix(shown)) vietFixes(raw, shown).first.firstOrNull() else null
    }

    /** English words stay as typed (Settings): "pass" stays "pass", not Telex's "pas". */
    private fun vietKeepsRaw(raw: String, viet: String): Boolean {
        if (raw == viet || !preferences.viEnglishPassthrough) return false
        if (!VietnameseWords.isEnglish(this, raw.lowercase())) return false
        val rank = dictionaryEngine.wordRank(viet)
        return rank !in 0 until 8_000
    }

    /** Ends the Vietnamese word: commits it (or the raw keys, for English words) or drops it. */
    private fun finishVietnamese(commit: Boolean, separator: String? = null, asTyped: Boolean = false) {
        if (vietRaw.isEmpty()) return
        val ic = currentInputConnection
        val raw = vietRaw.toString()
        val viet = vietComposed(partial = false)
        val kept = if (asTyped || vietKeepsRaw(raw, viet)) raw else viet
        // 1.7.1: a slip that makes no Vietnamese word is fixed at the end of the word (backspace undoes it).
        val out = if (commit && separator != null && kept == viet && kept == vietComposed(partial = true) && vietFixesOn())
            vietFixes(raw, kept).let { (w, sure) -> if (sure) w[0] else kept } else kept
        vietRaw.setLength(0)
        if (commit) {
            ic?.commitText(out, 1)
            if (out != kept) dictionaryEngine.undoManager.recordReplacement(kept, out, separator!!)
            else if (!fieldNoLearning && !isIncognito()) dictionaryEngine.onWordCommitted(out)
        } else ic?.setComposingText("", 1)
        ic?.finishComposingText()
    }

    /**
     * The cursor is right after a word ("chào" after a backspace, or a tap): take it up again, so
     * a tone or a mark can still be added. False when it isn't one Telex / VNI could have typed.
     */
    private fun vietTakeUp(ic: android.view.inputmethod.InputConnection, before: String): Boolean {
        val word = before.takeLastWhile { it.isLetter() }
        if (word.length > 12 || vietPlainAfter(before.dropLast(word.length))) return false
        if (!ic.getSelectedText(0).isNullOrEmpty() || ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetter() == true) return false
        val raw = vietRawOf(word) ?: return false
        ic.finishComposingText() // a leftover from before a restart would be skipped by the delete
        ic.deleteSurroundingText(word.length, 0)
        vietRaw.append(raw)
        return true
    }

    private fun vietRawOf(word: String): String? =
        org.iosclone.keyboard.ime.VietnameseInput.rawFor(word, vietMethod(), vietStyle()) { VietnameseWords.startsEnglish(it.lowercase()) }

    private fun vietBackspace(raw: String): String? =
        org.iosclone.keyboard.ime.VietnameseInput.backspace(raw, vietMethod(), vietStyle()) { VietnameseWords.startsEnglish(it.lowercase()) }

    // ---------------------------------------------------------------- typing in the keyboard's own boxes

    /** One of the keyboard's own text boxes (Translate, searches, a clip's name, Describe your change). */
    private class OwnBox(val text: () -> String, val append: (String) -> Unit, val delete: () -> Unit)

    private fun ownBox(): OwnBox? = when {
        wtDescribeActive -> writingToolsView?.let { v -> OwnBox({ v.instruction }, v::appendInstruction, v::deleteInstructionChar) }
        emojiSearchActive -> emojiPickerView?.let { v -> OwnBox({ v.searchQuery }, v::appendSearch, v::deleteSearchChar) }
        gifSearchActive -> gifPanelView?.let { v -> OwnBox({ v.query }, v::appendSearch, v::deleteSearchChar) }
        clipInputActive -> clipboardDrawerView?.let { v -> OwnBox({ v.typedInput() }, v::appendInput, v::deleteInputChar) }
        translateActive -> translatePanel?.let { v -> OwnBox({ v.sourceText }, v::append) { v.deleteChar() } }
        else -> null
    }

    /** The word (Vietnamese) or syllable (Korean) being composed in such a box, as shown there. */
    private val boxRaw = StringBuilder()
    private val boxHangul = org.iosclone.keyboard.ime.HangulComposer()
    private var boxShown = ""

    private fun boxForget() { boxRaw.setLength(0); boxHangul.flush(); boxShown = "" }

    private fun OwnBox.show(new: String) {
        val same = new.commonPrefixWith(boxShown).length
        repeat(boxShown.length - same) { delete() }
        if (same < new.length) append(new.substring(same))
        boxShown = new
    }

    /** Types [t] in the box: Vietnamese and Korean are composed there like in an app. */
    private fun OwnBox.type(t: String) {
        if (boxShown.isNotEmpty() && !text().endsWith(boxShown)) boxForget()
        val c = t.singleOrNull()
        if (c != null && currentLanguage == LanguageLayout.VIETNAMESE) {
            val V = org.iosclone.keyboard.ime.VietnameseInput
            if (V.isComposingKey(c, vietMethod(), boxRaw.isNotEmpty())) {
                val word = text().takeLastWhile { it.isLetter() }
                if (boxRaw.isEmpty() && word.isNotEmpty()) {
                    val raw = vietRawOf(word)
                    if (raw == null) { append(t); return }
                    boxRaw.append(raw); boxShown = word
                }
                boxRaw.append(c)
                show(V.compose(boxRaw.toString(), vietMethod(), vietStyle(), partial = true) { VietnameseWords.startsEnglish(it.lowercase()) })
                return
            }
            if (boxRaw.isNotEmpty()) {
                val raw = boxRaw.toString()
                val viet = V.compose(raw, vietMethod(), vietStyle(), partial = false) { VietnameseWords.isEnglish(this@IOSInputMethodService, it.lowercase()) }
                show(if (vietKeepsRaw(raw, viet)) raw else viet)
            }
        } else if (c != null && currentLanguage == LanguageLayout.KOREAN && boxHangul.handles(c)) {
            val done = boxHangul.input(c)
            show(done + boxHangul.composing)
            boxShown = boxHangul.composing
            return
        }
        boxForget()
        if (c != null && currentLanguage.isEthiopic) org.iosclone.keyboard.ime.Ethiopic.join(text().lastOrNull(), c)?.let { delete(); append(it.toString()); return }
        append(t)
    }

    private fun OwnBox.backspace() {
        if (boxShown.isNotEmpty() && !text().endsWith(boxShown)) boxForget()
        if (boxRaw.isNotEmpty()) {
            val left = vietBackspace(boxRaw.toString())
            delete()
            boxShown = boxShown.dropLast(1)
            boxRaw.setLength(0)
            if (left.isNullOrEmpty()) boxShown = "" else boxRaw.append(left)
        } else if (!boxHangul.isEmpty) {
            boxHangul.backspace()
            show(boxHangul.composing)
        } else delete()
    }

    /** Reads the converter of the Japanese or Chinese keyboard in the background; candidates show once it's there. */
    private fun loadConverter() {
        if (!japaneseOrChinese()) return
        val ja = currentLanguage == LanguageLayout.JAPANESE
        if ((if (ja) jaDict else zhDict) != null || !cjkLoading.compareAndSet(false, true)) return
        val packs = org.iosclone.keyboard.settings.Packs
        val path = DictionaryEngine.packsFor(currentLanguage).first()
        val old = oldConverterPack(currentLanguage)
        cjkPool.execute {
            var found = false
            try {
                org.iosclone.keyboard.ime.ConversionChoices.of(this, ja)
                val input = packs.open(this, path)
                if (input != null) {
                    val c = input.buffered().use { org.iosclone.keyboard.ime.SentenceConverter.load(it) }
                    if (ja) { jaDict = c; zhDict = null } else { zhDict = c; jaDict = null }
                    oldDict = null; found = true
                    packs.delete(this, old)
                } else if (oldDict == null) packs.open(this, old)?.use { oldDict = org.iosclone.keyboard.ime.CjkConverter.load(it); found = true }
            } catch (e: Throwable) { Log.w("IOSKeyboard", "converter", e) }
            cjkLoading.set(false)
            if (found) mainHandler.post { if (reading.isNotEmpty() && japaneseOrChinese() && isComposing()) showComposition() }
        }
    }

    private fun oldConverterPack(language: LanguageLayout) = if (language == LanguageLayout.JAPANESE) "dictionaries/ja_kana.txt" else "dictionaries/zh_pinyin.txt"

    /** Tests: the converter of the current language has loaded. */
    fun converterReadyForTest() = (if (currentLanguage == LanguageLayout.JAPANESE) jaDict else zhDict) != null

    private fun convert(key: String): List<org.iosclone.keyboard.ime.SentenceConverter.Candidate> {
        val ja = currentLanguage == LanguageLayout.JAPANESE
        val now = if (ja) jaDict else zhDict
        if (now == null) {
            loadConverter()
            return oldDict?.candidates(key).orEmpty().map { org.iosclone.keyboard.ime.SentenceConverter.Candidate(it.text, it.consumes) }
        }
        return now.candidates(key, org.iosclone.keyboard.ime.ConversionChoices.of(this, ja))
    }

    /** What the user sees in the text field for the Japanese / Chinese reading. */
    private fun readingDisplay(): String =
        if (currentLanguage == LanguageLayout.JAPANESE) org.iosclone.keyboard.ime.KanaConverter.toHiragana(reading.toString()) else reading.toString()

    private fun showComposition() {
        val ic = currentInputConnection ?: return
        if (currentLanguage == LanguageLayout.KOREAN) { ic.setComposingText(composingLook(hangul.composing), 1); return }
        ic.setComposingText(composingLook(readingDisplay()), 1)
        // Candidates: dictionary words, then the kana / katakana themselves (Japanese).
        val key = if (currentLanguage == LanguageLayout.JAPANESE) org.iosclone.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true)
            else reading.toString().lowercase()
        val words = ArrayList(convert(key))
        if (currentLanguage == LanguageLayout.JAPANESE && key.isNotEmpty()) {
            val kana = org.iosclone.keyboard.ime.SentenceConverter.Candidate(key, key.length)
            // Particles and single kana stay kana first ("は", "を", "が" …); otherwise the kana come
            // after the likeliest conversions.
            val at = if (key.length == 1 || key in JA_PARTICLES) 0 else minOf(4, words.size)
            words.add(at, kana)
            words.add(minOf(at + 1, words.size), org.iosclone.keyboard.ime.SentenceConverter.Candidate(org.iosclone.keyboard.ime.KanaConverter.toKatakana(key), key.length))
        }
        cjkCandidates = words.distinctBy { it.text }
        val c = cjkCandidates.map { it.text }
        showCandidates(c)
        suggestionStripView?.setSuggestions(org.iosclone.keyboard.dictionary.AutocorrectResult(
            centerCandidate = c.getOrNull(0) ?: "", leftCandidate = c.getOrNull(1) ?: "", rightCandidate = c.getOrNull(2) ?: "",
            isExactMatch = true, rawTypedWord = ""))
    }

    /** The bar becomes a line of candidates while there are any (iOS); the arrow opens them all over the keys. */
    private fun showCandidates(list: List<String>) {
        if (list.isEmpty()) {
            if (candidateBar?.visibility != View.VISIBLE) return
            candidateBar?.visibility = View.GONE
            suggestionStripView?.covered = false
            showAllCandidates(false)
            return
        }
        val host = predictionBarHost ?: return
        val bar = candidateBar?.takeIf { it.parent === host } ?: org.iosclone.keyboard.view.CandidatesView(this, wraps = false).also {
            it.onPicked = { i -> if (heldAccents.isNotEmpty()) pickHeldAccent(i) else cjkCandidates.getOrNull(i)?.let { c -> composeSelect(c.text) } }
            it.onExpand = { showAllCandidates(candidatePage?.visibility != View.VISIBLE) }
            host.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            candidateBar = it
        }
        bar.applyTheme(currentTheme)
        bar.show(list)
        bar.visibility = View.VISIBLE
        suggestionStripView?.covered = true
        candidatePage?.takeIf { it.visibility == View.VISIBLE }?.show(list)
    }

    private fun showAllCandidates(show: Boolean) {
        val keys = keyboardView ?: return
        candidateBar?.expanded = show
        if (!show) {
            val page = candidatePage?.takeIf { it.visibility == View.VISIBLE } ?: return
            page.visibility = View.GONE
            showKeys()
            return
        }
        val box = contentContainer ?: return
        val page = candidatePage?.takeIf { it.parent === box } ?: org.iosclone.keyboard.view.CandidatesView(this, wraps = true).also {
            it.onPicked = { i -> cjkCandidates.getOrNull(i)?.let { c -> composeSelect(c.text) } }
            box.addView(it, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, keys.height))
            candidatePage = it
        }
        setPanelHeight(page, keys.height)
        page.applyTheme(currentTheme)
        page.show(cjkCandidates.map { it.text })
        keys.visibility = View.GONE
        page.visibility = View.VISIBLE
    }

    fun candidateBarForTest() = candidateBar
    fun candidatePageForTest() = candidatePage

    /** Tests: the conversion candidates on offer. */
    fun compositionCandidatesForTest(): List<String> = cjkCandidates.map { it.text }

    private fun composeText(text: String): Boolean {
        // "voz" + "." in an address bar is an address: the letters stay as typed.
        if (vietRaw.isNotEmpty() && fieldKind == KeyboardLayoutFactory.FIELD_URL && text.firstOrNull()?.let { it in "./:@" } == true) {
            finishVietnamese(commit = true, asTyped = true); return false
        }
        if (!composerLanguage() || text.length != 1) { if (isComposing()) resetComposition(commit = true); return false }
        val c = text[0]
        val ic = currentInputConnection ?: return false
        if (currentLanguage == LanguageLayout.VIETNAMESE) {
            if (!org.iosclone.keyboard.ime.VietnameseInput.isComposingKey(c, vietMethod(), vietRaw.isNotEmpty())) {
                finishVietnamese(commit = true, separator = c.toString().takeIf { it[0] in ".,!?;:)" }); return false
            }
            ic.beginBatchEdit()
            try {
                if (vietRaw.isEmpty()) {
                    // Inside a word typed some other way ("abc123", "me@x"): plain letters.
                    val before = try { ic.getTextBeforeCursor(24, 0)?.toString() } catch (_: Exception) { null }.orEmpty()
                    val prev = before.lastOrNull()
                    if (prev != null && (vietPlainAfter(before) || inAddress(before) || prev.isLetter() && !vietTakeUp(ic, before))) return false
                }
                vietRaw.append(c)
                showVietnamese()
            } finally { ic.endBatchEdit() }
            if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
            return true
        }
        if (currentLanguage == LanguageLayout.KOREAN) {
            if (!hangul.handles(c)) { resetComposition(commit = true); return false }
            val done = hangul.input(c)
            ic.beginBatchEdit()
            if (done.isNotEmpty()) ic.commitText(done, 1)
            ic.setComposingText(composingLook(hangul.composing), 1)
            ic.endBatchEdit()
            updateKoreanSuggestions()
        } else {
            val letter = c.isLetter() && c.lowercaseChar() in 'a'..'z' || (c == '-' && currentLanguage == LanguageLayout.JAPANESE && reading.isNotEmpty()) ||
                (c == '\'' && reading.isNotEmpty()) ||
                (currentLanguage == LanguageLayout.JAPANESE && (c in 'ぁ'..'ゖ' || c == 'ー' && reading.isNotEmpty()))
            if (!letter) {
                // Punctuation after a reading: the likeliest conversion, then the mark.
                val best = cjkCandidates.firstOrNull()
                if (reading.isNotEmpty() && best != null && !c.isLetterOrDigit()) composeSelect(best.text)
                resetComposition(commit = true); return false
            }
            reading.append(c.lowercaseChar())
            showComposition()
        }
        if (currentMode == KeyboardMode.UPPERCASE) { currentMode = KeyboardMode.LOWERCASE; updateKeyboardLayout() }
        return true
    }

    private fun composeDelete(): Boolean {
        if (!isComposing()) return false
        val ic = currentInputConnection ?: return false
        if (vietRaw.isNotEmpty()) {
            val shown = vietComposed(partial = true)
            val left = vietBackspace(vietRaw.toString())
            vietRaw.setLength(0)
            if (left == null) { ic.commitText(shown.dropLast(1), 1); suggestionStripView?.clearSuggestions(); return true }
            vietRaw.append(left)
            if (vietRaw.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); updateNextWordPredictions() }
            else showVietnamese()
            return true
        }
        if (currentLanguage == LanguageLayout.KOREAN) {
            hangul.backspace()
            ic.setComposingText(composingLook(hangul.composing), 1)
            if (hangul.isEmpty) ic.finishComposingText()
            updateKoreanSuggestions()
        } else {
            reading.setLength(reading.length - 1)
            if (reading.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); cjkCandidates = emptyList(); forgetPicked(); showCandidates(emptyList()); updateNextWordPredictions() }
            else showComposition()
        }
        return true
    }

    private fun forgetPicked() { pickedReading.setLength(0); pickedText.setLength(0) }

    /** Remembers what was chosen, unless this field or mode learns nothing. */
    private fun rememberChoice(key: String, c: org.iosclone.keyboard.ime.SentenceConverter.Candidate, done: Boolean) {
        val part = key.take(c.consumes).replace("'", "")
        pickedReading.append(part); pickedText.append(c.text)
        if (!dictionaryEngine.incognito) {
            val known = org.iosclone.keyboard.ime.ConversionChoices.of(this, currentLanguage == LanguageLayout.JAPANESE)
            // Not the likeliest one: its words count on their own as well.
            if (c !== cjkCandidates.firstOrNull() && c.parts.size > 1) for ((r, t) in c.parts) if (r.length > 1) known.learn(r, t)
            // An unfinished reading ("おは", "nih") isn't what the word is read as.
            val whole = c.parts.isEmpty() || c.parts.sumOf { it.first.length } == part.length
            if (whole) known.learn(part, c.text)
            if (done && whole && pickedReading.length > part.length) known.learn(pickedReading.toString(), pickedText.toString())
        }
        if (done) forgetPicked()
    }

    /** Space: Japanese / Chinese convert to the first candidate; Korean finishes the syllable. Return: keep the reading. */
    private fun composeEnd(space: Boolean): Boolean {
        if (!isComposing()) return false
        val ic = currentInputConnection ?: return false
        if (vietRaw.isNotEmpty()) {
            // Commit the word; the key itself (space / return) is then typed as usual.
            finishVietnamese(commit = true, separator = if (space) " " else null)
            return false
        }
        if (currentLanguage == LanguageLayout.KOREAN) {
            ic.beginBatchEdit()
            ic.commitText(hangul.flush(), 1)
            // 1.7.0: a clear slip is fixed on the space, like the other languages (backspace undoes it).
            if (space && autocorrectOn() && !privateInput) koreanWordBefore(ic).takeIf { it.isNotEmpty() }?.let { typed ->
                val r = dictionaryEngine.getSuggestions(typed, extractPreviousWords(ic.getTextBeforeCursor(100, 0)?.toString() ?: "").dropLast(1), true, null, wordKeyMatrix())
                if (r.isAutocorrectCandidate && r.centerCandidate.isNotEmpty() && r.centerCandidate != typed) {
                    ic.deleteSurroundingText(typed.length, 0)
                    ic.commitText(r.centerCandidate, 1)
                    dictionaryEngine.undoManager.recordReplacement(typed, r.centerCandidate, " ")
                }
            }
            if (space) ic.commitText(" ", 1)
            ic.endBatchEdit()
            // 1.7.0: the likeliest next words once a word is finished.
            if (space) updateNextWordPredictions()
            return space
        }
        if (space && cjkCandidates.isNotEmpty()) { composeSelect(cjkCandidates.first().text); return true }
        resetComposition(commit = true)
        return space.also { if (it) ic.commitText(" ", 1) }
    }

    /** A candidate was picked: commit it and keep converting what's left of the reading. */
    /** Korean: the run of Hangul right before the cursor (the word being typed, composing part included). */
    private fun koreanWordBefore(ic: android.view.inputmethod.InputConnection): String {
        val t = ic.getTextBeforeCursor(40, 0)?.toString() ?: return ""
        var i = t.length
        while (i > 0 && (t[i - 1].code in 0xAC00 until 0xAC00 + 11172 || hangul.handles(t[i - 1]))) i--
        return t.substring(i)
    }

    /** Korean: fixes and completions for the word being typed. */
    private fun updateKoreanSuggestions() {
        if (privateInput || !preferences.predictiveTextEnabled) return
        val ic = currentInputConnection ?: return
        val word = koreanWordBefore(ic)
        if (word.isEmpty()) { suggestionStripView?.clearSuggestions(); return }
        suggestionStripView?.setSuggestions(dictionaryEngine.getSuggestions(word, emptyList(), autocorrectOn(), null, wordKeyMatrix()))
    }

    private fun composeSelect(word: String): Boolean {
        if (currentLanguage == LanguageLayout.KOREAN && !hangul.isEmpty) {
            // A word from the bar replaces the word being typed.
            val ic = currentInputConnection ?: return false
            ic.beginBatchEdit()
            ic.commitText(hangul.flush(), 1)
            val typed = koreanWordBefore(ic)
            if (typed.isNotEmpty()) ic.deleteSurroundingText(typed.length, 0)
            ic.commitText("$word ", 1)
            ic.endBatchEdit()
            updateNextWordPredictions()
            return true
        }
        if (vietRaw.isNotEmpty()) {
            // A word from the bar (the raw keys, the Vietnamese word or a completion): drop the
            // composing word and let the normal path type the pick and a space.
            val ic = currentInputConnection
            vietRaw.setLength(0)
            ic?.setComposingText("", 1); ic?.finishComposingText()
            return false
        }
        if (reading.isEmpty()) return false
        val ic = currentInputConnection ?: return false
        val cand = cjkCandidates.firstOrNull { it.text == word } ?: return false
        val ja = currentLanguage == LanguageLayout.JAPANESE
        val fullKey = if (ja) org.iosclone.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true) else reading.toString()
        val rest = fullKey.drop(cand.consumes)
        rememberChoice(fullKey, cand, done = rest.isEmpty())
        ic.commitText(word, 1)
        reading.setLength(0); reading.append(rest)
        if (reading.isNotEmpty()) showComposition() else { cjkCandidates = emptyList(); showCandidates(emptyList()); suggestionStripView?.clearSuggestions() }
        return true
    }

    /** Forgets the word being composed without touching the field. */
    private fun dropComposition() {
        vietRaw.setLength(0)
        hangul.flush()
        reading.setLength(0)
        cjkCandidates = emptyList()
        forgetPicked()
        showCandidates(emptyList())
    }

    /**
     * The keyboard closes: the word being composed stays as it is in the field. The system may already
     * have ended it, so it is never committed again (#32: "xin chàochào"), only put right where needed.
     */
    private fun leaveComposition() {
        val ic = currentInputConnection
        val viet = vietRaw.toString()
        val kana = currentLanguage == LanguageLayout.JAPANESE && reading.isNotEmpty()
        val shown = when {
            viet.isNotEmpty() -> vietComposed(partial = true)
            kana -> readingDisplay()
            else -> ""
        }
        val word = when {
            viet.isNotEmpty() -> vietComposed(partial = false).let { if (vietKeepsRaw(viet, it)) viet else it }
            kana -> org.iosclone.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true)
            else -> ""
        }
        dropComposition()
        ic?.finishComposingText()
        if (ic == null || shown.isEmpty() || ic.getTextBeforeCursor(shown.length, 0)?.toString() != shown) return
        if (word != shown) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(shown.length, 0)
            ic.commitText(word, 1)
            ic.endBatchEdit()
        }
        if (viet.isNotEmpty() && !fieldNoLearning && !isIncognito()) dictionaryEngine.onWordCommitted(word)
    }

    private fun resetComposition(commit: Boolean) {
        if (vietRaw.isNotEmpty()) { finishVietnamese(commit); return }
        val ic = currentInputConnection
        if (currentLanguage == LanguageLayout.KOREAN || !hangul.isEmpty) {
            val t = hangul.flush(); if (commit && t.isNotEmpty()) ic?.commitText(t, 1)
        }
        if (reading.isNotEmpty()) {
            val t = if (currentLanguage == LanguageLayout.JAPANESE) org.iosclone.keyboard.ime.KanaConverter.toHiragana(reading.toString(), finish = true) else reading.toString()
            reading.setLength(0)
            if (commit) ic?.commitText(t, 1) else ic?.setComposingText("", 1)
        }
        ic?.finishComposingText()
        cjkCandidates = emptyList()
        forgetPicked()
        showCandidates(emptyList())
    }

    // ---------------------------------------------------------------- Translate

    /** On-device translation (ML Kit); tests swap in a fake. */
    var translator: org.iosclone.keyboard.translate.KeyboardTranslator = org.iosclone.keyboard.translate.MlKitTranslator()
    private var translatePanel: org.iosclone.keyboard.view.TranslatePanelView? = null
    /** Translate takes up to this much pasted text at once. */
    private val TRANSLATE_MAX_CHARS = 5000
    private var translateActive = false
    private var translateFrom = "en"
    private var translateTo = "es"
    private val translateScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private var translateJob: kotlinx.coroutines.Job? = null
    private var translateReady = false

    fun isTranslateActive() = translateActive

    /** Tests: the dictionary for the active language has loaded. */
    fun dictionaryForTest() = dictionaryEngine
    fun dictionaryReadyForTest() = dictionaryEngine.isReady
    fun panelImageForTest(): android.graphics.Bitmap? = panelDrawable?.image

    /** Tests: tap a word in the prediction bar. */
    fun tapSuggestionForTest(word: String) = commitCandidate(word)
    fun translatePanelForTest() = translatePanel
    fun emojiPickerForTest() = emojiPickerView

    private var languageOverlay: org.iosclone.keyboard.view.LanguageDownloadOverlay? = null
    /** The language to go back to if a download fails. */
    private var languageBeforeDownload: LanguageLayout? = null

    private fun sizeLanguageOverlay(panel: View) {
        val o = languageOverlay ?: return
        val lp = o.layoutParams as FrameLayout.LayoutParams
        if (lp.height != panel.height || o.translationY != panel.translationY) {
            lp.height = panel.height; o.layoutParams = lp
            o.translationX = panel.translationX; o.translationY = panel.translationY
        }
    }

    /**
     * Tiny APK: a language's word list and predictions download when the user switches to
     * it (not before). Until they're here the keyboard is covered by "Downloading…" and
     * can't be typed on or closed with Back; a failed download offers Try Again or the
     * previous language.
     */
    private var supplementRequested = false

    fun ensureLanguagePacks(language: LanguageLayout) {
        val packs = org.iosclone.keyboard.settings.Packs
        val supplement = "dictionaries/pt_br_extra.txt"
        val missing = org.iosclone.keyboard.dictionary.DictionaryEngine.packsFor(language)
            .filter { org.iosclone.keyboard.settings.Packs.isPack(this, it) && !org.iosclone.keyboard.settings.Packs.isAvailable(this, it) }
            .filterNot { it == supplement }
            .filterNot { path ->
                // Japanese and Chinese from before 1.7.1: the old word table keeps working while the new one comes.
                (language == LanguageLayout.JAPANESE || language == LanguageLayout.CHINESE_PINYIN) && packs.isAvailable(this, oldConverterPack(language)) &&
                    true.also { if (!packs.isDownloading(path)) packs.download(this, path) { done -> if (done && language == currentLanguage) loadConverter() } }
            }
        if (missing.isEmpty()) loadConverter()
        val o = languageOverlay ?: return
        // Upgrades with the original pack keep typing offline. Never put a
        // blocking overlay over a working keyboard for optional vocabulary.
        if (language == LanguageLayout.PORTUGUESE && !supplementRequested && !packs.isAvailable(this, supplement)) {
            supplementRequested = true
            packs.download(this, supplement) { done ->
                if (done && language == currentLanguage && packs.isAvailable(this, "dictionaries/pt_words.txt")) {
                    dictionaryEngine.reloadLanguage(language)
                }
            }
        }
        if (missing.isEmpty()) { if (o.isShowing) o.hide(); return }
        rootLayout?.let { sizeLanguageOverlay(it) }
        o.applyTheme(currentTheme)
        o.showDownloading(language.shortName, missing.sumOf { org.iosclone.keyboard.settings.Packs.sizeMb(this, it) })
        var left = missing.size
        var ok = true
        for (p in missing) org.iosclone.keyboard.settings.Packs.download(this, p) { done ->
            if (!done) ok = false
            if (--left > 0) return@download
            if (language != currentLanguage) return@download
            if (ok) {
                o.hide()
                languageBeforeDownload = null
                jaDict = null; zhDict = null
                loadConverter()
                dictionaryEngine.reloadLanguage(language)
                updateKeyboardLayout()
            } else o.showFailed(language.shortName, languageBeforeDownload?.shortName)
        }
    }

    /** Tests: the download card. */
    fun languageOverlayForTest() = languageOverlay

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // While a language downloads, Back doesn't close the keyboard (it would come back half-loaded).
        if (keyCode == KeyEvent.KEYCODE_BACK && languageOverlay?.isShowing == true && languageOverlay?.failed == false) return true
        if (event != null && preferences.physicalKeyboard && hardwareKey(keyCode, event)) { hardwareDown += keyCode; return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean = hardwareDown.remove(keyCode) || super.onKeyUp(keyCode, event)

    // ---------------------------------------------------------------- a real keyboard (Settings › Help with a Physical Keyboard)

    private val hardwareKeys = org.iosclone.keyboard.ime.HardwareKeys()
    /** Keys whose press was handled here: the app doesn't get their release either. */
    private val hardwareDown = HashSet<Int>()
    /** Accents of a letter held on the real keyboard, shown in the bar. */
    private var heldAccents: List<String> = emptyList()

    /** Android itself would keep the keyboard closed: with the setting on, just the bar shows. */
    private fun barOnly(): Boolean = preferences.physicalKeyboard && !super.onEvaluateInputViewShown()

    override fun onEvaluateInputViewShown(): Boolean = super.onEvaluateInputViewShown() || preferences.physicalKeyboard

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean =
        super.onShowInputRequested(flags, configChange) || (barOnly() && !configChange)

    /** The keys on screen, unless a real keyboard types (then the bar keeps clear of the system bar by itself). */
    private fun showKeys() {
        val hide = barOnly()
        keyboardView?.visibility = if (hide) View.GONE else View.VISIBLE
        val bottom = if (hide) keyboardView?.bottomInset?.toInt() ?: 0 else 0
        rootLayout?.let { if (it.paddingBottom != bottom) it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, bottom) }
    }

    private fun hardwareKey(code: Int, event: KeyEvent): Boolean {
        val ic = currentInputConnection ?: return false
        // Terminals and games want the keys themselves.
        if ((currentInputEditorInfo?.inputType ?: 0) == EditorInfo.TYPE_NULL && ownBox() == null) return false
        if (KeyEvent.isModifierKey(code)) return false
        if (heldAccents.isNotEmpty()) {
            if (event.repeatCount > 0) return true
            val pick = event.number - '1'
            val open = pick in heldAccents.indices
            if (open) pickHeldAccent(pick) else closeHeldAccents()
            if (open || code == KeyEvent.KEYCODE_ESCAPE) return true
        }
        val command = event.isCtrlPressed || event.isMetaPressed
        if (command) {
            when (code) {
                KeyEvent.KEYCODE_SPACE -> { if (event.repeatCount == 0) onLanguageSwitch(); return true }
                KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_PERIOD -> if (code == KeyEvent.KEYCODE_SEMICOLON || event.isMetaPressed) {
                    if (emojiPickerView?.visibility == View.VISIBLE) showMainKeyboard() else showEmojiPicker()
                    return true
                }
            }
        }
        if (code == KeyEvent.KEYCODE_ESCAPE && panelOpen()) { showMainKeyboard(); return true }
        if (!isInputViewShown && Build.VERSION.SDK_INT >= 28) requestShowSelf(0)
        when (code) {
            KeyEvent.KEYCODE_DEL -> if (!command && !event.isAltPressed) { onDelete(); return true }
            KeyEvent.KEYCODE_SPACE -> if (!command && !event.isAltPressed) {
                onKey(KeyDefinition(code = 32, label = "space", keyType = KeyType.SPACE)); return true
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (ownBox() != null) { onKey(KeyDefinition(code = 10, label = "return", keyType = KeyType.RETURN)); return true }
                if (composeEnd(space = false)) return true
                // The word is finished first; the Enter itself belongs to the app.
                if (!expandShortcut("") && !autocorrectPendingWord("")) learnTypedWord(ic.getTextBeforeCursor(100, 0)?.toString().orEmpty())
                leaveWord()
                mainHandler.postDelayed({ refreshAutoCapitalization(); updateNextWordPredictions() }, 60)
                return false
            }
        }
        val text = if (command) null else hardwareKeys.text(event, currentLanguage)
        if (text == null) {
            // Arrows, Tab, Ctrl+C…: the app's. The word being typed is over.
            leaveWord()
            mainHandler.postDelayed({ if (wordBuffer.isEmpty()) updateNextWordPredictions() }, 60)
            return false
        }
        if (text.isEmpty()) return true
        if (event.repeatCount > 0 && text.length == 1 && text[0].isLetter()) {
            if (event.repeatCount == 1) openHeldAccents(text[0])
            return true
        }
        val capital = text.length == 1 && text[0].isLowerCase() && currentMode == KeyboardMode.UPPERCASE && ownBox() == null && !composerLanguage()
        for (c in if (capital) currentLanguage.capital(text) else text) onText(c.toString(), -1f, -1f)
        return true
    }

    private fun panelOpen() = listOf(emojiPickerView, clipboardDrawerView, writingToolsView, gifPanelView).any { it?.visibility == View.VISIBLE }

    private fun leaveWord() {
        if (isComposing()) resetComposition(commit = true)
        wordBuffer.clear(); currentWordTouches.clear(); editingFrom = null
        hardwareKeys.reset()
    }

    /** A letter held on the real keyboard: its accents fill the bar, 1 to 9 or a tap picks one. */
    private fun openHeldAccents(c: Char) {
        if (isComposing() || ownBox() != null) return
        val list = org.iosclone.keyboard.layout.KeyboardLayoutFactory.accentsOf(currentLanguage, c).filter { it != c.toString() }.take(9)
        if (list.isEmpty() || currentInputConnection?.getTextBeforeCursor(1, 0)?.toString()?.equals(c.toString(), ignoreCase = true) != true) return
        heldAccents = list
        showCandidates(list)
    }

    private fun pickHeldAccent(i: Int) {
        val pick = heldAccents.getOrNull(i) ?: return
        closeHeldAccents()
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit(); ic.deleteSurroundingText(1, 0); ic.commitText(pick, 1); ic.endBatchEdit()
        if (wordBuffer.isNotEmpty() && pick.length == 1) { wordBuffer.setCharAt(wordBuffer.length - 1, pick[0]); currentWordTouches.clear() }
        else { wordBuffer.clear(); currentWordTouches.clear() }
        updateSuggestions()
    }

    private fun closeHeldAccents() {
        if (heldAccents.isEmpty()) return
        heldAccents = emptyList()
        showCandidates(emptyList())
    }

    fun heldAccentsForTest() = heldAccents

    /** Settings › Translate Button: the mic key opens Translate instead. */
    private fun translateKeyOn() = preferences.translateKey && preferences.translationEnabled
    /** Tools Key: only without the bar under the keys (and not in short landscape, which has no room). */
    private fun toolsKeyOn(shortLand: Boolean) = preferences.toolsKey && !preferences.keysBelowKeyboard && !shortLand

    /** The ⋮ key's glass bar: every tool that would otherwise sit in or under the keys. */
    fun showToolsBar(@Suppress("UNUSED_PARAMETER") key: KeyDefinition?) {
        val kv = keyboardView ?: return
        openMenu?.dismiss()
        org.iosclone.keyboard.view.ToolsBar.dismissAll()
        val bar = org.iosclone.keyboard.view.ToolsBar(this, currentTheme)
        for (id in preferences.toolbarTools) addTool(bar, id)
        // Inside the keyboard (over the prediction bar), never over the app's text field.
        bar.show(rootLayout?.takeIf { it.width > 0 } ?: kv)
    }

    /** One tool of Settings › Toolbar (ToolCatalog id); tools that can't be used here are left out. */
    private fun addTool(bar: org.iosclone.keyboard.view.ToolsBar, id: String) {
        val item = org.iosclone.keyboard.view.ToolCatalog.byId(id) ?: return
        when (id) {
            "globe" -> if (preferences.enabledLanguages.size > 1) bar.tool(item.icon, tr("Next Keyboard")) { runTool(id) }
            "emoji" -> bar.tool(item.icon, tr("Emoji")) { runTool(id) }
            "dictation" -> if (preferences.dictationEnabled) bar.tool(item.icon, tr("Dictation")) { runTool(id) }
            "translate" -> if (preferences.translationEnabled) bar.tool(item.icon, tr("Translate")) { runTool(id) }
            "clipboard" -> if (preferences.clipboardHistoryEnabled) bar.tool(item.icon, tr("Clipboard")) { runTool(id) }
            "gifs" -> if (preferences.gifsEnabled) bar.tool(item.icon, tr("GIFs")) { runTool(id) }
            "float" -> if (!isWideScreen()) bar.tool(item.icon, tr(if (preferences.floatingKeyboard) "Dock Keyboard" else "Floating Keyboard")) { runTool(id) }
            "settings" -> bar.tool(item.icon, tr("Keyboard Settings…")) { runTool(id) }
            "autocorrect" -> bar.tool(item.icon, tr(item.label), keepOpen = true, active = { preferences.autocorrectEnabled }) { runTool(id) }
            "incognito" -> bar.tool(item.icon, tr(item.label), keepOpen = true, active = { isIncognito() }) { runTool(id) }
            "select_mode" -> bar.tool(item.icon, tr(item.label), keepOpen = true, active = { selectMode }) { runTool(id) }
            else -> bar.tool(item.icon, tr(item.label), keepOpen = true) { runTool(id) }
        }
    }

    /** What a tool does: from the ⋮ bar and from the prediction bar's own buttons. */
    fun runTool(id: String) {
        when (id) {
            "writing_tools" -> openWritingTools()
            "tools" -> showToolsBar(null)
            "globe" -> onLanguageSwitch()
            "emoji" -> showEmojiPicker()
            "dictation" -> toggleDictation()
            "translate" -> if (translateActive) endTranslate() else startTranslate()
            "clipboard" -> showClipboardDrawer()
            "gifs" -> showGifPanel()
            "float" -> toggleFloating()
            "settings" -> openSettings()
            "select_mode" -> {
                selectMode = !selectMode
                audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
            }
            "autocorrect" -> preferences.autocorrectEnabled = !preferences.autocorrectEnabled
            "incognito" -> {
                if (isIncognito()) {
                    if (preferences.incognitoMode) preferences.incognitoMode = false
                    // Still on because this field asked for it: off for this field only.
                    if (isIncognito()) fieldIncognitoOff = true
                } else { fieldIncognitoOff = false; preferences.incognitoMode = true }
                applyIncognito()
            }
            else -> runEditTool(id)
        }
    }

    /**
     * A prediction-bar button for Settings › Toolbar's choice, or null when there is nothing
     * to show (None, or a tool that is off: Writing Tools, Dictation, Translate…).
     */
    private fun barButton(id: String): SuggestionStripView.BarButton? {
        fun icon(name: String) = resources.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
            ?.let { androidx.core.content.ContextCompat.getDrawable(this, it)?.mutate() }
        return when (id) {
            "none", "" -> null
            "writing_tools" -> if (preferences.writingToolsEnabled) SuggestionStripView.BarButton(id, null) else null
            "tools" -> SuggestionStripView.BarButton(id, icon("ic_more_vert"))
            "dictation" -> if (preferences.dictationEnabled) SuggestionStripView.BarButton(id, icon("ic_dictation")) else null
            "translate" -> if (preferences.translationEnabled) SuggestionStripView.BarButton(id, icon("ic_translate")) else null
            "globe" -> if (preferences.enabledLanguages.size > 1) SuggestionStripView.BarButton(id, icon("ic_globe")) else null
            "clipboard" -> SuggestionStripView.BarButton(id, null)
            "gifs" -> if (preferences.gifsEnabled) SuggestionStripView.BarButton(id, icon("ic_gif")) else null
            else -> org.iosclone.keyboard.view.ToolCatalog.byId(id)?.let { SuggestionStripView.BarButton(id, icon(it.icon)) }
        }
    }

    /** Tests: the prediction bar's left and right buttons. */
    fun barButtonsForTest() = suggestionStripView?.leftButton?.id to suggestionStripView?.rightButton?.id

    /** Select Mode (toolbar): the cursor tools select text instead of moving past it. */
    private var selectMode = false

    /** Editing tools of the ⋮ bar: arrows, word / page jumps, cut, copy, paste, select. */
    fun runEditTool(id: String) {
        val ic = currentInputConnection ?: return
        if (isComposing()) resetComposition(commit = true)
        wordBuffer.clear(); currentWordTouches.clear()
        fun key(code: Int, ctrl: Boolean = false) {
            val meta = (if (ctrl) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0) or
                (if (selectMode) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
            val now = android.os.SystemClock.uptimeMillis()
            // Text boxes look for a held Shift key, not only for the flag on the arrow.
            if (selectMode) ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
            ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
            if (selectMode) ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0))
        }
        when (id) {
            "undo" -> { undoRedo(redo = false); return }
            "redo" -> { undoRedo(redo = true); return }
            "cut" -> { ic.performContextMenuAction(android.R.id.cut); selectMode = false }
            "copy" -> { ic.performContextMenuAction(android.R.id.copy); selectMode = false }
            "paste" -> { ic.performContextMenuAction(android.R.id.paste); selectMode = false }
            "select_all" -> ic.performContextMenuAction(android.R.id.selectAll)
            "select_word" -> {
                val (a, _, _) = selectionNow() ?: return
                val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
                val after = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()
                fun w(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '_'
                var start = a - before.takeLastWhile(::w).length
                var end = a + after.takeWhile(::w).length
                // Between words: take the word before the cursor.
                if (start == end) { val prev = before.trimEnd(); end = a - (before.length - prev.length); start = end - prev.takeLastWhile(::w).length }
                if (end > start) ic.setSelection(start, end)
            }
            "left" -> key(KeyEvent.KEYCODE_DPAD_LEFT)
            "right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT)
            "up" -> key(KeyEvent.KEYCODE_DPAD_UP)
            "down" -> key(KeyEvent.KEYCODE_DPAD_DOWN)
            "word_left" -> key(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true)
            "word_right" -> key(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true)
            "page_up" -> key(KeyEvent.KEYCODE_PAGE_UP)
            "page_down" -> key(KeyEvent.KEYCODE_PAGE_DOWN)
            "text_start" -> if (!selectMode && selectionNow() != null) ic.setSelection(0, 0) else key(KeyEvent.KEYCODE_MOVE_HOME, ctrl = true)
            "text_end" -> selectionNow()?.takeIf { !selectMode }?.let { ic.setSelection(it.third, it.third) } ?: key(KeyEvent.KEYCODE_MOVE_END, ctrl = true)
            else -> return
        }
        audioHapticFeedback.performHapticFeedback(SoundType.STANDARD, preferences.hapticsEnabled, preferences.hapticsIntensity)
        mainHandler.postDelayed({ updateNextWordPredictions(); refreshAutoCapitalization() }, 40)
    }

    /** The field asked not to learn (private tabs), or Incognito is on. */
    private var fieldNoLearning = false
    private var privateInput = false
    /** Words are offered but never replaced (a box that asked for no suggestions). */
    private var fieldNoFixes = false
    /** One of this app's own fields that takes text exactly as typed ([AS_TYPED]). */
    private var fieldAsTyped = false
    /** Words may be predicted here, but nothing typed is learned (search boxes that ask for no suggestions, links). */
    private var fieldKeepsQuiet = false
    /** Incognito turned off from the tools bar in a field that asked for it. */
    private var fieldIncognitoOff = false
    fun isIncognito() = preferences.incognitoMode || (preferences.autoIncognito && fieldNoLearning && !fieldIncognitoOff)
    private fun applyIncognito() {
        dictionaryEngine.incognito = privateInput || fieldKeepsQuiet || fieldNoLearning || isIncognito()
        suggestionStripView?.incognito = isIncognito()
    }

    private fun toggleFloating() {
        preferences.floatingKeyboard = !preferences.floatingKeyboard
        configureWindowTranslucency(window?.window)
        expandSoftInputWindow(rootFrame)
        updateKeyboardLayout()
        applyCurrentTheme()
    }
    private fun micSlotShown() = translateKeyOn() || (preferences.dictationEnabled && preferences.showMicKey)

    /** Translate mode (keyboard menu › Translate): a glass card replaces the prediction bar while in use. */
    fun startTranslate() {
        if (!preferences.translationEnabled) return
        showMainKeyboard()
        val panel = translatePanel ?: org.iosclone.keyboard.view.TranslatePanelView(this, currentTheme).also { p ->
            p.onClose = { endTranslate() }
            p.onSwap = { setTranslateLanguages(translateTo, translateFrom) }
            p.onInsert = { insertTranslation() }
            p.onPickLanguage = { target, anchor -> pickTranslateLanguage(target, anchor) }
            p.canPaste = { clipboardText()?.isNotBlank() == true }
            p.onPaste = {
                clipboardText()?.takeIf { it.isNotBlank() }?.let { t ->
                    p.setSource(t.take(TRANSLATE_MAX_CHARS)); retranslate(immediate = true)
                }
            }
            val index = rootLayout?.indexOfChild(predictionBarHost)?.takeIf { it >= 0 }?.plus(1) ?: 0
            rootLayout?.addView(p, index, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            translatePanel = p
        }
        translateActive = true
        panel.clear()
        panel.applyTheme(currentTheme)
        // Start from the app language (App Language in Settings), whichever it is; with
        // the app in English, from the language the keyboard is typing in.
        val global = preferences.appLanguage.takeIf { it != "system" }?.let { org.iosclone.keyboard.i18n.I18n.resolve(it) }
        val (from, to) = org.iosclone.keyboard.translate.TranslateLanguages.defaults(
            preferences.translationSourceLang, preferences.translationTargetChoice, global,
            org.iosclone.keyboard.i18n.I18n.current, currentLanguage.localeCode)
        setTranslateLanguages(from, to)
        setBarVisible(false)
        panel.visibility = View.VISIBLE
        updateKeyboardLayout()
    }

    fun endTranslate() {
        translateActive = false
        translateJob?.cancel()
        translatePanel?.visibility = View.GONE
        setBarVisible(true)
        updateKeyboardLayout()
        updateNextWordPredictions()
    }

    private fun setTranslateLanguages(from: String, to: String) {
        translateFrom = from; translateTo = to
        translatePanel?.setLanguages(from, to)
        translateReady = false
        val name = org.iosclone.keyboard.translate.TranslateLanguages.name(if (from == "en") to else from)
        translateJob?.cancel()
        translateJob = translateScope.launch {
            // Only show tr("Downloading…") if the packs aren't on the phone yet (takes a moment).
            val hint = launch { kotlinx.coroutines.delay(350); translatePanel?.showDownloading(name) }
            try {
                translator.prepare(from, to)
                hint.cancel()
                translateReady = true
                translatePanel?.showTranslation("")
                retranslate(immediate = true)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                hint.cancel()
                translatePanel?.showError(if (e is IllegalArgumentException) e.message ?: tr("Not supported") else tr("Couldn't download $name. Connect to the internet once, then try again."))
            }
        }
    }

    private fun retranslate(immediate: Boolean = false) {
        val panel = translatePanel ?: return
        if (!translateReady) return
        val text = panel.sourceText
        translateJob?.cancel()
        if (text.isBlank()) { panel.showTranslation(""); return }
        translateJob = translateScope.launch {
            if (!immediate) kotlinx.coroutines.delay(220)
            try {
                val out = translator.translate(text.trim(), translateFrom, translateTo)
                translatePanel?.showTranslation(out)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { translatePanel?.showError(tr("Couldn't translate this.")) }
        }
    }

    /** Text on the clipboard (for Translate's Paste), or null. */
    private fun clipboardText(): String? = try {
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).primaryClip
            ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    } catch (_: Exception) { null }

    private fun insertTranslation() {
        val panel = translatePanel ?: return
        val out = panel.translationText.trim()
        if (out.isEmpty()) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        ic.commitText("$lead$out ", 1)
        panel.clear()
    }

    private fun pickTranslateLanguage(target: Boolean, anchor: View, page: Int = 0) {
        val root = rootFrame ?: return
        val current = if (target) translateTo else translateFrom
        val menu = IOSContextMenu(this, currentTheme)
        // The languages you type in come first; the rest follow page by page.
        val all = org.iosclone.keyboard.translate.TranslateLanguages.codes
        val mine = preferences.enabledLanguages.map { org.iosclone.keyboard.translate.TranslateLanguages.fromLocale(it.localeCode) }.filter { it in all }
        val pages = (listOf(current) + mine + all).distinct().chunked(11)
        for (c in pages[page]) menu.item(org.iosclone.keyboard.translate.TranslateLanguages.name(c), selected = c == current) {
            if (target) { preferences.translationTargetLang = c; setTranslateLanguages(translateFrom, c) }
            else setTranslateLanguages(c, translateTo)
        }
        menu.item("More…") { pickTranslateLanguage(target, anchor, (page + 1) % pages.size) }
        val loc = IntArray(2); anchor.getLocationInWindow(loc)
        val rl = IntArray(2); root.getLocationInWindow(rl)
        openMenu?.dismiss()
        openMenu = menu
        menu.show(root, (loc[0] - rl[0]).toFloat(), (loc[1] - rl[1] + anchor.height).toFloat(), widthDp = 220, below = true)
    }

    private fun currentSentence(): String {
        val before = try { currentInputConnection?.getTextBeforeCursor(300, 0)?.toString() ?: "" } catch (_: Exception) { "" }
        val cut = before.indexOfLast { it == '\n' || isSentenceEnd(it) }
        return before.substring(cut + 1).trimStart()
    }

    private fun openSettings() {
        try {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    /** Set while the permission screen is up; dictation starts when the keyboard is back. */
    private var dictationAfterPermission = false

    private fun requestAudioPermission() {
        val intent = Intent(this, DictationPermissionActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        dictationAfterPermission = true
        DictationPermissionActivity.onPermissionResult = { granted ->
            if (!granted) dictationAfterPermission = false
        }
        startActivity(intent)
    }

    /** Shows a short message in the prediction bar for a few seconds. */
    private fun showStripMessage(message: String) {
        suggestionStripView?.setDictationStatus(message)
        mainHandler.removeCallbacks(clearStripMessage)
        mainHandler.postDelayed(clearStripMessage, 4500)
    }

    private val clearStripMessage = Runnable {
        if (!voiceDictationEngine.isDictationActive) suggestionStripView?.setDictationStatus(null)
    }

    private fun toggleDictation() {
        if (!preferences.dictationEnabled) return
        if (voiceDictationEngine.isDictationActive) {
            voiceDictationEngine.stopListening()
            setDictationUi(false)
        } else if (!voiceDictationEngine.hasAudioPermission()) {
            requestAudioPermission()
        } else {
            startDictation()
        }
    }

    private fun startDictation() {
        showMainKeyboard()
        voiceDictationEngine.startListening(currentLanguage.localeCode.replace('_', '-'))
        if (voiceDictationEngine.isDictationActive) {
            keyboardView?.dictationActive = true
        }
    }

    private fun setDictationUi(active: Boolean) {
        if (!active) liveDictation.stop()
        keyboardView?.dictationActive = active
        suggestionStripView?.setDictationStatus(if (active) "Listening…" else null)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        learnEmailBeforeCursor()
        if (japaneseOrChinese()) cjkPool.execute { org.iosclone.keyboard.ime.ConversionChoices.save() }
        if (isComposing() && ownBox() == null) leaveComposition()
        super.onFinishInputView(finishingInput)
        org.iosclone.keyboard.view.IOSContextMenu.dismissAll()
        org.iosclone.keyboard.view.ToolsBar.dismissAll()
        // Battery: never keep the mic / dictation restart loop alive once hidden.
        if (voiceDictationEngine.isDictationActive) voiceDictationEngine.stopListening()
        if (!dictationAfterPermission) setDictationUi(false)
        openMenu?.dismiss()
        if (emojiSearchActive) endEmojiSearch(relayout = false)
        if (gifSearchActive) endGifSearch(keep = false, relayout = false)
        if (clipInputActive) endClipInput(keep = false, relayout = false)
        gifLinkOffer = null
        if (translateActive) endTranslate()
        if (isComposing()) {
            // Sent and cleared just before closing: nothing to finish.
            if (currentInputConnection?.getTextBeforeCursor(1, 0)?.isEmpty() == true) dropComposition() else resetComposition(commit = true)
        }
        wtDescribeActive = false
        writingToolsView?.close()
        suggestionStripView?.showAccentBar(null, -1)
        suggestionStripView?.showLoupe(null)
        keyPopupOverlayView?.hideCursorLoupe()
        keyboardView?.cancelPendingTouchWork()
        blurBackdrop.hide()
        inputViewActive = false
        org.iosclone.keyboard.codes.CodeBox.onNew = null
        clearQuickPaste()
        clearAutofill()
    }

    override fun onWindowShown() {
        super.onWindowShown()
        // One refusal (an app in the middle of opening) must not cost the blur everywhere after it.
        backdropRefused = false
        warmUpSound()
        clearStalePress()
    }

    /** Wakes the audio output before the first key (see AudioHapticFeedback.warmUp). */
    private fun warmUpSound() {
        if (::audioHapticFeedback.isInitialized && preferences.soundEnabled) audioHapticFeedback.warmUp()
    }

    /** No pressed key or letter bubble survives the keyboard closing and opening again. */
    private fun clearStalePress() {
        keyboardView?.cancelPendingTouchWork()
        keyPopupOverlayView?.hideMagnifier()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        org.iosclone.keyboard.view.IOSContextMenu.dismissAll()
        org.iosclone.keyboard.view.ToolsBar.dismissAll()
        blurBackdrop.hide()
    }

    override fun onDestroy() {
        getSharedPreferences("ios_keyboard_prefs", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefListener)
        mainHandler.removeCallbacksAndMessages(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) heatListener?.let { l ->
            try { getSystemService(android.os.PowerManager::class.java)?.removeThermalStatusListener(l) } catch (_: Throwable) {} }
        clipboardHelper.stopListening()
        voiceDictationEngine.destroy()
        audioHapticFeedback.release()
        blurBackdrop.hide()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) blurListener?.let { l ->
            try { getSystemService(WindowManager::class.java)?.removeCrossWindowBlurEnabledListener(l) } catch (_: Throwable) {}
        }
        if (running?.get() === this) running = null
        translator.close()
        super.onDestroy()
    }
}
