package com.gezgin.warmup

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.random.Random

class WarmupService : AccessibilityService() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var job: Job? = null

    // ---- Apni comments yahan daalo (30-50 alag alag) ----
    private val comments = listOf(
        "Nice one 👌", "Bohat khoob!", "Love this", "Great video 🔥",
        "Mast hai", "Well done", "Zabardast 👏"
    )

    private val maxLikesPerDay = 60
    private val maxCommentsPerDay = 8
    private val sessionMinutes = 15

    data class Cfg(val like: Double, val comment: Double, val watchMin: Long, val watchMax: Long)

    // Warm-up: pehle 3 din halka, din 4-7 thora zyada, phir poora
    private fun cfgFor(pkg: String): Cfg {
        val base = when (pkg) {
            TIKTOK -> Cfg(0.25, 0.04, 4000, 15000)
            YOUTUBE -> Cfg(0.25, 0.04, 5000, 20000)
            else -> Cfg(0.35, 0.02, 2500, 8000)
        }
        return when (dayNumber()) {
            in 1..3 -> base.copy(like = 0.10, comment = 0.0)
            in 4..7 -> base.copy(like = base.like * 0.8, comment = base.comment * 0.5)
            else -> base
        }
    }

    override fun onServiceConnected() { startLoop() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() { job?.cancel() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun startLoop() {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                val end = System.currentTimeMillis() + sessionMinutes * 60_000L
                while (System.currentTimeMillis() < end && isActive) {
                    val pkg = rootInActiveWindow?.packageName?.toString()
                    if (pkg == null || pkg !in TARGETS) { delay(3000); continue }

                    val cfg = cfgFor(pkg)
                    delay(Random.nextLong(cfg.watchMin, cfg.watchMax))

                    if (Random.nextDouble() < cfg.like && likesToday() < maxLikesPerDay) {
                        if (doLike(pkg)) bump("likes")
                        delay(Random.nextLong(800, 2000))
                    }
                    if (Random.nextDouble() < cfg.comment && commentsToday() < maxCommentsPerDay) {
                        if (doComment()) bump("comments")
                        delay(Random.nextLong(1500, 3000))
                    }
                    swipeUp(pkg)
                }
                delay(Random.nextLong(20, 60) * 60_000L) // session ke baad aaram
            }
        }
    }

    // ---------- Gestures ----------
    private fun swipeUp(pkg: String) {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f + Random.nextInt(-80, 80)
        val (a, b) = if (pkg == FACEBOOK) Pair(0.70, 0.30) else Pair(0.78, 0.22)
        val y1 = m.heightPixels * (a + Random.nextDouble(-0.04, 0.04)).toFloat()
        val y2 = m.heightPixels * (b + Random.nextDouble(-0.04, 0.04)).toFloat()
        val p = Path().apply { moveTo(x, y1); lineTo(x + Random.nextInt(-30, 30), y2) }
        dispatch(p, Random.nextLong(200, 450))
    }

    private fun doLike(pkg: String): Boolean {
        return when (pkg) {
            TIKTOK -> {
                val m = resources.displayMetrics
                val x = m.widthPixels / 2f + Random.nextInt(-60, 60)
                val y = m.heightPixels / 2f + Random.nextInt(-100, 100)
                val p = Path().apply { moveTo(x, y) }
                dispatch(p, 50)
                Thread.sleep(90)
                dispatch(p, 50)
                true
            }
            YOUTUBE -> clickWhere { d, t -> d.startsWith("like") || t == "like" }
            else -> clickWhere { d, t -> d == "like" || t == "like" }
        }
    }

    private fun doComment(): Boolean {
        if (!clickWhere { d, t -> d.contains("comment") || t.contains("comment") }) return false
        Thread.sleep(1800)
        val root = rootInActiveWindow ?: return false
        val input = findNode(root) { it.isEditable } ?: run {
            performGlobalAction(GLOBAL_ACTION_BACK); return false
        }
        input.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                comments.random()
            )
        }
        input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        Thread.sleep(1200)
        val sent = clickWhere { d, t ->
            d == "post" || d == "send" || d == "comment" || t == "post" || t == "send"
        }
        Thread.sleep(1500)
        performGlobalAction(GLOBAL_ACTION_BACK)
        return sent
    }

    // ---------- Helpers ----------
    private fun dispatch(path: Path, dur: Long) {
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, dur)).build()
        dispatchGesture(g, null, null)
    }

    // d = contentDescription (lowercase), t = text (lowercase)
    private fun clickWhere(match: (String, String) -> Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val node = findNode(root) {
            it.isVisibleToUser && match(
                it.contentDescription?.toString()?.trim()?.lowercase() ?: "",
                it.text?.toString()?.trim()?.lowercase() ?: ""
            )
        } ?: return false
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
    }

    private fun findNode(
        n: AccessibilityNodeInfo,
        ok: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (ok(n)) return n
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            findNode(c, ok)?.let { return it }
        }
        return null
    }

    // ---------- Counters & warm-up din ----------
    private val prefs by lazy { getSharedPreferences("warmup", MODE_PRIVATE) }
    private fun key(k: String) = "$k-${LocalDate.now()}"
    private fun likesToday() = prefs.getInt(key("likes"), 0)
    private fun commentsToday() = prefs.getInt(key("comments"), 0)
    private fun bump(k: String) =
        prefs.edit().putInt(key(k), prefs.getInt(key(k), 0) + 1).apply()

    private fun dayNumber(): Int {
        val saved = prefs.getString("start", null)
        val start = if (saved == null) {
            val today = LocalDate.now()
            prefs.edit().putString("start", today.toString()).apply()
            today
        } else LocalDate.parse(saved)
        return ChronoUnit.DAYS.between(start, LocalDate.now()).toInt() + 1
    }

    companion object {
        const val TIKTOK = "com.zhiliaoapp.musically"
        const val YOUTUBE = "com.google.android.youtube"
        const val FACEBOOK = "com.facebook.katana"
        val TARGETS = setOf(TIKTOK, YOUTUBE, FACEBOOK)
    }
}
