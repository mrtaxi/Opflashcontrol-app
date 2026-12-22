package com.bartixxx.opflashcontrol

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import com.bartixxx.opflashcontrol.LedPaths.TOGGLE_PATHS
import com.bartixxx.opflashcontrol.ui.theme.OpflashcontrolTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Main screen of the app.
 *
 * The flashlight state lives in the activity, while the UI is rendered with
 * Jetpack Compose. The bottom dock keeps the power control and navigation in
 * the thumb zone; advanced and dangerous features live on the Advanced tab.
 */
class MainActivity : AppCompatActivity() {

    private companion object {
        const val PREFS_NAME = "OpFlashControlPrefs"
        const val KEY_BURN_AWARE = "burn_aware"
        const val KEY_DEFAULT_BRIGHTNESS = "default_brightness"
        const val KEY_QUAD_LED = "quad_led"

        const val MAX_BRIGHTNESS = 120
        const val SAFE_BRIGHTNESS = 80
        const val CHECK_INTERVAL = 200L
        const val SAFETY_TIMEOUT_MS = 20_000L
        const val EYE_COUNTDOWN_SECONDS = 3
        const val EYE_PULSE_MS = 300L
        const val EYE_COOLDOWN_SECONDS = 5
        const val MAX_ROOT_BRIGHTNESS = 500
    }

    private enum class Cycle { None, Alternate, Brightness }

    private lateinit var prefs: SharedPreferences
    private lateinit var ledController: LedController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val brightnessCheckHandler = Handler(Looper.getMainLooper())
    private var brightnessCheckRunnable: Runnable? = null
    private var brightnessExceededTime = 0L

    private var cycleJob: Job? = null
    private var eyeJob: Job? = null
    private var cooldownJob: Job? = null

    // Compose-observable UI state.
    private var isRootAvailable by mutableStateOf(false)
    private var maxTorchLevel by mutableStateOf(1)
    private var selectedTab by mutableStateOf(0)
    private var ledOn by mutableStateOf(false)

    private var masterBrightness by mutableStateOf(80)
    private var masterLevel by mutableStateOf(1)
    private var whiteBrightness by mutableStateOf(0)
    private var yellowBrightness by mutableStateOf(0)
    private var white2Brightness by mutableStateOf(0)
    private var yellow2Brightness by mutableStateOf(0)

    private var isBurnAware by mutableStateOf(false)
    private var defaultBrightness by mutableStateOf(80)
    private var quadLed by mutableStateOf(false)
    private var safetyTriggered by mutableStateOf(false)

    private var activeCycle by mutableStateOf(Cycle.None)
    private var cycleDelayMs by mutableStateOf(500)
    private var alternateBrightness by mutableStateOf(80)
    @Volatile
    private var cycleDelayValue = 500
    @Volatile
    private var alternateBrightnessValue = 80

    private var eyeCountdown by mutableStateOf(0)
    private var eyePulseActive by mutableStateOf(false)
    private var eyeCooldown by mutableStateOf(0)

    private var appVersion: String = ""

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        LedPathUtil.findLedPaths()
        LedPaths.logDiagnostics()
        ledController = LedController(this)
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        appVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

