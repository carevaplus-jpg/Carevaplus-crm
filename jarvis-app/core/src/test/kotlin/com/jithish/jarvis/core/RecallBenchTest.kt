package com.jithish.jarvis.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** How often what was said before is found again when it's asked about in other words. The same questions run on 4.0 for comparison. */
class RecallBenchTest {
    private val said = listOf(
        "My wife's birthday is March 4", "Naan daily kaalai 6 maniku ezhundhirupen", "The plumber Murugan charged 800 for the kitchen tap", "I parked the car in basement two, pillar C9", "Karthik is allergic to peanuts",
        "Amma likes filter coffee without sugar", "The WiFi at the office is on the second floor router", "My favourite colour is dark green", "The school meeting is on the first Monday", "Anitha moved to Coimbatore last month",
        "அப்பாவுக்கு பழைய பாட்டு பிடிக்கும்", "The Kojiba soap launch poster should be gold and black", "I bought the washing machine from Vasanth and Co", "Gym is closed on Sundays", "My shoe size is nine",
        "Send invoices to clients on the 5th of every month", "எங்கள் வீட்டு நாய் பேரு புருனோ", "The electrician Selvam comes only after 4 pm", "I want to watch the new Rajini film with Thambi", "Ravi's daughter starts college in June",
        "The spare key is inside the blue flower pot", "My flight to Chennai is with IndiGo", "Priya prefers messages over calls", "The best dosa is at Saravana near the bus stand", "I drink green tea at night",
        "The projector needs an HDMI adapter", "Our wedding was in Salem", "I hate loud alarms", "The tailor will have the shirt ready by Friday", "Meena teaches maths",
    )
    private val asks = listOf(
        "manaivi birthday eppo" to 0, "when does my wife celebrate her bday" to 0, "what time do I wake up" to 1, "how much did we pay to fix the kitchen tap" to 2, "where is my vehicle" to 3, "vandi enga park panninen" to 3,
        "what can't Kaarthick eat" to 4, "கார்த்திக் allergy" to 4, "how does my mother take her coffee" to 5, "அம்மாவுக்கு காபி எப்படி" to 5, "which colours do I like" to 7, "when are the school meetings" to 8,
        "where does Anita live now" to 9, "what music does dad like" to 10, "colours for the Kojiba launch posters" to 11, "from which shop did I buy the washing machines" to 12, "can I work out on Sunday" to 13, "what's my shoes size" to 14,
        "when do I send the customer invoice" to 15, "what is our dog's name" to 16, "when can the electricians come" to 17, "which movie did I want to see" to 18, "when does Ravi's child start college" to 19, "where did I hide the spare keys" to 20,
        "which airline is my Chennai trip" to 21, "should I call or message Pria" to 22, "where do I get good dosas" to 23, "what do I drink at night" to 24, "what does the projector need" to 25, "where did we get married, the wedding" to 26,
        "do I like alarms" to 27, "when is my shirt ready at the tailors" to 28, "what does Mina teach" to 29, "naai peru enna" to 16, "அம்மா என்ன குடிப்பாங்க காபி" to 5, "appa ku enna paattu pidikkum" to 10,
    )

    @Test fun `facts and past talk are found in other words`() {
        val now = 1_000_000_000_000L
        val life = LifeMemory(now = { now }).also { l -> l.fill(said.mapIndexed { i, s -> Episode(now - 3 * 86_400_000L + i * 60_000, s, "Noted, sir.") }) }
        val miss = mutableListOf<String>(); var top = 0
        for ((q, i) in asks) { val got = life.recall(q, 3).map { it.user }; if (said[i] in got) top++ else miss += "$q -> ${got.take(1)}" }
        var facts = 0
        for ((q, i) in asks) { val m = MemoryStore(said.mapIndexed { k, s -> Fact(k + 1L, s, k.toLong()) }); if (m.promptFor(q, 4).contains(said[i])) facts++ }
        println("RECALL $top of ${asks.size}, FACTS in the first four $facts of ${asks.size}\n" + miss.joinToString("\n"))
        // Something never spoken of brings nothing up.
        val none = listOf("how tall is the Eiffel tower", "translate good evening to French", "what's 45 times 12").count { life.recall(it, 3).isEmpty() }
        println("QUIET $none of 3")
        if (System.getProperty("bench.only") == null) { assertTrue(top >= 33, "$top"); assertTrue(facts >= 33, "$facts"); assertEquals(3, none) }
    }

    private fun LifeMemory.fill(e: List<Episode>) { javaClass.getDeclaredField("data").let { it.isAccessible = true; it.set(this, LifeData(episodes = e)) } }
}
