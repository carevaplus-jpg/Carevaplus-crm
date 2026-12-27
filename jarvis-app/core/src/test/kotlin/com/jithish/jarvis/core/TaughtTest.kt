package com.jithish.jarvis.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 3.1.0: shown once, done again; and never a password, PIN, code or card number kept. */
class TaughtTest {
    private var t = 0L
    private fun watcher() = Watcher(now = { t })
    private fun Watcher.after(ms: Long = 5_000) = apply { t += ms }
    private val shop = "in.shop.app"
    private fun m(label: String = "", id: String = "", kind: String = "", y: Float = 0.5f, only: Boolean = id.isNotEmpty()) = Mark(id, label, kind, 0.5f, y, only)

    @Test fun theWordsForTeaching() {
        for ((s, n) in listOf("Watch me pay the EB bill" to "pay the EB bill", "Jarvis, let me show you how to send the daily report" to "send the daily report", "I'll teach you to post the photo" to "post the photo", "learn how to book a cylinder" to "book a cylinder", "EB bill katturadhu eppadi nu kaaturen" to "EB bill katturadhu", "naan daily report anuppuradhu pandratha paaru" to "daily report anuppuradhu", "watch me" to "", "watch and learn" to "", "நான் செய்றதை பாரு" to "")) assertEquals(n, Teach.start(s), s)
        for (s in listOf("watch a movie", "show me the photo", "what did you learn today", "watch me on YouTube", "learn about space")) assertNull(Teach.start(s), s)
        for (s in listOf("done", "that's it", "Jarvis, I'm done", "mudinjidhu", "முடிஞ்சது", "avlo dhaan")) assertTrue(Teach.done(s), s); assertTrue(Teach.cancelled("don't learn this")); assertFalse(Teach.done("done with work for the day"))
    }

    @Test fun keepsTheStepsInOrder() {
        val w = watcher()
        w.screen("com.sec.android.app.launcher", "One UI Home", listOf("Shop", "Phone")); w.after().tap("com.sec.android.app.launcher", m("Shop"))
        w.screen(shop, "Shop", listOf("Search", "Orders", "Cart")); w.after().tap(shop, m("Search", "$shop:id/search_box", "field"))
        for (part in listOf("s", "so", "soap")) w.type(shop, m("Search", "$shop:id/search_box", "field"), part, false)
        w.after(500).tap(shop, m("Go", "$shop:id/go")); w.after(800).screen(shop, "Shop", listOf("Results", "Filter", "Sort"))
        w.after().tap(shop, m("Kojic soap 100 g")); w.after().screen("com.google.android.inputmethod.latin", "Gboard", listOf("q", "w")); w.tap("com.jithish.jarvis", m("Done"))
        val j = assertNotNull(w.finish("order soap", 1)); assertEquals(listOf("Open Shop", "Type “soap” in Search", "Tap “Go”", "Tap “Kojic soap 100 g”"), j.lines()); assertEquals("Order soap", j.name)
        assertNull(watcher().apply { screen("com.sec.android.app.launcher", "Home", emptyList()) }.finish("x y z", 1))
    }

    @Test fun neverKeepsASecret() {
        val w = watcher(); w.screen(shop, "Shop", listOf("Sign in", "Help"))
        w.type(shop, m("Phone number", "a", "field"), "9000000001", false); w.type(shop, m("Password", "b", "field"), "hunter2!", true)
        w.type(shop, m("Enter OTP", "c", "field"), "482913", false); w.after().tap(shop, m("Continue"))
        w.type(shop, m("", "d", "field"), "4829", false); w.type(shop, m("Card number", "e", "field"), "4111 1111 1111 1111", false); w.type(shop, m("Name on it", "e2", "field"), "4111111111111111", false); w.type(shop, m("CVV", "f", "field"), "123", false)
        for ((i, k) in listOf("7", "3", "8").withIndex()) w.type(shop, m("", "box$i", "field"), k, false)
        for (k in listOf("1", "9", "4", "7")) w.tap(shop, m(k, "$shop:id/key$k")); w.after().tap(shop, m("Finish"))
        val all = TaughtBook().apply { add(w.finish("sign in to the shop", 1)!!) }.toJson()
        for (s in listOf("hunter2", "482913", "4829", "4111", "123", "key1", "1947", "box")) assertFalse(s in all, s)
        assertContains(all, "9000000001"); assertContains(all, "type your password"); assertTrue(w.hid)
        // A bank's app isn't watched at all, and a calculator's numbers are its whole point.
        val b = watcher(); b.screen("com.sbi.lotusintouch", "YONO", listOf("Balance", "Pay now")); b.tap("com.sbi.lotusintouch", m("Balance")); b.type("com.sbi.lotusintouch", m("Remark"), "rent", false); b.after().screen("com.calculator2", "Calculator", listOf("Clear", "Equals")); b.tap("com.calculator2", m("7"))
        assertEquals(listOf("Open YONO", "You: your part in YONO", "Open Calculator", "Tap “7”"), b.finish("bank and sum", 1)!!.lines())
    }

