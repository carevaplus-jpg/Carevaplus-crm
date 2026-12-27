package com.jithish.jarvis.core

/*
 * 4.1.0: finding what was said before, though it was said another way. "When is my wife's birthday" finds
 * "manaivi pirandha naal March 4", "the car" finds "வண்டி", "Karthik" finds "Kaarthick". Words are brought to
 * one form: their ending off, words that mean the same made one, and names compared by their sound.
 */
object Kin {
    /** Words that mean the same, in English, Tamil, and Tamil written in English letters. The first is the one they become. */
    private val groups = listOf(
        "wife manaivi pondatti மனைவி பொண்டாட்டி", "husband kanavan purushan கணவர் கணவன் புருஷன்", "mother mom mum mummy amma ammaa அம்மா தாய்", "father dad daddy appa appaa அப்பா", "brother anna thambi அண்ணன் அண்ணா தம்பி",
        "sister akka thangachi thangai அக்கா தங்கை தங்கச்சி", "child kid son daughter paiyan ponnu kuzhandhai kulandhai குழந்தை மகன் மகள் பையன் பொண்ணு", "friend nanban நண்பன் தோழி", "birthday bday பிறந்தநாள்", "house home veedu veetu வீடு வீட்டு flat apartment",
        "job work office velai வேலை ஆபீஸ்", "car vehicle vandi bike scooter வண்டி கார் பைக்", "food eat eats meal dinner lunch breakfast saapadu sapadu saptu சாப்பாடு சாப்பிட உணவு", "coffee kaapi kapi காபி காப்பி", "tea chai டீ தேநீர்", "water thanni தண்ணீர் தண்ணி",
        "movie film cinema padam படம் சினிமா", "song music paattu paatu songs பாட்டு பாடல் இசை", "shop store kadai கடை", "doctor maruthuvar மருத்துவர் டாக்டர்", "school palli பள்ளி ஸ்கூல்", "trip travel journey payanam flight train பயணம்",
        "buy purchase order vaangu vaanganum வாங்கு வாங்க", "price cost rate vilai விலை", "phone mobile போன் கைபேசி", "like love favourite favorite prefer enjoy pidikkum pudikkum pidikum புடிக்கும் பிடிக்கும்", "live lives stay stays reside living வசிக்கிறேன்",
        "wake woke waking ezhundhu எழுந்து", "sleep bed thoongu தூங்கு தூக்கம்", "repair fix plumber electrician mechanic ரிப்பேர்", "meeting appointment மீட்டிங்", "name peru peyar பெயர் பேரு", "colour color niram நிறம்", "customer client", "message text msg", "gym workout exercise fitness",
        "month maasam மாதம் மாசம்", "morning kaalai காலை", "night raathiri rathiri இரவு ராத்திரி", "evening saayangalam மாலை சாயங்காலம்", "medicine tablet marundhu மருந்து", "dog puppy naai நாய்", "gift present parisu பரிசு",
    )
    private val one = HashMap<String, String>().apply { for (g in groups) { val w = g.split(' '); for (x in w) put(x, w[0]) } }
    private val taTail = Regex("""(?:வுக்கு|க்கு|வின்|யின்|இன்|வோட|யோட|ோட|வை|யை|கள்|லிருந்து|ில்|ல)$""")
    private val enTail = Regex("""(?:ukku|kku|oda|ooda|la|le)$""")

    private fun root(t: String): String {
        one[t]?.let { return it }
        if (t.any { it in '\u0B80'..'\u0BFF' }) return taTail.replace(t, "").let { one[it] ?: one[it + "ு"] ?: it }
        var w = t
        // One ending off, and the bare word looked up again.
        for (e in listOf("ings", "ing", "ies", "ed", "es", "s")) if (w.length > e.length + 2 && w.endsWith(e)) { val b = w.dropLast(e.length); val y = if (e == "ies") b + "y" else b; one[y]?.let { return it }; one[y + "e"]?.let { return it }; w = if (y.length > 3 && y.last() == y[y.length - 2] && e in setOf("ing", "ed")) y.dropLast(1) else y; break }
        if (w.length > 5) enTail.replace(w, "").let { b -> if (b != w) one[b]?.let { return it } }
        return if (w.length > 4 && w.endsWith("e")) w.dropLast(1) else w
    }

    /** What a text is about, as words brought to one form. */
    fun roots(text: String): Set<String> = Tokens.of(text.lowercase().replace("pirandha naal", "birthday").replace("பிறந்த நாள்", "birthday").replace("’s", "").replace("'s", "")).filter { it !in Tokens.stop && it !in small }.map(::root).toSet()
    private val small = setOf("whats", "who", "whom", "where", "which", "why", "again", "ever", "any", "some", "did", "am", "we", "us", "our", "they", "them", "he", "she", "his", "her", "him", "its", "than", "then", "also", "very", "much", "more", "not", "don", "didn", "if", "so", "but", "as", "by", "get", "got", "go", "going", "last", "said", "told", "asked", "remember", "remind", "ask", "sir", "one", "thing", "எனக்கு", "என்", "நான்", "என்ன", "உனக்கு", "epo", "eppo", "yaar", "enga", "எப்போ", "யார்", "எங்க")

    /** How a word sounds, when it's long enough for that to say something. */
    private fun sound(w: String): String? = Translit.key(w).takeIf { it.length >= 3 && w.length >= 4 }

    /** One thing remembered, ready to be compared. */
    class Page(text: String) { val roots = roots(text); val sounds = roots.mapNotNull(::sound).toSet() }

    /**
     * How well each of [pages] fits [question], 0 for not at all. A rare word says more than one that's in everything;
     * a word that only sounds alike counts for less than the word itself.
     */
    fun rank(question: String, pages: List<Page>): DoubleArray {
        val q = roots(question); val out = DoubleArray(pages.size); if (q.isEmpty() || pages.isEmpty()) return out
        val n = pages.size.toDouble()
        for (w in q) {
            val s = sound(w); var hit = 0; var near = 0
            for (p in pages) if (w in p.roots) hit++ else if (s != null && s in p.sounds) near++
            if (hit + near == 0) continue
            val worth = kotlin.math.ln(1.0 + n / (hit + near)) * (if (hit + near > maxOf(3.0, n / 4) && n > 12) 0.35 else 1.0)
            for ((i, p) in pages.withIndex()) if (w in p.roots) out[i] += worth else if (s != null && s in p.sounds) out[i] += worth * 0.6
        }
        return out
    }
}
