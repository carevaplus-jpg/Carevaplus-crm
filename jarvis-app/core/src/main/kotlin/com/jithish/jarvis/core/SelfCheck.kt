package com.jithish.jarvis.core

import java.time.LocalDate

/** 3.1.0: reads one sentence with every new pattern, so a pattern Android's own engine refuses shows in a test and not on the owner's phone. */
object SelfCheck {
    fun patterns(): String {
        val s = "when I say hello, no not Ravi but Raj, how many orders today"
        val all = listOf<Pair<String, () -> Any?>>(
            "corrections" to { Corrections.read(s); Corrections.read("no, I meant Raj"); Corrections.whenISay(s) }, "lessons" to { LessonBook().order(s); LessonTalk.asks.matches(s); LessonTalk.undo.matches(s); LessonTalk.ruleText(s, null); Mend.of(Fix.Right("Raj"), LastTurn("call Ravi", emptyList(), "")) },
            "teach" to { Teach.start(s); Teach.done(s); Teach.cancelled(s); TaughtBook().find(s); Secrets.closed(s); Secrets.value(s, s); Secrets.key(s, "5"); Watcher().type("a.b", Mark(label = "x"), "hello", false) },
            "business" to { BizWords.parse(s, LocalDate.now(), setOf("careva", "kojiba")); BizWords.span("last 3 days of 5 Dec", LocalDate.now()) },
            "followups" to { Chats.person("com.whatsapp", "Ravi", s, false); Chats.wants(listOf(s, "ok", "Photo")); Chats.delicate(s); FollowWord.asks(s); FollowWord.parse(s, true); FollowWord.parse(s, false); Drafts.clean(s, "Ravi"); Drafts.fit(s); FollowBook().let { b -> b.addressed(s); b.addressed("reply to Raj $s") }; Later.parse(s, java.time.ZonedDateTime.now()) },
        )
        val bad = all.mapNotNull { (n, f) -> try { f(); null } catch (e: Throwable) { "$n: ${(e.message ?: e::class.simpleName)?.take(160)}" } }
        return if (bad.isEmpty()) "all ${all.size} fine" else bad.joinToString("; ")
    }
}