    @Test fun anAmountIsAskedEachTimeAndNumbersWithAReasonAreFine() {
        val w = watcher(); w.screen(shop, "Shop", listOf("Bills", "Help")); w.type(shop, m("Consumer number", "a", "field"), "0412345678901", false); w.type(shop, m("Amount", "b", "field"), "5", false); w.type(shop, m("Amount", "b", "field"), "500", false); w.type(shop, m("PIN code", "c", "field"), "636001", false)
        val j = w.finish("pay the EB bill", 1)!!; assertEquals(listOf("Amount"), j.asks); assertEquals(listOf("Open Shop", "Type “0412345678901” in Consumer number", "Type the amount (I ask you each time)", "Type “636001” in PIN code"), j.lines())
    }

    @Test fun noticesGoingBackAndPagesItCouldNotSeeOpened() {
        val w = watcher(); val a = listOf("Chats", "Calls", "Status"); val b = listOf("Profile", "Media", "Mute")
        w.screen(shop, "Shop", a); w.after().tap(shop, m("Ravi")); w.after(500).screen(shop, "Shop", b); w.after().screen(shop, "Shop", a); w.after().screen(shop, "Shop", listOf("Camera", "Gallery", "Document")); w.after().tap(shop, m("Gallery"))
        assertEquals(listOf("Open Shop", "Tap “Ravi”", "Go back", "Get to the page with “Camera” and “Gallery”", "Tap “Gallery”"), w.finish("send a photo", 1)!!.lines())
    }

    @Test fun findsAJobByItsName() {
        val b = TaughtBook(); b.add(TaughtJob(1, "Pay the EB bill", listOf(JobStep("open", "Shop", shop)), 0)); b.add(TaughtJob(2, "Daily report anuppu", listOf(JobStep("open", "Shop", shop)), 0))
        for (s in listOf("pay the EB bill", "Jarvis, pay my EB bill please", "do the EB bill pay job", "EB bill pay pannu")) assertEquals(1, b.find(s)?.id, s); assertEquals(2, b.find("daily report anuppu")?.id); assertEquals(2, b.find("டெய்லி ரிப்போர்ட் அனுப்பு")?.id)
        for (s in listOf("pay the water bill", "did I pay the EB bill in July", "bill")) assertNull(b.find(s), s); assertEquals(1, b.named("pay the electricity EB bill")?.id)
        assertFalse(b.rename(1, "stop")); assertTrue(b.rename(1, "Pay current bill")); assertEquals(1, b.find("pay the current bill")?.id); b.dropStep(1, 0); assertEquals(1, b.all.first { it.id == 1L }.steps.size)
        assertEquals(b.all, TaughtBook.fromJson(b.toJson()).all); assertTrue(TaughtBook.fromJson("{").all.isEmpty())
    }

    // A small make-believe phone.
    private class Phone(val pages: Map<String, List<UiNode>>, var at: String, val go: Map<String, String>) {
        val did = mutableListOf<String>(); var app = "in.shop.app"
        fun view() = ScreenView(app, pages[at]!!)
        fun act(s: AgentStep, v: ScreenView): String { val l = (s as? AgentStep.Tap)?.let { v.node(it.id)?.label }; did += when (s) { is AgentStep.Tap -> "tap $l"; is AgentStep.Type -> "type ${s.text}"; is AgentStep.Scroll -> "scroll"; else -> s.short(v) }; go["$at>$l"]?.let { at = it }; if (s is AgentStep.Scroll) go["$at>scroll"]?.let { at = it }; return "ok" }
    }
    private fun n(id: Int, text: String, y: Int = 100 * id, click: Boolean = true, edit: Boolean = false, scroll: Boolean = false, vid: String = "", pw: Boolean = false) = UiNode(id, text, "", if (edit) "field" else "", 0, y, 1000, y + 80, click, edit, scroll, null, pw, vid)
    private fun replay(p: Phone, j: TaughtJob, v: Map<String, String> = emptyMap(), rules: AskRules = AskRules(), asked: MutableList<String> = mutableListOf(), yes: Boolean = true) = Replay(j, v, { p.view() }, { 1000 to 2000 }, { s, w -> p.act(s, w) }, { p.did += "open ${it.app}"; true }, { asked += it; yes }, rules = rules)
    private fun job(vararg s: JobStep) = TaughtJob(1, "Pay the bill", s.toList(), 0)
    private fun tap(l: String, id: String = "", y: Float = 0.1f) = JobStep("tap", "Shop", shop, Mark(id, l, "", 0.5f, y, id.isNotEmpty()))

