package com.mochimate.maid

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread

/**
 * Health Connect(Android の健康データの置き場)から、体重と歩数を読む。読むだけで、書きこまない。
 * 体重計のアプリ(タニタ・オムロンなど)や Samsung Health が Health Connect に入れたデータを使える。
 * データはスマホの中だけでやりとりし、外には送らない。
 */
object HealthSync {
    const val REQUEST = 7302
    val PERMISSIONS = setOf(
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
    )
    private val main = Handler(Looper.getMainLooper())

    fun available(c: Context) =
        runCatching { HealthConnectClient.getSdkStatus(c) == HealthConnectClient.SDK_AVAILABLE }.getOrDefault(false)

    /** 許可をもらう画面を開く(結果は onResult へ) */
    fun request(a: Activity) {
        if (!available(a)) {
            // 古い Android では Health Connect アプリが必要
            runCatching {
                a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.google.android.apps.healthdata")))
            }
            return
        }
        val i = PermissionController.createRequestPermissionResultContract().createIntent(a, PERMISSIONS)
        runCatching { a.startActivityForResult(i, REQUEST) }
    }

    /** 許可の結果。自分のものなら true */
    fun onResult(a: Activity, requestCode: Int, resultCode: Int, data: Intent?, done: () -> Unit): Boolean {
        if (requestCode != REQUEST) return false
        val granted = PermissionController.createRequestPermissionResultContract().parseResult(resultCode, data)
        Prefs(a).healthLinked = granted.isNotEmpty()
        if (granted.isNotEmpty()) sync(a) { done() } else done()
        return true
    }

    /** 体重(30日分)と今日の歩数を読んで、アプリに入れる。何か変わったら changed() */
    fun sync(c: Context, changed: () -> Unit) {
        val p = Prefs(c)
        if (!p.healthLinked || !available(c)) return
        val app = c.applicationContext
        thread {
            var diff = false
            runCatching {
                runBlocking {
                    val client = HealthConnectClient.getOrCreate(app)
                    val granted = client.permissionController.getGrantedPermissions()
                    if (granted.isEmpty()) { p.healthLinked = false; diff = true; return@runBlocking }
                    val zone = ZoneId.systemDefault()
                    val today = LocalDate.now()
                    if (HealthPermission.getReadPermission(WeightRecord::class) in granted) {
                        val from = today.minusDays(30).atStartOfDay(zone).toInstant()
                        val res = client.readRecords(ReadRecordsRequest(WeightRecord::class, TimeRangeFilter.after(from)))
                        val store = WeightStore(app)
                        val have = store.all().toMap()
                        // その日のいちばん新しい値を使う
                        res.records.groupBy { it.time.atZone(zone).toLocalDate() }.forEach { (day, recs) ->
                            val kg = Math.round(recs.maxBy { it.time }.weight.inKilograms * 10) / 10.0
                            if (have[day] != kg) { store.set(day, kg); diff = true }
                        }
                    }
                    if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
                        val start = today.atStartOfDay(zone).toInstant()
                        val end = today.plusDays(1).atStartOfDay(zone).toInstant()
                        val agg = client.aggregate(AggregateRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, end)))
                        val steps = agg[StepsRecord.COUNT_TOTAL] ?: 0L
                        if (p.stepsDate != today.toString() || p.stepsToday != steps) {
                            p.stepsDate = today.toString(); p.stepsToday = steps; diff = true
                        }
                    }
                }
            }.onFailure { android.util.Log.w("HealthSync", "sync failed", it) }
            if (diff) main.post(changed)
        }
    }

    /** 今日の歩数(読めていなければ null) */
    fun todaySteps(c: Context): Long? {
        val p = Prefs(c)
        return if (p.healthLinked && p.stepsDate == LocalDate.now().toString()) p.stepsToday else null
    }
}
