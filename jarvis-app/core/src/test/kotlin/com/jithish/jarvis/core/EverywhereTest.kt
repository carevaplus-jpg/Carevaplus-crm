package com.jithish.jarvis.core

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EverywhereTest {
    private val apps = setOf("settings", "youtube", "instagram", "swiggy", "whatsapp", "play store", "telegram", "maps", "canva", "gmail")
    private fun isApp(n: String) = n.lowercase() in apps
    private fun read(t: String) = PlainWords.parse(t, ::isApp)
    private fun call(name: String, json: String) = ToolCall("t", name, json)

    @Test fun `every shortcut on the phone has something to show`() {
        for ((name, json) in listOf(Tools.OPEN_APP to """{"name":"youtube"}""", Tools.CALL to """{"who":"Ravi"}""", Tools.MESSAGE to """{"to":"Ravi","text":"hi"}""", Tools.ALARM to """{"hour":6}""", Tools.TIMER to """{"seconds":60}""",
            Tools.WEB to """{"query":"x"}""", Tools.NAVIGATE to """{"place":"Salem"}""", Tools.MUSIC to """{"query":"lofi"}""", Tools.TORCH to """{"on":true}""", Tools.MEDIA to """{"action":"pause"}""", Tools.VOLUME to """{"level":"up"}""",
            Tools.DND to """{"on":true}""", Tools.PHONE_SWITCH to """{"what":"bluetooth","on":false}""", Tools.SCREEN_ACTION to """{"action":"tap","text":"Send"}""", Tools.READ_SCREEN to "{}", Tools.SCREEN_SENSE to "{}", Tools.NOTIFICATIONS to "{}", Tools.OPEN_FILE to """{"name":"bill.pdf"}"""))
            assertNotNull(Showing.of(call(name, json)), name)
        assertEquals("Opening Youtube", Showing.of(call(Tools.OPEN_APP, """{"name":"youtube"}"""))!!.doing)
        assertEquals("Bluetooth off", Showing.of(call(Tools.PHONE_SWITCH, """{"what":"bluetooth","on":false}"""))!!.doing)
        assertEquals("Torch off", Showing.of(call(Tools.TORCH, """{"on":"off"}"""))!!.doing)
        // Not on this screen, or it shows its own work, or the light would be in the picture.
        for ((name, json) in listOf(Tools.TV to """{"action":"on"}""", Tools.PC to """{"action":"lock"}""", Tools.WEATHER to "{}", Tools.LIVE to """{"job":"x"}""", Tools.INK to "{}", Tools.PHONE_CONTROL to """{"action":"screenshot"}""", Tools.PHONE_CONTROL to """{"action":"lock"}"""))
            assertNull(Showing.of(call(name, json)), name)
    }

    @Test fun `the arrow never says it worked when it didn't`() {
        val m = Showing.of(call(Tools.MESSAGE, """{"to":"Ravi","text":"hi"}"""))!!
        assertEquals("Sent to Ravi", Showing.end(m, "Sent to Ravi on WhatsApp: \"hi\"")); assertEquals("Over to you", Showing.end(m, "It's written in WhatsApp for Ravi; tap Send."))
        assertEquals("Not done", Showing.end(m, "I couldn't open WhatsApp.")); assertEquals("Not done", Showing.end(m, "Okay, I won't send it.")); assertEquals("Asking you", Showing.end(m, "I found 2 contacts: Ravi, Ravi K. Which one?"))
    }

    @Test fun `words that say it all are read as steps`() {
        assertEquals(Plain(listOf(Wish.Open("Settings"), Wish.Press("Display")), false), read("open the Display settings"))
        assertEquals(Plain(listOf(Wish.Open("Settings"), Wish.Press("Display"), Wish.Press("Screen timeout")), false), read("Jarvis, open the Screen timeout page in the Display settings please"))
        assertEquals(Plain(listOf(Wish.Open("YouTube"), Wish.Find("lo-fi beats")), false), read("open YouTube and search for lo-fi beats"))
        assertEquals(Plain(listOf(Wish.Open("YouTube"), Wish.Find("lo-fi beats")), false), read("search for lo-fi beats on YouTube"))
        assertEquals(Plain(listOf(Wish.Open("Swiggy"), Wish.Find("chicken and egg biryani")), false), read("open Swiggy and search for chicken and egg biryani"))
        assertEquals(Plain(listOf(Wish.Open("Settings"), Wish.Press("Sound and vibration"), Wish.Press("Ringtone")), false), read("open Settings, tap Sound and vibration, then tap Ringtone"))
        assertEquals(Plain(listOf(Wish.Open("Settings"), Wish.Press("Display"), Wish.Flip("Adaptive brightness", false)), false), read("open Settings, open Display and turn off Adaptive brightness"))
        assertEquals(Plain(listOf(Wish.Press("Follow")), false), read("tap the Follow button")); assertEquals(Plain(listOf(Wish.Scroll(true)), false), read("scroll down"))
        assertEquals(Plain(listOf(Wish.Open("Telegram"), Wish.Press("BNI"), Wish.Write("on my way")), false), read("open Telegram, tap BNI and type \"on my way\""))
    }

    @Test fun `what needs a thought is left to the brain, after the plain part`() {
        assertEquals(Plain(listOf(Wish.Open("YouTube"), Wish.Find("lo-fi beats")), true), read("open YouTube, search for lo-fi beats and play the first one"))
        assertEquals(Plain(listOf(Wish.Open("Settings")), true), read("open Settings and tell me how much storage is left"))
        assertEquals(Plain(listOf(Wish.Open("Instagram")), true), read("open Instagram and like the first photo"))
        for (t in listOf("what's on YouTube?", "write a mail to Ravi about the invoice", "search for biryani", "tap the first one", "open it", "turn on the fan", "message Ravi that I'm late", "find my phone", "")) assertNull(read(t), t)
    }

    private fun n(id: Int, t: String, click: Boolean = true, top: Int = id * 100, edit: Boolean = false, view: String = "", on: Boolean? = null, scroll: Boolean = false, left: Int = 0, right: Int = 900) =
        UiNode(id, t, clickable = click, editable = edit, scrollable = scroll, checked = on, viewId = view, left = left, top = top, right = right, bottom = top + 80)
    private val home = ScreenView("launcher", listOf(n(1, "Apps")))
    private val settings = ScreenView("com.android.settings", listOf(n(1, "", scroll = true, click = false), n(2, "Network & internet"), n(3, "Sound & vibration")))
    private val lower = ScreenView("com.android.settings", listOf(n(1, "", scroll = true, click = false), n(2, "Display"), n(3, "Display size and text")))
    private val display = ScreenView("com.android.settings", listOf(n(1, "Screen timeout"), n(2, "Adaptive brightness", click = false, right = 600), n(3, "", on = true, top = 200, left = 700)))
    private fun front(name: String, app: String): Boolean? = when (name.lowercase()) { "settings" -> app == "com.android.settings"; "youtube" -> app == "yt"; else -> null }

    private class Phone(var now: ScreenView, val next: (AgentStep, ScreenView) -> ScreenView) { val did = mutableListOf<AgentStep>(); fun act(s: AgentStep): String { did += s; now = next(s, now); return "ok" } }
    private val phone get() = Phone(home) { s, v -> when { s is AgentStep.OpenApp -> settings; s is AgentStep.Scroll && v == settings -> lower; s == AgentStep.Tap(2) && v == lower -> display
        s == AgentStep.Tap(3) && v == display -> v.copy(nodes = v.nodes.map { if (it.id == 3) it.copy(checked = false) else it }); else -> v } }
    private fun agent(p: Phone, words: String, brain: AgentPlanner, opening: String? = null) = LiveAgent(brain, { p.now }, { s, _ -> p.act(s) }, { true }, {}, owner = words, prove = true, opening = opening, plain = PlainJob(read(words)!!, ::front))

    @Test fun `a plain job is done with no thought at all`() = runBlocking {
        val p = phone; var thoughts = 0
        val end = agent(p, "open Settings, open Display and turn off Adaptive brightness", { _, _, _ -> thoughts++; "" }).run("x")
        assertTrue(end is AgentOutcome.Finished, end.toString()); assertEquals(0, thoughts)
        assertEquals(listOf(AgentStep.OpenApp("Settings"), AgentStep.Scroll(true), AgentStep.Tap(2), AgentStep.Tap(3)), p.did)
        // The app opened ahead isn't opened twice.
        val q = phone; assertTrue(agent(q, "open the Display settings", { _, _, _ -> thoughts++; "" }, opening = "Settings").run("x") is AgentOutcome.Finished)
        assertEquals(listOf(AgentStep.OpenApp("Settings"), AgentStep.Scroll(true), AgentStep.Tap(2)), q.did); assertEquals(0, thoughts)
    }

    @Test fun `on a slow phone a page that shows late isn't taken for the end of it`() = runBlocking {
        // Whatever a step does is only seen one moment later: the app that opens, the page that scrolls, the switch that turns.
        val done = phone; var late = home; val p = Phone(home) { s, v -> if (s is AgentStep.Wait) late else { done.now = late; done.act(s); late = done.now; v } }
        val end = agent(p, "open Settings, open Display and turn off Adaptive brightness", { _, t, _ -> error("no thought: $t") }).run("x")
        assertTrue(end is AgentOutcome.Finished, end.toString())
        assertEquals(listOf(AgentStep.OpenApp("Settings"), AgentStep.Scroll(true), AgentStep.Tap(2), AgentStep.Tap(3)), p.did.filter { it !is AgentStep.Wait })
        // At the real end of a page it looks once more, and then it's the brain's turn.
        val q = Phone(lower) { _, v -> v }; var asked = 0
        agent(q, "tap Wallpaper", { _, _, _ -> asked++; """{"action":"ask","question":"?"}""" }).run("tap Wallpaper")
        assertEquals(1, asked); assertTrue(q.did.count { it is AgentStep.Wait } <= 1, q.did.toString())
    }

    @Test fun `a switch that's already right is left alone`() = runBlocking {
        val p = phone; assertTrue(agent(p, "open Settings, open Display and turn on Adaptive brightness", { _, _, _ -> error("no thought") }).run("x") is AgentOutcome.Finished)
        assertFalse(AgentStep.Tap(3) in p.did)
    }

    @Test fun `when the page isn't as the words say, the brain goes on from there`() = runBlocking {
        val p = phone; val turns = mutableListOf<String>()
        val end = agent(p, "open Settings and tap Wallpaper", { _, t, _ -> turns += t; """{"action":"ask","question":"There's no Wallpaper here. Which page?"}""" }).run("open Settings and tap Wallpaper")
        assertTrue(end is AgentOutcome.NeedsOwner); assertTrue("open Settings -> ok" in turns.single(), turns.toString())
        // A press that changed nothing isn't called done.
        val still = Phone(display) { _, v -> v }; var asked = 0
        agent(still, "tap Screen timeout", { _, _, _ -> asked++; """{"action":"ask","question":"?"}""" }).run("tap Screen timeout"); assertEquals(1, asked)
    }

    @Test fun `a search is typed, sent, and a suggestion pressed when the app wants one`() = runBlocking {
        val yt = ScreenView("yt", listOf(n(1, "Search YouTube", view = "yt:id/search_button"), n(2, "Home"))); val box = ScreenView("yt", listOf(n(1, "", edit = true, view = "yt:id/search_edit_text")), keyboard = true)
        val found = ScreenView("yt", listOf(n(1, "lo-fi beats", view = "yt:id/search_query"), n(2, "Lofi girl")))
        val p = Phone(yt) { s, v -> if (s == AgentStep.Tap(1) && v == yt) box else if (s is AgentStep.Type) box.copy(nodes = listOf(n(1, s.text, edit = true), n(5, s.text))) else if (s == AgentStep.Tap(5)) found else v }
        assertTrue(agent(p, "open YouTube and search for lo-fi beats", { _, _, _ -> error("no thought") }).run("x") is AgentOutcome.Finished)
        assertEquals(listOf(AgentStep.Tap(1), AgentStep.Type(1, "lo-fi beats", true), AgentStep.Tap(5)), p.did)
    }

    @Test fun `paying and deleting still wait for a yes in a plain job`() = runBlocking {
        val shop = ScreenView("shop", listOf(n(1, "Buy now"), n(2, "₹499"))); val p = Phone(shop) { _, v -> v }; val asked = mutableListOf<String>()
        val a = LiveAgent({ _, _, _ -> error("no") }, { p.now }, { s, _ -> p.act(s) }, { q -> asked += q; false }, {}, owner = "tap Buy now", plain = PlainJob(read("tap Buy now")!!, ::front))
        assertTrue(a.run("tap Buy now") is AgentOutcome.Stopped); assertEquals(1, asked.size); assertTrue(p.did.isEmpty())
    }

    @Test fun `one plain thing on the page or none`() {
        assertEquals(2, OnPage.one(lower, "display")!!.id); assertEquals(3, OnPage.one(settings, "Sound and vibration")!!.id); assertEquals(3, OnPage.one(settings, "Sound")!!.id)
        assertNull(OnPage.one(ScreenView("a", listOf(n(1, "Ravi K"), n(2, "Ravi S"))), "Ravi")); assertNull(OnPage.one(lower, "Disp"))
    }

    @Test fun `a press by eye is read, shown and held to the same rules`() {
        val m = AgentParser.parse("""{"action":"tap_at","x":500,"y":820,"what":"Play"}""")!!
        assertEquals(AgentStep.TapAt(500, 820, "Play"), m.step); assertNull(AgentParser.parse("""{"action":"tap_at","x":1500,"y":2}""")); assertTrue("tap_at" in AgentPrompt.system("sir"))
        assertEquals(Weight.PAYS, Consent.weigh(AgentStep.TapAt(1, 1, "Buy now"), ScreenView("game", emptyList()))); assertEquals(Weight.PAYS, Consent.weigh(AgentStep.TapAt(1, 1, ""), ScreenView("net.one97.paytm", emptyList())))
        assertEquals(Weight.ORDINARY, Consent.weigh(m.step, ScreenView("game", emptyList()))); assertEquals("This spends money (\"Buy now\"). Should I go ahead?", JobYes(AskRules()).question(AgentStep.TapAt(1, 1, "Buy now"), ScreenView("game", emptyList()), "x"))
    }

    @Test fun `an app that hides its screen is said to, not poked at`() = runBlocking {
        val end = LiveAgent({ _, _, _ -> """{"action":"wait","seconds":1}""" }, { ScreenView("bank", emptyList(), hidden = true) }, { _, _ -> "waited" }, { true }, {}).run("open the bank")
        assertTrue(end is AgentOutcome.Failed && "hides its screen" in end.reason, end.toString())
    }

    @Test fun `a job in a named app goes straight to work`() {
        fun go(t: String, over: Boolean = false) = Straight.job(t, ::isApp, over) { it.equals("canva", true) }
        for (t in listOf("open Instagram and follow auravelle", "open Instagram and like the first photo", "open Instagram reels", "open the Display settings", "search for lo-fi beats on YouTube and play the first one", "open the Play Store and update everything", "open Gmail and read the latest mail", "search biryani on Swiggy", "open WhatsApp settings")) assertTrue(go(t), t)
        for (t in listOf("open YouTube", "what's trending on YouTube", "open Canva and make a poster", "send it to Ravi on Telegram", "open YouTube on the TV", "remind me to open Instagram at 6", "open Instagram when I get home", "message Ravi on WhatsApp that I'm late", "make me a coffee", "turn on wifi and bluetooth", "like this post", "tap Follow", "thank you")) assertFalse(go(t), t)
        // With an app in front, "this" is what's on it.
        for (t in listOf("like this post", "tap Follow", "scroll down", "click the first one", "reply to this message okay", "open the last photo")) assertTrue(go(t, true), t)
        for (t in listOf("play some music", "what is this", "delete it", "send it to Ravi")) assertFalse(go(t, true), t)
    }

    @Test fun `open an app and do something isn't two apps`() {
        fun names(t: String) = Orders.all(t)?.map { it.name to it.str("name") }
        for (t in listOf("open Instagram and follow auravelle", "open Play Store and update WhatsApp", "open camera and take a photo", "open YouTube then scroll down", "open Chrome and go to carevaplus.com")) assertNull(names(t), t)
        assertEquals(listOf(Tools.OPEN_APP to "WhatsApp", Tools.OPEN_APP to "Instagram"), names("open WhatsApp and Instagram"))
        assertEquals(2, Orders.all("turn on wifi and bluetooth")!!.size); assertEquals(Tools.SCREEN_ACTION, Orders.all("open my notifications")!!.single().name)
        assertEquals(Tools.NAVIGATE, Orders.all("go to Salem bus stand")!!.single().name); assertNull(Orders.all("go to carevaplus.com"))
        assertEquals(Plain(listOf(Wish.Open("Instagram"), Wish.Press("reels")), false), read("open Instagram reels")); assertNull(read("open WhatsApp settings"))
    }
}