    @Test fun doesItAgainAndStillAsksBeforePaying() = runTest {
        val pages = mapOf("home" to listOf(n(1, "Offers today"), n(2, "Bills")), "bill" to listOf(n(1, "", edit = true, vid = "amt"), n(2, "Next")), "pay" to listOf(n(1, "Total ₹600", click = false), n(2, "Pay ₹600", vid = "pay")), "done" to listOf(n(1, "Paid")))
        val go = mapOf("home>Bills" to "bill", "bill>Next" to "pay", "pay>Pay ₹600" to "done")
        val j = job(JobStep("open", "Shop", shop), tap("Bills"), JobStep("type", "Shop", shop, Mark("amt", "Amount", "field", only = true), "500", "Amount"), tap("Next"), tap("Pay ₹500", "pay"))
        val p = Phone(pages, "home", go); val asked = mutableListOf<String>()
        assertIs<JobEnd.Done>(replay(p, j, mapOf("Amount" to "600"), asked = asked).run()); assertEquals(listOf("open Shop", "tap Bills", "type 600", "tap Next", "tap Pay ₹600"), p.did); assertEquals(listOf("This pays ₹600. Should I go ahead?"), asked)
        val no = Phone(pages, "home", go); assertIs<JobEnd.Refused>(replay(no, j, mapOf("Amount" to "600"), yes = false).run()); assertFalse("tap Pay ₹600" in no.did)
    }

    @Test fun scrollsSkipsAndHandsOver() = runTest {
        val pages = mapOf("top" to listOf(n(1, "A list", scroll = true), n(2, "One")), "low" to listOf(n(1, "A list", scroll = true), n(2, "Reports")), "rep" to listOf(n(1, "Send")), "sent" to listOf(n(1, "Sent")))
        val go = mapOf("top>scroll" to "low", "low>Reports" to "rep", "rep>Send" to "sent"); val asked = mutableListOf<String>()
        val p = Phone(pages, "top", go); assertIs<JobEnd.Done>(replay(p, job(tap("Skip this tip"), tap("One").copy(mark = Mark("", "One")), tap("Reports"), tap("Send")), asked = asked).run())
        assertEquals(listOf("tap One", "scroll", "tap Reports", "tap Send"), p.did); assertTrue(asked.isEmpty())
        val q = Phone(pages, "rep", go); val lost = assertIs<JobEnd.Lost>(replay(q, job(tap("Attach the file"), JobStep("type", "Shop", shop, Mark("x", "Note"), "hello"))).run()); assertEquals(1, lost.at); assertContains(lost.goal, "Tap “Attach".replaceFirstChar(Char::lowercase)); assertTrue(q.did.isEmpty())
        // Another row in the same list is never pressed instead.
        val r = Phone(mapOf("c" to listOf(n(1, "Raja", vid = "row"), n(2, "Rani", vid = "row"))), "c", emptyMap()); assertIs<JobEnd.Lost>(replay(r, job(tap("Ravi", "row").let { it.copy(mark = it.mark!!.copy(only = false)) })).run()); assertTrue(r.did.isEmpty())
    }

    @Test fun waitsForTheOwnersOwnPart() = runTest {
        val p = Phone(mapOf("a" to listOf(n(1, "Continue"), n(2, "UPI PIN", edit = true))), "a", emptyMap())
        val y = assertIs<JobEnd.Yours>(replay(p, job(tap("Continue"), JobStep("owner", text = "type your upi pin"), tap("Continue"))).run()); assertEquals(2, y.next)
        assertIs<JobEnd.Done>(replay(p, job(tap("Continue"), JobStep("owner", text = "x"), tap("Continue"))).run(2)); assertIs<JobEnd.Yours>(replay(p, job(JobStep("type", mark = Mark("", "UPI PIN", "field"), text = "1"))).run())
    }

