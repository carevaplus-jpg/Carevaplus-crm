package com.jithish.jarvis.persona

/** What the character makes of the words: what was said to it, and what it says back. By rules, in English, Tamil and Tamil in English letters, so it costs nothing and comes at once. */
object Heart {
    private fun r(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private val laugh = r("""\b(ha ?ha+|lol|joke|funny|hilarious|comedy|kidding)\b|😂|🤣|சிரி|நகைச்சுவை|\b(siri(chu|kka|pu)?|kaamedi)\b""")
    private val love = r("""\b(love you|love it|miss you|you'?re the best|best friend|sweet of you|my dear|anbu|kadhal)\b|❤|😍|🥰|அன்பு|காதல்|நேசிக்கிறேன்""")
    private val wow = r("""\b(wow|amazing|incredible|unbelievable|no way|whoa|omg|semma|vera level|mass)\b|வாவ்|அற்புதம்|செம""")
    private val glad = r("""\b(great|good news|well done|congrat\w*|awesome|excellent|perfect|wonderful|happy|glad|birthday|won|success\w*|nice|thank(s| you)|nandri|super|magizhchi|vazhthukkal|enjoy|celebrat\w*)\b|🎉|😊|நன்றி|மகிழ்ச்சி|வாழ்த்து|சூப்பர்|நல்ல செய்தி""")
    private val proud = r("""\b(done|finished|sorted|all set|it'?s ready|completed|sent it|saved|booked|installed|mudinjithu|mudichitten)\b|முடிந்தது|முடிச்சிட்டேன்|தயார்""")
    private val sorry = r("""\b(sorry|apolog\w*|my mistake|i couldn'?t|i can'?t|couldn'?t (find|reach|open|do)|unable to|didn'?t work|failed|mannikk?anum|mudiyala)\b|மன்னிக்க|முடியவில்லை|முடியல""")
    private val sad = r("""\b(sad|passed away|died|death|funeral|lost|crying|heartbroken|lonely|bad news|unfortunately|depress\w*|sogam|kavalai)\b|😢|😭|சோகம்|இறந்து|வருத்த""")
    private val worry = r("""\b(warning|careful|danger|emergency|urgent|hospital|accident|pain|fever|risk|scam|fraud|overdue|late fee|problem|battery is low|only \d+ ?(%|per ?cent)|jaakirathai|aabathu)\b|ஆபத்து|ஜாக்கிரதை|அவசர|வலி|காய்ச்சல்""")
    private val firm = r("""\b(don'?t|never|must not|stop it|not allowed|i won'?t)\b|கூடாது""")
    private val ask = r("""\?\s*$|^(which|what|who|when|where|how|should i|shall i|do you want|would you)\b""")
    private val sleepy = r("""\b(good ?night|sleep well|sweet dreams|iniya iravu)\b|இனிய இரவு|தூங்க""")
    private val hi = r("""^\W*(hey|hi|hello|good (morning|afternoon|evening)|vanakkam|welcome back)\b|வணக்கம்""")

    /** What it feels when it hears or says [text]. [own]: its own words, where "sorry" is about itself. */
    fun of(text: String, own: Boolean): Feeling { val t = text.trim(); if (t.isEmpty()) return Feeling.Calm
        return when {
            sad.containsMatchIn(t) -> Feeling.Sad
            worry.containsMatchIn(t) -> Feeling.Worried
            own && sorry.containsMatchIn(t) -> Feeling.Sorry
            laugh.containsMatchIn(t) -> Feeling.Laugh
            love.containsMatchIn(t) -> Feeling.Love
            wow.containsMatchIn(t) -> if (own) Feeling.Excited else Feeling.Surprised
            sleepy.containsMatchIn(t) -> Feeling.Sleepy
            glad.containsMatchIn(t) -> if (t.count { it == '!' } > 1) Feeling.Excited else Feeling.Happy
            own && proud.containsMatchIn(t) -> Feeling.Proud
            own && firm.containsMatchIn(t) && t.length < 90 -> Feeling.Firm
            ask.containsMatchIn(t) -> if (own) Feeling.Curious else Feeling.Calm
            hi.containsMatchIn(t) -> Feeling.Happy
            else -> Feeling.Calm
        } }
    /** A gesture that goes with [text], or nothing. */
    fun gesture(text: String): String = when { hi.containsMatchIn(text) || r("""\b(bye|goodbye|see you|poitu varen)\b""").containsMatchIn(text) -> "wave"; r("""^\W*(yes|of course|sure|certainly|sari|aama)\b|^\W*(சரி|ஆமா)""").containsMatchIn(text) -> "yes"; r("""^\W*(no|illa|vendaam)\b[,.! ]|^\W*இல்லை""").containsMatchIn(text) -> "no"
        r("""\b(i don'?t know|not sure|no idea|hard to say|theriyala)\b|தெரிய(வில்லை|ல)""").containsMatchIn(text) -> "shrug"; r("""\b(congrat\w*|well done|bravo)\b|வாழ்த்து""").containsMatchIn(text) -> "clap"; else -> "" }
    /** Cuts an answer into sentences, so that the face changes with each and not once for all of it. */
    fun sentences(text: String): List<String> = Regex("""[^.!?\n।]+[.!?।]*""").findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
}
