package com.jithish.jarvis.core

import java.time.LocalDate

/** 3.1.0: reads one sentence with every new pattern, so a pattern Android's own engine refuses shows in a test and not on the owner's phone. */
object SelfCheck {
    fun patterns(): String {
        val s = "when I say hello, no not Ravi but Raj, how many orders today"
        val all = listOf<Pair<String, () -> Any?>>(
            "corrections" to { Corrections.read(s); Corrections.read("no, I meant Raj"); Corrections.whenISay(s) }, "lessons" to { LessonBook().order(s); LessonTalk.asks.matches(s); LessonTalk.undo.matches(s); LessonTalk.ruleText(s, null); Mend.of(Fix.Right("Raj"), LastTurn("call Ravi", emptyList(), "")) },
            "ink" to { InkTalk.parse(s, true); InkTalk.find(ScreenView("a", listOf(UiNode(1, "Pay now", right = 9, bottom = 9))), "pay button") }, "interpreter" to { Interpret.asked(s); Interpret.ended(s); Interpret.clean("Translation: hello 5", Tongue.ENGLISH); Interpret.lost("5,000 at 6", "5000 at six"); ProofBook.asked(s) }, "proof" to { CheckedTools.title(ToolCall("1", "set_volume", "{}")); ChatGptPlan.quick(emptyList()); ChatGptPlan.quick(listOf(PlanModel("gpt-luna", ""))); ChatGptPlan.deep(listOf(PlanModel("gpt-luna", ""))) },
            "tv" to { TvWords.parse("play Sun TV on the TV", true, null); TvWords.parse("on the TV, play it", true, TvOrder("watch", "x")); TvWish.of("Leo movie live"); Stations.of("Sun TV live"); Shelf.videos(s); for (a in listOf("netflix", "hotstar", "prime video", "sonyliv", "zee5", "sun nxt")) Shelf.page(a, s); SameTitle.fits(s, s); TitleFinder.short("A - Hukum (Official Video) | B"); Shelf.spoken(TvWish("லியோ", "hotstar")) },
            "teach" to { Teach.start(s); Teach.done(s); Teach.cancelled(s); TaughtBook().find(s); Secrets.closed(s); Secrets.value(s, s); Secrets.key(s, "5"); Watcher().type("a.b", Mark(label = "x"), "hello", false) },
            "business" to { BizWords.parse(s, LocalDate.now(), setOf("careva", "kojiba")); BizWords.span("last 3 days of 5 Dec", LocalDate.now()) },
            "followups" to { Chats.person("com.whatsapp", "Ravi", s, false); Chats.wants(listOf(s, "ok", "Photo")); Chats.delicate(s); FollowWord.asks(s); FollowWord.parse(s, true); FollowWord.parse(s, false); Drafts.clean(s, "Ravi"); Drafts.fit(s); FollowBook().let { b -> b.addressed(s); b.addressed("reply to Raj $s") }; Later.parse(s, java.time.ZonedDateTime.now()) },
        )
        val bad = all.mapNotNull { (n, f) -> try { f(); null } catch (e: Throwable) { "$n: ${(e.message ?: e::class.simpleName)?.take(160)}" } }
        return if (bad.isEmpty()) "all ${all.size} fine" else bad.joinToString("; ")
    }
}