    @Test fun aSwitchIsLeftTheWayTheyLeftIt() = runTest {
        fun page(on: Boolean) = ScreenView("com.android.settings", listOf(UiNode(1, "Dark theme", "", "", 60, 1100, 600, 1160, true), UiNode(2, "", "", "switch", 900, 1090, 1040, 1170, true, checked = on), UiNode(3, "Screen saver", "", "", 60, 1300, 600, 1360, true), UiNode(4, "", "", "switch", 900, 1290, 1040, 1370, true, checked = false)))
        val m = Mark("", "Dark theme", "switch", 0.9f, 0.47f); assertEquals(2, Finder.find(m, page(false), 1080, 2400)!!.id); assertEquals(1, Finder.find(m.copy(kind = ""), page(false), 1080, 2400)!!.id)
        val w = Watcher(); w.screen("com.android.settings", "Settings", listOf("Display", "Dark theme")); w.tap("com.android.settings", m); w.turned("com.android.settings", m, true)
        val job = w.finish("Dark look", 1)!!; assertEquals(listOf("Open Settings", "Turn on \u201CDark theme\u201D"), job.steps.map { it.line() })
        for (start in listOf(false, true)) { var on = start; val end = Replay(job, emptyMap(), { page(on) }, { 1080 to 2400 }, { s, _ -> if (s is AgentStep.Tap && s.id == 2) on = !on; "Tapped" }, { true }, { true }, tick = 1).run(); assertEquals(JobEnd.Done, end); assertTrue(on) }
    }

    @Test fun aTapThatDoesNothingIsOwnedUpTo() = runTest {
        // A frozen page takes the taps and doesn't react. Each is pressed once, and "done" isn't said as if it worked.
        var taps = 0; fun page(live: Boolean) = ScreenView("com.shop", listOf(UiNode(1, if (live && taps > 0) "Basket opened" else "1 soap", "", "", 0, 100, 900, 160), UiNode(2, "Open basket", "", "button", 0, 200, 900, 300, true)))
        val job = Watcher().run { screen("com.shop", "Shop", listOf("1 soap", "Open basket")); tap("com.shop", Mark("", "Open basket", "button")); finish("the basket", 1)!! }
        for (live in listOf(true, false)) { taps = 0; val r = Replay(job, emptyMap(), { page(live) }, { 1080 to 2400 }, { s, _ -> if (s is AgentStep.Tap) taps++; "Tapped" }, { true }, { true }, tick = 1); assertEquals(JobEnd.Done, r.run()); assertEquals(1, taps); assertEquals(if (live) emptyList() else listOf("Open basket"), r.quiet) }
    }

    @Test fun beforePayingItSaysWhatDidNothing() = runTest {
        // The basket never opened, so the yes to pay is asked with that said first.
        fun page(open: Boolean) = ScreenView("com.shop", listOf(UiNode(1, if (open) "Basket opened" else "1 soap", "", "", 0, 100, 900, 160), UiNode(2, "Open basket", "", "button", 0, 200, 900, 300, true), UiNode(3, "Pay now", "", "button", 0, 400, 900, 500, true)))
        val job = Watcher().run { screen("com.shop", "Shop", listOf("1 soap", "Open basket", "Pay now")); tap("com.shop", Mark("", "Open basket", "button")); tap("com.shop", Mark("", "Pay now", "button")); finish("the soap", 1)!! }
        for (works in listOf(true, false)) { var open = false; val asked = mutableListOf<String>(); val end = Replay(job, emptyMap(), { page(open) }, { 1080 to 2400 }, { s, _ -> if (works && s is AgentStep.Tap) open = true; "Tapped" }, { true }, { q -> asked += q; false }, tick = 1).run()
            assertEquals(JobEnd.Refused, end); assertEquals(1, asked.size); assertEquals(!works, asked[0].startsWith("Nothing changed when I tapped \"Open basket\".")) }
    }

