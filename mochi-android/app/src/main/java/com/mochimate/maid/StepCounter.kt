package com.mochimate.maid

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import java.time.LocalDate

/**
 * 歩数をメイドアプリが自分で数える(スマホの歩数センサー。ほかのアプリはいらない)。
 * センサーは「スマホを起動してからの合計歩数」を出すので、前回との差を今日の歩数に足していく。
 * ホーム画面のメイドさん(ずっと動いているサービス)が見張る。電池のため、まとめて受け取る。
 */
object StepCounter {
    const val REQUEST = 7303

    fun hasSensor(c: Context) = c.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun granted(c: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun request(a: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) a.requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), REQUEST)
    }

    /** 今日の歩数 */
    fun today(c: Context): Long {
        val p = Prefs(c)
        return if (p.stepsDate == LocalDate.now().toString()) p.stepsToday else 0L
    }

    /** その日の歩数(記録がなければ null) */
    fun on(c: Context, d: LocalDate): Long? {
        if (d == LocalDate.now()) return today(c).takeIf { it > 0 }
        val p = Prefs(c)
        if (p.stepsDate == d.toString() && p.stepsToday > 0) return p.stepsToday
        val sp = c.getSharedPreferences("mochi_steps_hist", Context.MODE_PRIVATE)
        return if (sp.contains(d.toString())) sp.getLong(d.toString(), 0L) else null
    }

    private var listener: SensorEventListener? = null

    /** 見張りを始める(サービスから)。許可がない・センサーがない時は何もしない */
    fun start(c: Context) {
        if (listener != null || !granted(c)) return
        val sm = c.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        val app = c.applicationContext
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) = add(app, e.values[0])
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        // 1分ぶんまとめて受け取る(電池にやさしい)。センサー自体はずっと数えているので取りこぼさない
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000)
        listener = l
    }

    fun stop(c: Context) {
        val l = listener ?: return
        c.getSystemService(SensorManager::class.java)?.unregisterListener(l)
        listener = null
    }

    internal fun add(c: Context, value: Float) {
        val p = Prefs(c)
        val today = LocalDate.now().toString()
        val last = p.stepsSensorLast
        // 前回より小さい = スマホを再起動した(センサーが 0 から数え直し)
        val delta = when {
            last < 0f -> 0f
            value >= last -> value - last
            else -> value
        }.toLong().coerceAtMost(30_000) // 何日も止まっていた時などの、ありえない大きさは捨てる
        if (p.stepsDate != today) {
            // 前の日の歩数を残しておく(気づき用。60日ぶん)
            if (!p.stepsDate.isNullOrBlank() && p.stepsToday > 0) {
                val sp = c.getSharedPreferences("mochi_steps_hist", Context.MODE_PRIVATE)
                val e = sp.edit().putLong(p.stepsDate!!, p.stepsToday)
                val old = LocalDate.now().minusDays(60).toString()
                sp.all.keys.filter { it < old }.forEach { e.remove(it) }
                e.apply()
            }
            p.stepsDate = today; p.stepsToday = 0L
        }
        p.stepsToday = p.stepsToday + delta
        p.stepsSensorLast = value
    }
}
