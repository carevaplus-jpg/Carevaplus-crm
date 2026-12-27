package com.jithish.jarvis.core

/*
 * 4.1.0: the pages of Android's own Settings that have a door of their own. "Open the display settings" goes straight
 * there, instead of opening Settings, looking for the row and scrolling to it. It also saves guessing what a maker calls the row.
 */
object SettingsPages {
    /** [action] is what Android opens the page by. */
    data class Page(val name: String, val action: String)

    private fun p(name: String, action: String, words: String) = Page(name, action) to Regex("^(?:$words)$", RegexOption.IGNORE_CASE)
    private const val A = "android.settings."
    private val pages = listOf(
        p("Display settings", A + "DISPLAY_SETTINGS", """display(?: (?:and|&) (?:brightness|touch))?|screen|brightness|[td]isple[iy]?|டிஸ்ப்ளே|திரை"""),
        p("Sound settings", A + "SOUND_SETTINGS", """sounds?(?: (?:and|&) (?:vibration|haptics))?|volume|audio|ringtone|sav?un[td]|சவுண்ட்|ஒலி"""),
        p("Wi-Fi settings", A + "WIFI_SETTINGS", """wi-?\s?fi|wlan|vai[fp]ai|வை-?ஃ?பை"""),
        p("Bluetooth settings", A + "BLUETOOTH_SETTINGS", """blue\s?tooth|[pb]u?loo?[td]ooth?|புளூடூத்|ப்ளூடூத்"""),
        p("Network settings", A + "WIRELESS_SETTINGS", """networks?(?: (?:and|&) internet)?|internet|net[vw]ork|நெட்வொர்க்"""),
        p("Data usage", A + "DATA_USAGE_SETTINGS", """(?:mobile )?data(?: usage)?|[td]e(?:tt?|dd?)aa?|டேட்டா"""),
        p("Hotspot settings", A + "TETHER_SETTINGS", """(?:mobile |personal |portable )?hotspot|tethering|haa?tspaa?t|ஹாட்ஸ்பாட்"""),
        p("Airplane mode settings", A + "AIRPLANE_MODE_SETTINGS", """(?:air|aero)plane(?: mode)?|flight mode"""),
        p("Location settings", A + "LOCATION_SOURCE_SETTINGS", """location|gps|loke(?:sh|s)an|லொகேஷன்|இருப்பிடம்"""),
        p("Battery settings", "android.intent.action.POWER_USAGE_SUMMARY", """battery|power|[pb]e?a?tt?ari|பேட்டரி|பேட்டரீ"""),
        p("Battery saver settings", A + "BATTERY_SAVER_SETTINGS", """battery saver|power saving(?: mode)?"""),
        p("Storage settings", A + "INTERNAL_STORAGE_SETTINGS", """storage|i?storej|ஸ்டோரேஜ்"""),
        p("App settings", A + "MANAGE_APPLICATIONS_SETTINGS", """apps?(?: (?:management|manager|list))?|applications?|ஆப்ஸ்?"""),
        p("Default apps", A + "MANAGE_DEFAULT_APPS_SETTINGS", """default apps?"""),
        p("Notification settings", A + "NOTIFICATION_SETTINGS", """notifications?|nottipikeshan|நோட்டிபிகேஷன்"""),
        p("Do not disturb settings", A + "ZEN_MODE_SETTINGS", """do not disturb|dnd"""),
        p("Date and time settings", A + "DATE_SETTINGS", """date|time|date (?:and|&) time|clock|time ?zone"""),
        p("Language settings", A + "LOCALE_SETTINGS", """languages?|மொழி"""),
        p("Keyboard settings", A + "INPUT_METHOD_SETTINGS", """keyboards?|input|keepor[td]u|கீபோர்டு"""),
        p("Accessibility settings", A + "ACCESSIBILITY_SETTINGS", """accessibility"""),
        p("Security settings", A + "SECURITY_SETTINGS", """security|fingerprint|screen lock|lock screen|செக்யூரிட்டி"""),
        p("Privacy settings", A + "PRIVACY_SETTINGS", """privacy"""),
        p("Account settings", A + "SYNC_SETTINGS", """accounts?|sync"""),
        p("NFC settings", A + "NFC_SETTINGS", """nfc"""),
        p("VPN settings", A + "VPN_SETTINGS", """vpn"""),
        p("Cast settings", A + "CAST_SETTINGS", """cast(?:ing)?|screen ?cast"""),
        p("About phone", A + "DEVICE_INFO_SETTINGS", """about(?: (?:the |this |my )?(?:phone|device))?"""),
        p("Developer options", A + "APPLICATION_DEVELOPMENT_SETTINGS", """developers?(?: options?)?"""),
    )
    /** These are a page's whole name, without the word "settings". */
    private val whole = Regex("""^(?:about (?:the |this |my )?(?:phone|device)|developer options?)$""", RegexOption.IGNORE_CASE)
    private val front = Regex("""^(?:(?:the|my|this|phone|phone's|android)\s+)+""", RegexOption.IGNORE_CASE)
    private val named = Regex("""^(.+?)\s+(?:settings?|செட்டிங்ஸ்?|அமைப்புகள்|அமைப்பு)(?:\s+page)?$""", RegexOption.IGNORE_CASE)
    private val turned = Regex("""^settings?\s+(?:for|of|page for)\s+(?:the\s+|my\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    private val inside = Regex("""^(.+?)(?:\s+(?:page|section))?\s+(?:in|under|inside|of|from)\s+(?:the\s+|my\s+)?(?:phone(?:'s)?\s+)?settings?$""", RegexOption.IGNORE_CASE)

    /** The page [name] means, "the display settings" or "battery page in settings"; null when it's none of these. An app's own settings are not here. */
    fun of(name: String): Page? {
        val n = name.trim().trim('.', ',', '!', '"', '“', '”').replace(Regex("""\s+"""), " ").let { front.replaceFirst(it, "") }
        if (n.length !in 3..48) return null
        val what = if (whole.matches(n)) n else (inside.find(n) ?: turned.find(n) ?: named.find(n))?.groupValues?.get(1)?.trim() ?: return null
        return pages.firstOrNull { it.second.matches(front.replaceFirst(what, "")) }?.first
    }
}
