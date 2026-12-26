package com.jithish.jarvis.services

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.jithish.jarvis.core.Translit
import kotlinx.coroutines.delay

/*
 * 3.0.0: the few things JARVIS does so often by hand that it knows them by heart: pressing Send in a
 * chat it just opened, flipping a switch in quick settings, and answering a message from its
 * notification. Each one looks afterwards, so "sent" and "on" are only said when they're true.
 */

private fun AccessibilityNodeInfo.words() = listOfNotNull(text, contentDescription, if (Build.VERSION.SDK_INT >= 30) stateDescription else null).joinToString(" ").trim()

private fun walk(root: AccessibilityNodeInfo?, max: Int = 900, visit: (AccessibilityNodeInfo) -> Boolean) {
    val todo = ArrayDeque<AccessibilityNodeInfo>(); root?.let { todo += it }; var n = 0
    while (todo.isNotEmpty() && n++ < max) { val x = todo.removeFirst(); if (visit(x)) return; for (i in 0 until x.childCount) x.getChild(i)?.let { todo += it } }
}

/** The same, but only what's in view: a panel's other pages and rows are left out, so the end of a big page is reached. */
private fun walkSeen(root: AccessibilityNodeInfo?, max: Int = 2_500, visit: (AccessibilityNodeInfo) -> Boolean): Int {
    val todo = ArrayDeque<AccessibilityNodeInfo>(); root?.let { todo += it }; var n = 0
    while (todo.isNotEmpty() && n++ < max) { val x = todo.removeFirst(); if (x !== root && !x.isVisibleToUser) continue; if (visit(x)) return n; for (i in 0 until x.childCount) x.getChild(i)?.let { todo += it } }
    return n
}

private fun AccessibilityNodeInfo.press(): Boolean { var t: AccessibilityNodeInfo? = this; while (t != null && !t.isClickable) t = t.parent; return t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }

enum class Sent { Yes, NoButton, NotThere, Unsure }

internal val sendWord = Regex("""^(?:send|send sms|send message|send mms|encrypted message send|send encrypted message|அனுப்பு|அனுப்புக|செய்தியை அனுப்பு)\b.*""", RegexOption.IGNORE_CASE)
internal val sendId = Regex("""(?:^|[:/_])(?:send|send_button|conversation_entry_action_button|compose_message_send|send_message_button[\w]*)$""", RegexOption.IGNORE_CASE)

/** Waits for the chat to open with [text] in its box, presses Send, and checks that the box let go of it. */
suspend fun JarvisAccessibility.pressSend(packages: List<String>, text: String): Sent {
    val head = text.trim().take(24)
    fun box(): AccessibilityNodeInfo? { var hit: AccessibilityNodeInfo? = null; walk(rootInActiveWindow) { n -> if (n.isEditable && n.isVisibleToUser && n.text?.contains(head) == true) { hit = n; true } else false }; return hit }
    fun here() = rootInActiveWindow?.packageName?.toString() in packages
    var waited = 0
    while (waited < 9000 && !(here() && box() != null)) {
        // "Continue to chat" and the like stand in the way now and then.
        if (here()) walk(rootInActiveWindow) { n -> if (n.isVisibleToUser && Regex("""^(continue to chat|continue|not now|allow later)$""", RegexOption.IGNORE_CASE).matches(n.text?.toString()?.trim().orEmpty())) { n.press(); true } else false }
        delay(90); waited += 90
    }
    if (!here()) return Sent.NotThere
    if (box() == null) return Sent.NotThere
    repeat(3) {
        var button: AccessibilityNodeInfo? = null
        walk(rootInActiveWindow) { n -> if (n.isVisibleToUser && n.isEnabled && !n.isEditable && (sendId.containsMatchIn(n.viewIdResourceName.orEmpty()) || sendWord.matches(n.contentDescription?.toString()?.trim().orEmpty()) || sendWord.matches(n.text?.toString()?.trim().orEmpty()))) { button = n; true } else false }
        val b = button
        if (b == null) { delay(300); return@repeat }
        pointAt(b)
        if (!b.press()) { val r = Rect().also { b.getBoundsInScreen(it) }; tapAt(r.exactCenterX(), r.exactCenterY()) }
        var t = 0
        while (t < 3000) { delay(80); t += 80; if (box() == null) return Sent.Yes }
        return Sent.Unsure
    }
    return Sent.NoButton
}

enum class Flip { Done, Already, NotFound, Stuck }

/** A window's things, fetched together where Android can: one ask instead of one for each thing. */
private fun android.view.accessibility.AccessibilityWindowInfo.top(): AccessibilityNodeInfo? =
    if (Build.VERSION.SDK_INT >= 33) getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_BREADTH_FIRST) else root

