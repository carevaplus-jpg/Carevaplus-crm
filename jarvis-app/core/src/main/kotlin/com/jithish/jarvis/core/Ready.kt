package com.jithish.jarvis.core

/*
 * 4.1.0: a job goes on the moment the next thing can be pressed. Before, every step waited for the whole
 * screen to go quiet, and a page with anything moving on it never does. Now JARVIS looks for what it needs
 * next: once that is there and stands still, it goes. Only with nothing in mind does it wait for the page.
 */
object Ready {
    /** How long a step may take to show: [idle] when nothing changes at all, [most] when it keeps changing. */
    data class Limits(val idle: Long, val most: Long)

    fun limits(step: AgentStep?): Limits = when (step) {
        is AgentStep.OpenApp -> Limits(900, 3_000)
        is AgentStep.Type -> if (step.enter) Limits(650, 2_200) else Limits(260, 700)
        is AgentStep.Scroll -> Limits(320, 1_100)
        AgentStep.Back, AgentStep.Home -> Limits(500, 1_200)
        else -> Limits(520, 1_800)
    }

    /** What's on the screen and where. A blinking light or a turning wheel doesn't count as a change. */
    fun print(v: ScreenView): Int { var h = v.app.hashCode(); for (n in v.nodes) h = ((((((h * 31 + n.label.hashCode()) * 31 + n.viewId.hashCode()) * 31 + n.left) * 31 + n.top) * 31 + n.right) * 31 + n.bottom) * 31 + (if (n.checked == true) 1 else 0); return h }

    /** One thing and its place, to tell whether it still moves. */
    fun spot(n: UiNode) = "${n.label}|${n.viewId}|${n.left},${n.top},${n.right},${n.bottom}|${n.checked}"

    /** How long a page with nothing in mind must stand still before it's worth a thought. */
    const val STEADY = 170L
    /** Android gathers what changes on a page for a tenth of a second before it says so, and hands it on a moment later. */
    const val SAID = 150L
    /** A look that takes longer than this is a slow one; [cost] is how long they have been taking. */
    const val SLOW = 110f
    @Volatile internal var cost = 0f
    /** A page that has said nothing for this long has mostly come to rest. */
    private const val REST = 120L
    /** What was planned for isn't there and the page stands still: it isn't coming. */
    const val GIVE_UP = 420L

    /**
     * Looks until it can go on, and brings back the last look. [aim] gives what's wanted next when it's on a screen,
     * null when it isn't; without it, any page that stands still will do. [cut]: the owner has stepped in.
     */
    suspend fun wait(step: AgentStep?, before: ScreenView, aim: ((ScreenView) -> UiNode?)?, glance: suspend () -> ScreenView, clock: () -> Long, cut: () -> Boolean = { false }, gap: Long = 35, /** When the phone last said that something on the screen changed, by [clock]; null when nobody says so. */ moved: (() -> Long)? = null, /** When the step began, by [clock]. */ since: Long = clock()): ScreenView {
        val from = clock(); val lim = limits(step); val was = print(before)
        var last = 0; var stood = from; var where: String? = null; var v = before
        // Reading the page takes time from the app that is drawing it. On a phone where a look is slow, there are fewer of them and more patience.
        var dear = 0L; var read = from; var first = true
        // Where a look is slow, looking at a page that is still on its way only holds it up. So a look waits for word that the page has changed and come to rest.
        val costly = moved != null && cost > SLOW
        if (costly) while (!cut() && moved!!() < since && clock() - from < lim.idle) kotlinx.coroutines.delay(20)
        while (true) {
            if (costly) { val at = clock(); while (!cut() && clock() - moved!!() < REST && clock() - at < 600) kotlinx.coroutines.delay(20) }
            val restless = moved == null || clock() - moved() < SAID
            if (!costly || !first) kotlinx.coroutines.delay(if (restless) maxOf(gap, minOf(dear, 260)) else gap)
            first = false; val asked = clock(); val old = v; val said = moved?.invoke() ?: 0L
            // The page had changed and was at rest before this look began. Where looks are slow, that has to do.
            val rested = costly && said >= since && asked - said >= REST
            if (cut()) return v
            v = try { glance() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ScreenView("", emptyList()) }; val now = clock(); val took = now - from; if (v !== old) { read = asked; cost += ((now - asked).coerceAtMost(2_000) - cost) * 0.3f }
            dear = maxOf(dear * 3 / 4, now - asked); val idle = minOf(lim.idle + dear * 3, lim.most + dear * 2); val most = (if (v.loading) lim.most * 2 else lim.most) + dear * 4
            // Between two screens there's a moment with nothing on it.
            if (v.nodes.isEmpty() || v.app.isBlank()) { last = 0; stood = now; where = null; if (took >= most) return v; continue }
            val p = print(v); if (p != last) { stood = now; last = p }
            // Nothing has changed since this page was read, and the phone would have said so by now: it stands still, and once is enough.
            val calm = rested || moved != null && moved() < read && now - read >= SAID
            val changed = p != was; val still = if (calm) maxOf(now - stood, now - maxOf(if (rested) said else moved!!(), from)) else now - stood
            val spot = aim?.invoke(v)?.let(::spot)
            if (took >= most || !changed && took >= idle) return v
            // The thing itself, in the same place twice, on a page that has moved on since the last step.
            if (spot != null && (spot == where || calm) && changed) return v
            where = spot
            if (changed && !v.loading && spot == null && still >= (if (aim == null) STEADY else GIVE_UP)) return v
        }
    }
}