    @Test fun aPageThatMissesTheFirstPushIsPushedAgain() = runTest {
        // The phone was busy and the first scroll did nothing; the words are just below.
        var pushes = 0; var taps = 0
        fun page() = ScreenView("com.shop", listOf(UiNode(1, "", "", "list", 0, 0, 1080, 2400, scrollable = true), UiNode(2, if (taps > 0) "Opened" else if (pushes >= 2) "Reports" else "Offers", "", "", 0, 200, 900, 300, true)))
        val job = Watcher().run { screen("com.shop", "Shop", listOf("Offers", "Reports")); tap("com.shop", Mark("", "Reports")); finish("the reports", 1)!! }
        val end = Replay(job, emptyMap(), { page() }, { 1080 to 2400 }, { s, _ -> if (s is AgentStep.Scroll) { if (s.down) pushes++ else pushes = 0 } else taps++; "ok" }, { true }, { true }).run()
        assertEquals(JobEnd.Done, end); assertEquals(1, taps)
        // One that never moves is still given up on.
        assertTrue(Replay(job, emptyMap(), { ScreenView("com.shop", listOf(UiNode(1, "", "", "list", 0, 0, 1080, 2400, scrollable = true), UiNode(2, "Offers", "", "", 0, 200, 900, 300))) }, { 1080 to 2400 }, { _, _ -> "ok" }, { true }, { true }).run() is JobEnd.Lost)
    }

    @Test fun anAppThatOpensSlowlyIsWaitedFor() = runTest {
        // Its first page stays empty for twelve seconds, as on a tired phone. That isn't "the step isn't there".
        var looks = 0; var taps = 0
        fun page() = ScreenView("com.shop", if (looks++ < 27) listOf(UiNode(1, "", "", "", 0, 0, 1080, 2400)) else listOf(UiNode(1, if (taps > 0) "Opened" else "Offers", "", "", 0, 100, 900, 160), UiNode(2, "Open basket", "", "button", 0, 200, 900, 300, true)))
        val job = Watcher().run { screen("com.shop", "Shop", listOf("1 soap", "Open basket")); tap("com.shop", Mark("", "Open basket", "button")); finish("the basket", 1)!! }
        assertEquals(JobEnd.Done, Replay(job, emptyMap(), { page() }, { 1080 to 2400 }, { _, _ -> taps++; "Tapped" }, { true }, { true }).run()); assertEquals(1, taps)
    }

    @Test fun anAppStartsAfreshWhileBeingShown() {
        var t = 100_000L; val w = Watcher(now = { t }); w.screen("com.app", "App", listOf("Chat with Ravi", "Video call")); assertNull(w.justOpened())
        w.finish("y", 2); val z = Watcher(now = { t }); z.tap("com.launcher3", Mark("", "App")); t += 700; z.screen("com.app", "App", listOf("Chat with Ravi", "Video call")); assertEquals("com.app", z.justOpened()); w.afresh()
        t += 900; w.screen("com.app", "App", listOf("Chats", "Updates", "Calls")); t += 5000; w.screen("com.app", "App", listOf("Chats", "Updates", "Calls")); w.tap("com.app", Mark("", "Meena")); assertNull(w.justOpened())
        assertEquals(listOf("open", "tap"), w.finish("x", 1)!!.steps.map { it.act })
        // On the first page of Settings, "Dark theme, font size" under Display isn't the switch.
        assertNull(Finder.find(Mark("", "Dark theme", "switch", 0.9f, 0.7f, turned = true), ScreenView("com.android.settings", listOf(UiNode(1, "Display", "", "", 60, 1800, 600, 1860, true), UiNode(2, "Dark theme, font size, brightness", "", "", 60, 1870, 600, 1910, true))), 1080, 2400))
    }

    @Test fun aTapThatTurnedASwitchIsNoticed() {
        fun page(on: Boolean, title: String = "Dark theme") = ScreenView("com.android.settings", listOf(UiNode(1, title, "", "", 60, 1100, 600, 1160, true), UiNode(2, "", "", "switch", 900, 1090, 1040, 1170, true, checked = on), UiNode(4, "", "", "switch", 900, 1290, 1040, 1370, true, checked = false)))
        val m = Mark("", "Dark theme", "", 0.9f, 0.47f); assertEquals(true, Finder.turned(m, page(false), page(true), 2400)); assertEquals(false, Finder.turned(m, page(true), page(false), 2400)); assertNull(Finder.turned(m, page(true), page(true), 2400)); assertNull(Finder.turned(m, page(false), page(true, "Schedule"), 2400))
        val w = Watcher(); w.screen("com.android.settings", "Settings", listOf("Display", "Dark theme")); w.tap("com.android.settings", m); w.turned("com.android.settings", m, true); assertEquals("Turn on \u201CDark theme\u201D", w.last)
    }
}