        initializeState()

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                OpflashcontrolTheme {
                    MainScreen()
                }
            }
        }
        setContentView(composeView)
    }

    private fun initializeState() {
        isRootAvailable = ledController.isRootAvailable
        maxTorchLevel = if (isRootAvailable) {
            MAX_ROOT_BRIGHTNESS
        } else {
            ledController.getMaxTorchLevel().coerceAtLeast(1)
        }
        isBurnAware = prefs.getBoolean(KEY_BURN_AWARE, false)
        defaultBrightness = prefs.getInt(KEY_DEFAULT_BRIGHTNESS, 80).coerceIn(0, MAX_ROOT_BRIGHTNESS)
        quadLed = prefs.getBoolean(KEY_QUAD_LED, false)

        if (isRootAvailable) {
            masterBrightness = defaultBrightness
        } else {
            masterLevel = (maxTorchLevel / 2).coerceAtLeast(1)
            masterBrightness = levelToBrightness(masterLevel, maxTorchLevel)
        }
    }

    override fun onResume() {
        super.onResume()
        if (isRootAvailable) startSafetyLoop()
    }

    override fun onPause() {
        super.onPause()
        stopSafetyLoop()
        cycleJob?.cancel()
        cycleJob = null
        activeCycle = Cycle.None
        eyeJob?.cancel()
        eyeJob = null
        cooldownJob?.cancel()
        cooldownJob = null
        eyeCountdown = 0
        eyePulseActive = false
        eyeCooldown = 0
        if (::ledController.isInitialized) {
            ledController.cleanup()
        }
        ledOn = false
    }

    override fun onDestroy() {
        stopSafetyLoop()
        scope.cancel()
        super.onDestroy()
    }

    private fun startSafetyLoop() {
        stopSafetyLoop()
        val runnable = object : Runnable {
            override fun run() {
                checkBrightnessSafety()
                brightnessCheckHandler.postDelayed(this, CHECK_INTERVAL)
            }
        }
        brightnessCheckRunnable = runnable
        brightnessCheckHandler.postDelayed(runnable, CHECK_INTERVAL)
    }

    private fun stopSafetyLoop() {
        brightnessCheckRunnable?.let { brightnessCheckHandler.removeCallbacks(it) }
        brightnessCheckRunnable = null
    }

    private fun levelToBrightness(level: Int, maxLevel: Int): Int =
        (level * MAX_ROOT_BRIGHTNESS + maxLevel - 1) / maxLevel

    private fun brightnessToLevel(brightness: Int, maxLevel: Int): Int =
        ((brightness * maxLevel + MAX_ROOT_BRIGHTNESS - 1) / MAX_ROOT_BRIGHTNESS)
            .coerceIn(1, maxLevel)

    // ---------------------------------------------------------------------
    // LED control
    // ---------------------------------------------------------------------

    private fun controlMainOn(
        white: Int,
        yellow: Int,
        white2: Int = 0,
        yellow2: Int = 0,
        quad: Boolean = quadLed,
        showToast: Boolean = false
    ) {
        ledController.controlLeds(
            action = "on",
            whiteLedPath = LedPaths.WHITE_LED_PATH,
            yellowLedPath = LedPaths.YELLOW_LED_PATH,
            togglePaths = TOGGLE_PATHS,
            white2LedPath = if (quad) LedPaths.WHITE2_LED_PATH else null,
            yellow2LedPath = if (quad) LedPaths.YELLOW2_LED_PATH else null,
            whiteBrightness = white,
            yellowBrightness = yellow,
            white2Brightness = if (quad) white2 else 0,
            yellow2Brightness = if (quad) yellow2 else 0,
            showToast = showToast
        )
    }

    private fun controlMainOff(quad: Boolean = quadLed) {
        ledController.controlLeds(
            action = "off",
            whiteLedPath = LedPaths.WHITE_LED_PATH,
            yellowLedPath = LedPaths.YELLOW_LED_PATH,
            togglePaths = TOGGLE_PATHS,
            white2LedPath = if (quad) LedPaths.WHITE2_LED_PATH else null,
            yellow2LedPath = if (quad) LedPaths.YELLOW2_LED_PATH else null,
            whiteBrightness = 1,
            yellowBrightness = 1,
            showToast = false
        )
    }

    private fun allFineLedsAtMostOne(): Boolean {
        if (whiteBrightness > 1 || yellowBrightness > 1) return false
        return !quadLed || (white2Brightness <= 1 && yellow2Brightness <= 1)
    }

    private fun applyCurrentLedState() {
        if (!isRootAvailable) {
            controlMainOn(
                white = masterBrightness,
                yellow = masterBrightness,
                quad = false
            )
            return
        }
        controlMainOn(
            white = if (whiteBrightness == 0) masterBrightness else whiteBrightness,
            yellow = if (yellowBrightness == 0) masterBrightness else yellowBrightness,
            white2 = if (white2Brightness == 0) masterBrightness else white2Brightness,
            yellow2 = if (yellow2Brightness == 0) masterBrightness else yellow2Brightness,
            quad = quadLed
        )
    }

    private fun togglePower() {
        VibrationUtil.vibrate(this@MainActivity, 80L)
        if (ledOn) {
            ledOn = false
            controlMainOff()
        } else {
            if (activeCycle != Cycle.None) {
                cycleJob?.cancel()
                cycleJob = null
                activeCycle = Cycle.None
            }
            ledOn = true
            applyCurrentLedState()
        }
    }

    private fun canAdjustBrightness(): Boolean = !(safetyTriggered && !isBurnAware)

    private fun onMasterBrightnessChange(value: Int) {
        if (!isRootAvailable || !canAdjustBrightness()) return
        masterBrightness = value.coerceIn(0, MAX_ROOT_BRIGHTNESS)
    }

    private fun onMasterBrightnessFinished() {
        if (!isRootAvailable) return
        VibrationUtil.vibrate(this@MainActivity, 40L)
        if (!canAdjustBrightness()) return
        if (ledOn && allFineLedsAtMostOne()) {
            controlMainOn(
                white = masterBrightness,
                yellow = masterBrightness,
                white2 = masterBrightness,
                yellow2 = masterBrightness,
                quad = quadLed
            )
        }
    }

    private fun onMasterLevelChange(value: Int) {
        if (isRootAvailable) return
        masterLevel = value.coerceIn(1, maxTorchLevel)
        masterBrightness = levelToBrightness(masterLevel, maxTorchLevel)
    }

    private fun onMasterLevelFinished() {
        if (isRootAvailable) return
        VibrationUtil.vibrate(this@MainActivity, 40L)
        if (ledOn) {
            controlMainOn(
                white = masterBrightness,
                yellow = masterBrightness,
                quad = false
            )
        }
    }

    private fun saveAsDefault() {
        VibrationUtil.vibrate(this@MainActivity, 100L)
        if (isRootAvailable) {
            val stored = if (masterBrightness <= 1) SAFE_BRIGHTNESS else masterBrightness
            defaultBrightness = stored
            prefs.edit().putInt(KEY_DEFAULT_BRIGHTNESS, stored).apply()
            Toast.makeText(
                this,
                getString(R.string.default_brightness_set, stored),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            val stored = levelToBrightness(masterLevel, maxTorchLevel)
            defaultBrightness = stored
            prefs.edit().putInt(KEY_DEFAULT_BRIGHTNESS, stored).apply()
            Toast.makeText(
                this,
                getString(R.string.default_level_set, masterLevel),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun updateBurnAware(checked: Boolean) {
        isBurnAware = checked
        prefs.edit().putBoolean(KEY_BURN_AWARE, checked).apply()
        if (checked) {
            safetyTriggered = false
            brightnessExceededTime = 0L
        }
        VibrationUtil.vibrate(this@MainActivity, 40L)
    }

    private fun updateQuadLed(checked: Boolean) {
        if (!isRootAvailable) return
        quadLed = checked
        prefs.edit().putBoolean(KEY_QUAD_LED, checked).apply()
        VibrationUtil.vibrate(this@MainActivity, 40L)
        if (ledOn) applyCurrentLedState()
    }

    // ---------------------------------------------------------------------
    // Light cycles
    // ---------------------------------------------------------------------

    private fun startAlternateCycle() {
        if (!isRootAvailable || eyePulseActive || eyeCountdown > 0) return
        cancelCycleJob()
        cancelEyeCountdown()
        activeCycle = Cycle.Alternate
        ledOn = true
        VibrationUtil.vibrate(this@MainActivity, 80L)
        val quad = quadLed
        cycleJob = scope.launch(Dispatchers.Default) {
            var useWhite = true
            while (isActive) {
                val brightness = alternateBrightnessValue
                if (useWhite) {
                    controlMainOn(
                        white = brightness,
                        yellow = 1,
                        white2 = brightness,
                        yellow2 = 1,
                        quad = quad
                    )
                } else {
                    controlMainOn(
                        white = 1,
                        yellow = brightness,
                        white2 = 1,
                        yellow2 = brightness,
                        quad = quad
                    )
                }
                useWhite = !useWhite
                delay(cycleDelayValue.toLong())
            }
        }
    }

    private fun startBrightnessCycle() {
        if ((!isRootAvailable && maxTorchLevel <= 1) || eyePulseActive || eyeCountdown > 0) return
        cancelCycleJob()
        cancelEyeCountdown()
        activeCycle = Cycle.Brightness
        ledOn = true
        VibrationUtil.vibrate(this@MainActivity, 80L)
        val root = isRootAvailable
        val max = if (root) MAX_ROOT_BRIGHTNESS else maxTorchLevel
        val quad = root && quadLed
        cycleJob = scope.launch(Dispatchers.Default) {
            val step = if (root) 5 else 1
            var brightness = 1
            var increment = step
            while (isActive) {
                val value = if (root) {
                    brightness
                } else {
                    levelToBrightness(brightness.coerceIn(1, max), max)
                }
                controlMainOn(
                    white = value,
                    yellow = value,
                    white2 = value,
                    yellow2 = value,
                    quad = quad
                )
                delay(cycleDelayValue.toLong())
                brightness += increment
                if (brightness > max || brightness < 1) {
                    increment = -increment
                    brightness += increment * 2
                }
            }
        }
    }

    private fun cancelCycleJob() {
        cycleJob?.cancel()
        cycleJob = null
        activeCycle = Cycle.None
    }

    private fun stopCycle(turnOff: Boolean = true, haptic: Boolean = true) {
        val wasActive = activeCycle != Cycle.None || cycleJob != null
        cancelCycleJob()
        if (turnOff && wasActive) {
            controlMainOff()
            ledController.cleanup()
            ledOn = false
        }
        if (haptic && wasActive) VibrationUtil.vibrate(this@MainActivity, 80L)
    }

    // ---------------------------------------------------------------------
    // Eye Destroyer
    // ---------------------------------------------------------------------

    private fun armEyeDestroyer() {
        if (!isRootAvailable || eyeCountdown > 0 || eyePulseActive || eyeCooldown > 0) return
        if (activeCycle != Cycle.None) stopCycle(turnOff = true, haptic = false)
        cancelEyeCountdown()
        VibrationUtil.vibrate(this@MainActivity, 100L)
        eyeJob = scope.launch {
            var fired = false
            try {
                for (remaining in EYE_COUNTDOWN_SECONDS downTo 1) {
                    eyeCountdown = remaining
                    delay(1000L)
                }
                eyeCountdown = 0
                if (ledOn) {
                    ledOn = false
                    controlMainOff()
                }
                eyePulseActive = true
                try {
                    val quad = quadLed
                    val flashWhite2 = if (quad) LedPaths.FLASH_WHITE2_LED_PATH else null
                    val flashYellow2 = if (quad) LedPaths.FLASH_YELLOW2_LED_PATH else null
                    ledController.controlLeds(
                        action = "off",
                        whiteLedPath = LedPaths.FLASH_WHITE_LED_PATH,
                        yellowLedPath = LedPaths.FLASH_YELLOW_LED_PATH,
                        togglePaths = TOGGLE_PATHS,
                        white2LedPath = flashWhite2,
                        yellow2LedPath = flashYellow2,
                        whiteBrightness = 1000,
                        yellowBrightness = 1000,
                        white2Brightness = if (quad) 1000 else 0,
                        yellow2Brightness = if (quad) 1000 else 0,
                        showToast = false
                    )
                    ledController.controlLeds(
                        action = "on",
                        whiteLedPath = LedPaths.FLASH_WHITE_LED_PATH,
                        yellowLedPath = LedPaths.FLASH_YELLOW_LED_PATH,
                        togglePaths = TOGGLE_PATHS,
                        white2LedPath = flashWhite2,
                        yellow2LedPath = flashYellow2,
                        whiteBrightness = 1500,
                        yellowBrightness = 1500,
                        white2Brightness = if (quad) 1500 else 0,
                        yellow2Brightness = if (quad) 1500 else 0,
                        showToast = false
                    )
                    delay(EYE_PULSE_MS)
                    fired = true
                } finally {
                    // Restore all LEDs and camera triggers even if the pulse
                    // coroutine is cancelled by leaving the app.
                    ledController.cleanup()
                    ledOn = false
                    eyePulseActive = false
                }
            } finally {
                eyeCountdown = 0
            }
            if (fired) startEyeCooldown()
        }
    }

    private fun cancelEyeCountdown() {
        if (eyeCountdown > 0) {
            eyeJob?.cancel()
            eyeJob = null
            eyeCountdown = 0
        }
    }

    private fun cancelEyeDestroyer() {
        if (eyeCountdown > 0) {
            VibrationUtil.vibrate(this@MainActivity, 40L)
            cancelEyeCountdown()
        }
    }

    private fun startEyeCooldown() {
        cooldownJob?.cancel()
        cooldownJob = scope.launch {
            for (remaining in EYE_COOLDOWN_SECONDS downTo 1) {
                eyeCooldown = remaining
                delay(1000L)
            }
            eyeCooldown = 0
        }
    }

    // ---------------------------------------------------------------------
    // Brightness safety
    // ---------------------------------------------------------------------

    private fun checkBrightnessSafety() {
        if (isBurnAware) {
            brightnessExceededTime = 0L
            safetyTriggered = false
            return
        }
        val now = System.currentTimeMillis()
        val exceeds = masterBrightness > MAX_BRIGHTNESS ||
            whiteBrightness > MAX_BRIGHTNESS ||
            yellowBrightness > MAX_BRIGHTNESS ||
            (quadLed && (white2Brightness > MAX_BRIGHTNESS || yellow2Brightness > MAX_BRIGHTNESS))
        if (exceeds) {
            if (brightnessExceededTime == 0L) {
                brightnessExceededTime = now
            } else if (now - brightnessExceededTime > SAFETY_TIMEOUT_MS) {
                revertExceedingBrightnessToSafeLevel()
            }
        } else {
            brightnessExceededTime = 0L
            safetyTriggered = false
        }
    }

    private fun revertExceedingBrightnessToSafeLevel() {
        if (masterBrightness > MAX_BRIGHTNESS) masterBrightness = SAFE_BRIGHTNESS
        if (whiteBrightness > MAX_BRIGHTNESS) whiteBrightness = SAFE_BRIGHTNESS
        if (yellowBrightness > MAX_BRIGHTNESS) yellowBrightness = SAFE_BRIGHTNESS
        if (white2Brightness > MAX_BRIGHTNESS) white2Brightness = SAFE_BRIGHTNESS
        if (yellow2Brightness > MAX_BRIGHTNESS) yellow2Brightness = SAFE_BRIGHTNESS
        if (ledOn) applyCurrentLedState()
        safetyTriggered = true
        Toast.makeText(this, getString(R.string.safety_triggered), Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------------
    // Navigation and external links
    // ---------------------------------------------------------------------

    private fun selectTab(index: Int) {
        if (index == selectedTab) return
        if (selectedTab == 1) {
            cancelEyeCountdown()
            if (activeCycle != Cycle.None) stopCycle(turnOff = true)
        }
        selectedTab = index
        VibrationUtil.vibrate(this@MainActivity, 30L)
    }

    private fun openDonationPage() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://buymeacoffee.com/bartixxx32")))
        }
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({ VibrationUtil.vibrate(this@MainActivity, 100L) }, 0L)
        handler.postDelayed({ VibrationUtil.vibrate(this@MainActivity, 100L) }, 100L)
        handler.postDelayed({ VibrationUtil.vibrate(this@MainActivity, 100L) }, 200L)
    }

    private fun openSupporters() {
        VibrationUtil.vibrate(this@MainActivity, 60L)
        startActivity(Intent(this, SupportersActivity::class.java))
    }

    // ---------------------------------------------------------------------
    // Compose UI
    // ---------------------------------------------------------------------

    @Composable
    private fun MainScreen() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { BottomDock() }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (selectedTab) {
                        0 -> ControlsScreen()
                        1 -> AdvancedScreen()
                        else -> AboutScreen()
                    }
                }
            }
        }
    }

    @Composable
    private fun BottomDock() {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
        ) {
            if (selectedTab == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    PowerButton()
                }
            }
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                val itemColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectTab(0) },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_flashlight),
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_controls)) },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectTab(1) },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_tune),
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_advanced)) },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectTab(2) },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_info),
                            contentDescription = null
                        )
                    },
                    label = { Text(stringResource(R.string.tab_about)) },
                    colors = itemColors
                )
            }
        }
    }

    @Composable
    private fun PowerButton() {
        val container = if (ledOn) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.primary
        }
        val content = if (ledOn) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onPrimary
        }
        Button(
            onClick = { togglePower() },
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = container,
                contentColor = content
            ),
            border = if (ledOn) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_power),
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(
                    if (ledOn) R.string.power_turn_off else R.string.power_turn_on
                ),
                style = MaterialTheme.typography.titleMedium
            )
        }
    }

    @Composable
    private fun ControlsScreen() {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    HeroCard()
                }
                Column {
                    MasterCard()
                    if (isRootAvailable) {
                        Spacer(Modifier.height(12.dp))
                        FineTuningCard()
                    }
                }
            }
        }
    }

    @Composable
    private fun HeroCard() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (ledOn) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_flashlight),
                        contentDescription = null,
                        tint = if (ledOn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            if (ledOn) R.string.status_on else R.string.status_off
                        ),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (isRootAvailable) {
                            stringResource(R.string.status_brightness_root, masterBrightness)
                        } else {
                            stringResource(R.string.level_format, masterLevel, maxTorchLevel)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (ledOn) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
    }

    @Composable
    private fun MasterCard() {
        val sliderColors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = stringResource(
                            if (isRootAvailable) R.string.master_brightness else R.string.brightness
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (isRootAvailable) {
                            masterBrightness.toString()
                        } else {
                            "$masterLevel / $maxTorchLevel"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(4.dp))

                if (isRootAvailable) {
                    Slider(
                        value = masterBrightness.toFloat(),
                        onValueChange = { onMasterBrightnessChange(it.roundToInt()) },
                        onValueChangeFinished = { onMasterBrightnessFinished() },
                        valueRange = 0f..MAX_ROOT_BRIGHTNESS.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = sliderColors
                    )
                } else if (maxTorchLevel > 1) {
                    Slider(
                        value = masterLevel.toFloat(),
                        onValueChange = { onMasterLevelChange(it.roundToInt()) },
                        onValueChangeFinished = { onMasterLevelFinished() },
                        valueRange = 1f..maxTorchLevel.toFloat(),
                        steps = (maxTorchLevel - 2).coerceAtLeast(0),
                        modifier = Modifier.fillMaxWidth(),
                        colors = sliderColors
                    )
                } else {
                    Text(
                        text = stringResource(R.string.single_level),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = if (isRootAvailable) {
                                stringResource(R.string.default_chip, defaultBrightness)
                            } else {
                                stringResource(
                                    R.string.default_level_chip,
                                    brightnessToLevel(defaultBrightness, maxTorchLevel)
                                )
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    TextButton(
                        onClick = { saveAsDefault() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_save),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.set_as_default),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun FineTuningCard() {
        var expanded by rememberSaveable { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_tune),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.fine_tuning),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.fine_tuning_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    painter = painterResource(
                        if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more
                    ),
                    contentDescription = stringResource(
                        if (expanded) R.string.collapse_fine_tuning else R.string.expand_fine_tuning
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)
                ) {
                    FineTuningSlider(
                        label = stringResource(R.string.white),
                        value = whiteBrightness,
                        onChange = { value ->
                            if (canAdjustBrightness()) {
                                whiteBrightness = value.coerceIn(0, MAX_ROOT_BRIGHTNESS)
                            }
                        },
                        onFinished = {
                            VibrationUtil.vibrate(this@MainActivity, 40L)
                            if (canAdjustBrightness() && ledOn) applyCurrentLedState()
                        }
                    )
                    FineTuningSlider(
                        label = stringResource(R.string.yellow),
                        value = yellowBrightness,
                        onChange = { value ->
                            if (canAdjustBrightness()) {
                                yellowBrightness = value.coerceIn(0, MAX_ROOT_BRIGHTNESS)
                            }
                        },
                        onFinished = {
                            VibrationUtil.vibrate(this@MainActivity, 40L)
                            if (canAdjustBrightness() && ledOn) applyCurrentLedState()
                        }
                    )
                    if (quadLed) {
                        FineTuningSlider(
                            label = stringResource(R.string.white2),
                            value = white2Brightness,
                            onChange = { value ->
                                if (canAdjustBrightness()) {
                                    white2Brightness = value.coerceIn(0, MAX_ROOT_BRIGHTNESS)
                                }
                            },
                            onFinished = {
                                VibrationUtil.vibrate(this@MainActivity, 40L)
                                if (canAdjustBrightness() && ledOn) applyCurrentLedState()
                            }
                        )
                        FineTuningSlider(
                            label = stringResource(R.string.yellow2),
                            value = yellow2Brightness,
                            onChange = { value ->
                                if (canAdjustBrightness()) {
                                    yellow2Brightness = value.coerceIn(0, MAX_ROOT_BRIGHTNESS)
                                }
                            },
                            onFinished = {
                                VibrationUtil.vibrate(this@MainActivity, 40L)
                                if (canAdjustBrightness() && ledOn) applyCurrentLedState()
                            }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun FineTuningSlider(
        label: String,
        value: Int,
        onChange: (Int) -> Unit,
        onFinished: () -> Unit
    ) {
        Column(modifier = Modifier.padding(top = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value.toString(),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Slider(
                value = value.toFloat(),
                onValueChange = { onChange(it.roundToInt()) },
                onValueChangeFinished = onFinished,
                valueRange = 0f..MAX_ROOT_BRIGHTNESS.toFloat(),
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    }

    @Composable
    private fun AdvancedScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 20.dp)
        ) {
            Text(
                text = stringResource(R.string.tab_advanced),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            if (!isRootAvailable) {
                InfoCard(text = stringResource(R.string.root_required))
                Spacer(Modifier.height(12.dp))
            }
            if (isRootAvailable) {
                SafetyCard()
                Spacer(Modifier.height(12.dp))
                QuadCard()
                Spacer(Modifier.height(12.dp))
            }
            CyclesCard()
            if (isRootAvailable) {
                Spacer(Modifier.height(12.dp))
                EyeDestroyerCard()
            }
        }
    }

    @Composable
    private fun InfoCard(text: String) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    @Composable
    private fun SafetyCard() {
        val warning = isBurnAware
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (warning) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.advanced_safety_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (warning) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(
                                R.string.safety_description,
                                MAX_BRIGHTNESS,
                                SAFE_BRIGHTNESS
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (warning) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = isBurnAware,
                        onCheckedChange = { updateBurnAware(it) }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.burn_awareness),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (warning) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (warning) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.safety_disabled_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun QuadCard() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.quad_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.quad_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = quadLed,
                    onCheckedChange = { updateQuadLed(it) }
                )
            }
        }
    }

    @Composable
    private fun CyclesCard() {
        val sliderColors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.cycles_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.cycles_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.delay),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.delay_value, cycleDelayMs),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Slider(
                    value = cycleDelayMs.toFloat(),
                    onValueChange = {
                        val value = it.roundToInt().coerceIn(50, 3000)
                        cycleDelayMs = value
                        cycleDelayValue = value
                    },
                    onValueChangeFinished = { VibrationUtil.vibrate(this@MainActivity, 30L) },
                    valueRange = 50f..3000f,
                    modifier = Modifier.fillMaxWidth(),
                    colors = sliderColors
                )
                if (isRootAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.cycle_brightness),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = alternateBrightness.toString(),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Slider(
                        value = alternateBrightness.toFloat(),
                        onValueChange = {
                            val value = it.roundToInt().coerceIn(1, MAX_ROOT_BRIGHTNESS)
                            alternateBrightness = value
                            alternateBrightnessValue = value
                        },
                        onValueChangeFinished = { VibrationUtil.vibrate(this@MainActivity, 30L) },
                        valueRange = 1f..MAX_ROOT_BRIGHTNESS.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = sliderColors
                    )
                    Spacer(Modifier.height(8.dp))
                    CycleControl(
                        title = stringResource(R.string.alternate_cycle),
                        startLabel = stringResource(R.string.alternate_start),
                        stopLabel = stringResource(R.string.alternate_stop),
                        active = activeCycle == Cycle.Alternate,
                        enabled = eyeCountdown == 0 && !eyePulseActive,
                        onStart = { startAlternateCycle() },
                        onStop = { stopCycle() }
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.cycle_root_only),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isRootAvailable || maxTorchLevel > 1) {
                    Spacer(Modifier.height(14.dp))
                    CycleControl(
                        title = stringResource(R.string.brightness_cycle),
                        startLabel = stringResource(R.string.brightness_cycle_start),
                        stopLabel = stringResource(R.string.brightness_cycle_stop),
                        active = activeCycle == Cycle.Brightness,
                        enabled = eyeCountdown == 0 && !eyePulseActive,
                        onStart = { startBrightnessCycle() },
                        onStop = { stopCycle() }
                    )
                } else {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.nonroot_cycle_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    @Composable
    private fun CycleControl(
        title: String,
        startLabel: String,
        stopLabel: String,
        active: Boolean,
        enabled: Boolean = true,
        onStart: () -> Unit,
        onStop: () -> Unit
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            if (active) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.cycle_running),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = if (active) onStop else onStart,
                enabled = active || enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (active) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (active) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
            ) {
                Text(text = if (active) stopLabel else startLabel)
            }
        }
    }

    @Composable
    private fun EyeDestroyerCard() {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.eye_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = stringResource(R.string.eye_subtitle),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.eye_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                when {
                    eyeCountdown > 0 -> {
                        Text(
                            text = stringResource(R.string.eye_countdown, eyeCountdown),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { cancelEyeDestroyer() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.eye_cancel))
                        }
                    }
                    eyePulseActive -> {
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Text(stringResource(R.string.eye_firing))
                        }
                    }
                    eyeCooldown > 0 -> {
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.eye_cooldown, eyeCooldown))
                        }
                    }
                    else -> {
                        Button(
                            onClick = { armEyeDestroyer() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.eye_arm),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun AboutScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 20.dp)
        ) {
            Text(
                text = stringResource(R.string.tab_about),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.about_version, appVersion),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    StatusRow(
                        text = stringResource(
                            if (isRootAvailable) {
                                R.string.about_root_available
                            } else {
                                R.string.about_root_unavailable
                            }
                        ),
                        positive = isRootAvailable
                    )
                    Spacer(Modifier.height(8.dp))
                    StatusRow(
                        text = stringResource(
                            if (isRootAvailable) {
                                R.string.about_mode_root
                            } else {
                                R.string.about_mode_non_root
                            }
                        ),
                        positive = true
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.about_language_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.about_language_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.about_donate_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.about_donate_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { openDonationPage() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Text(stringResource(R.string.buycoffe))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { openSupporters() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(stringResource(R.string.supporters))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.about_supporters_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    @Composable
    private fun StatusRow(text: String, positive: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (positive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                    )
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
