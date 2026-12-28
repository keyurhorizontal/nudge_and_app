package app.nudge.data

import android.content.Context
import app.nudge.domain.DEFAULT_TEMPLATE
import app.nudge.domain.RepeatRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class AppSettings(
    val template: String = DEFAULT_TEMPLATE,
    val countryCode: String = "+966",
    val laterMin: Int = 15,
    val theme: Int = 0,               // 0 system, 1 light, 2 dark
    val smart: Boolean = true,
    val workMask: Int = RepeatRule.SUN_THU,
    val weekendMask: Int = RepeatRule.FRI_SAT,
    val reRing: Int = 1,              // 0 off, 1 once, 2 every 10 min until done (max 6)
    val quick: String = app.nudge.domain.Quick.DEFAULT, // editor quick-pick chips, see Quick
    val tone: String = app.nudge.notify.Tones.DEFAULT, // default reminder tone, see Tones
    val vibrate: Int = 1,             // 0 off, 1 short, 2 long
)

/** Small settings in SharedPreferences "nudge" (included in Android Auto Backup). */
class SettingsStore private constructor(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("nudge", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(read())
    val flow: StateFlow<AppSettings> = _flow
    val current get() = _flow.value

    private fun read() = AppSettings(
        template = sp.getString("tpl", DEFAULT_TEMPLATE) ?: DEFAULT_TEMPLATE,
        countryCode = sp.getString("cc", "+966") ?: "+966",
        laterMin = sp.getInt("later", 15),
        theme = sp.getInt("theme", 0),
        smart = sp.getBoolean("smart", true),
        workMask = sp.getInt("work", RepeatRule.SUN_THU),
        weekendMask = sp.getInt("weekend", RepeatRule.FRI_SAT),
        reRing = sp.getInt("rering", 1),
        quick = sp.getString("quick", null) ?: app.nudge.domain.Quick.DEFAULT,
        tone = sp.getString("tone", null) ?: app.nudge.notify.Tones.DEFAULT,
        vibrate = sp.getInt("vib", 1),
    )

    fun save(s: AppSettings) {
        sp.edit().putString("tpl", s.template).putString("cc", s.countryCode).putInt("later", s.laterMin)
            .putInt("theme", s.theme).putBoolean("smart", s.smart).putInt("work", s.workMask).putInt("weekend", s.weekendMask).putInt("rering", s.reRing).putString("quick", s.quick)
            .putString("tone", s.tone).putInt("vib", s.vibrate).apply()
        _flow.value = s
    }

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) { sp.edit().putBoolean("onboarded", v).apply() }

    var batteryHintHidden: Boolean
        get() = sp.getBoolean("batteryHint", false)
        set(v) { sp.edit().putBoolean("batteryHint", v).apply() }

    /** Snooze habit: after 3 picks of the same length it becomes the one-tap "Later". */
    fun recordSnooze(min: Int) {
        val k = "snz_$min"
        val c = sp.getInt(k, 0) + 1
        sp.edit().putInt(k, c).apply()
        val best = SNOOZES.maxByOrNull { sp.getInt("snz_$it", 0) } ?: return
        if (sp.getInt("snz_$best", 0) >= 3 && best != current.laterMin) save(current.copy(laterMin = best))
    }

    companion object {
        val SNOOZES = listOf(10, 15, 30, 60)
        @Volatile private var inst: SettingsStore? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: SettingsStore(ctx).also { inst = it } }
    }
}