/** Opens quick settings, finds the tile, flips it only if it isn't already as wanted, and looks again. */
suspend fun JarvisAccessibility.flipTile(names: List<Regex>, on: Boolean): Flip {
    if (!performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) return Flip.NotFound
    // By its own name only: with airplane mode on, the Internet tile reads "Internet, Airplane mode" and isn't the one.
    fun called(n: AccessibilityNodeInfo) = listOfNotNull(n.contentDescription, n.text).any { t -> val own = t.split(',', ';', '\n').first(); names.any { it.containsMatchIn(own) } }
    var tiles = 0; var saw = 0; var named = 0; var bare = 0
    fun find(): AccessibilityNodeInfo? {
        var hit: AccessibilityNodeInfo? = null; tiles = 0; saw = 0; named = 0; bare = 0
        // JARVIS's own panel says "Airplane mode on" too, so its windows are left out.
        for (w in windows.filter { it.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }) if (hit == null) saw += walkSeen(w.top()) { n -> if (n.isClickable && n.className?.toString()?.contains("Switch") == true) tiles++; val s = n.words(); if (s.length in 2..90 && called(n)) { named++; var c: AccessibilityNodeInfo? = n; while (c != null && !c.isClickable) c = c.parent; if (c != null && n.isVisibleToUser) { hit = c; true } else { bare++; false } } else false }
        return hit
    }
    /** On, off, or not said. */
    fun state(n: AccessibilityNodeInfo): Boolean? {
        var out: Boolean? = null
        walk(n, 40) { x ->
            if (x.isCheckable) { out = x.isChecked; return@walk true }
            val s = x.words()
            when { Regex("""\b(off|turned off|disabled|unavailable|inactive)\b|ஆஃப்|முடக்க""", RegexOption.IGNORE_CASE).containsMatchIn(s) -> { out = false; true }
                Regex("""\b(on|turned on|enabled|active|connected)\b|ஆன்|இயக்க""", RegexOption.IGNORE_CASE).containsMatchIn(s) -> { out = true; true }
                else -> false }
        }
        return out
    }
    suspend fun close() { performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); delay(250); performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); delay(200) }
    // As soon as the tile is there and still, not after a fixed wait.
    // The panel's own pages have to be in before "it isn't here" means anything: a busy phone opens it slowly.
    fun pages() = tiles >= 3 || windows.any { w -> var hit = false; walkSeen(w.root) { n -> hit = n.isVisibleToUser && Regex("tile_page|qs_pager|quick_settings_panel|:id/pager", RegexOption.IGNORE_CASE).containsMatchIn(n.viewIdResourceName.orEmpty()); hit }; hit }
    fun note(where: String) = android.util.Log.i("JarvisSwitch", "$where: $tiles tiles, $saw things, named $named, unreachable $bare")
    var tile = find(); var waited = 0; var there = 0
    while (tile == null && waited < 3000 && there < 700) { delay(90); waited += 90; tile = find(); if (tile == null && pages()) there += 90 }
    delay(160); tile = find() ?: tile; var pages = 0; var back = false; var turned = false; var again = false
    if (tile == null) note("first page, $waited ms")
    while (tile == null && pages++ < 9) {
        var moved = false
        for (w in windows) walk(w.root) { n -> if (n.isScrollable && n.isVisibleToUser && Regex("""page|tile|qs|grid|recycler""", RegexOption.IGNORE_CASE).containsMatchIn(n.viewIdResourceName.orEmpty() + n.className) && n.performAction(if (back) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { moved = true; true } else false }
        // The panel can open on any of its pages, so the ones before are looked at too.
        if (!moved) {
            if (!back) { back = true; continue }
            // No page to turn at all: only the small panel over the notifications came down. Asked once more, Android opens it whole.
            if (turned || again || !performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) break
            again = true; back = false; var w = 0; while (w < 900) { delay(90); w += 90; tile = find(); if (tile != null && w > 300) break }
            if (tile == null) note("opened whole"); continue
        }
        turned = true
        delay(120); tile = find(); var w = 0; while (tile == null && w < 500) { delay(80); w += 80; tile = find() }
        if (tile == null) note(if (back) "a page back" else "a page on")
    }
    if (tile == null) { close(); return Flip.NotFound }
    if (state(tile) == on) { close(); return Flip.Already }
    pointAt(tile); tile.press(); var t = 0
    while (t < 4000) { delay(120); t += 120; val now = find() ?: break; if (state(now) == on) { close(); return Flip.Done } }
    val end = find()?.let(::state); close()
    return if (end == on) Flip.Done else Flip.Stuck
}

/**
 * Answers a message right in its notification, when the person's own chat is waiting there.
 * Works with the phone locked, needs no Screen access, and opens nothing.
 */
fun NotificationReader.answer(name: String, text: String, appPackages: List<String>): String? {
    val all = runCatching { activeNotifications.orEmpty() }.getOrDefault(emptyArray())
    for (sbn in all.sortedByDescending { it.postTime }) {
        if (appPackages.isNotEmpty() && sbn.packageName !in appPackages) continue
        val n = sbn.notification
        if (n.category == Notification.CATEGORY_CALL || (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) continue
        val x = n.extras
        // A group's notification answers the whole group, so it's never used for one person.
        if (Build.VERSION.SDK_INT >= 28 && x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) continue
        val title = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString() ?: x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        if (Regex("""[:@]| \(\d+""").containsMatchIn(title) || Translit.match(name, title) < 90) continue
        for (a in n.actions.orEmpty()) {
            val inputs = a.remoteInputs ?: continue
            val free = inputs.firstOrNull { it.allowFreeFormInput } ?: continue
            val fill = Intent(); val b = Bundle(); b.putCharSequence(free.resultKey, text)
            RemoteInput.addResultsToIntent(inputs, fill, b)
            if (runCatching { a.actionIntent.send(this, 0, fill) }.isSuccess) return runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault("the app")
        }
    }
    return null
}
