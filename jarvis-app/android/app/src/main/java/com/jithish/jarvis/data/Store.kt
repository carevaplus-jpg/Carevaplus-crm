package com.jithish.jarvis.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.jithish.jarvis.core.BrainSettings
import com.jithish.jarvis.core.JarvisJson
import com.jithish.jarvis.core.Providers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted store. The key lives in the phone's Android Keystore and never leaves it,
 * so API keys and JARVIS's memory of you are unreadable outside this app.
 *
 * 3.2.0: asking the Keystore takes many milliseconds each time, and JARVIS reads a dozen things as it
 * starts. So the Keystore now guards one working key, opened once, and that key does the rest at once.
 * What older versions kept is still read, and is kept the new way when it's next saved.
 */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_secure", Context.MODE_PRIVATE)

    private val guard: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    private fun lock(key: SecretKey, data: ByteArray): String = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key); Base64.encodeToString(iv + doFinal(data), Base64.NO_WRAP) }
    private fun open(key: SecretKey, stored: String): ByteArray { val d = Base64.decode(stored, Base64.NO_WRAP); return Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, d, 0, 12)); doFinal(d, 12, d.size - 12) } }

    /** The working key: made once, kept locked by the Keystore. Null when the Keystore can't open it just now: then nothing is overwritten and the slow way is used. */
    private val work: SecretKey? by lazy {
        val kept = prefs.getString(WORK, null)
        val raw = if (kept == null) ByteArray(32).also { java.security.SecureRandom().nextBytes(it); prefs.edit().putString(WORK, lock(guard, it)).commit() }
            else (1..3).firstNotNullOfOrNull { n -> runCatching { open(guard, kept) }.getOrElse { Thread.sleep(40L * n); null } }
        raw?.let { javax.crypto.spec.SecretKeySpec(it, "AES") }
    }

    @Synchronized fun put(name: String, value: String?) {
        if (value.isNullOrEmpty()) { prefs.edit().remove(name).apply(); return }
        val data = value.toByteArray(Charsets.UTF_8); val w = work
        prefs.edit().putString(name, if (w != null) NEW + lock(w, data) else lock(guard, data)).apply()
    }

    @Synchronized fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return runCatching { String(if (stored.startsWith(NEW)) open(work!!, stored.substring(NEW.length)) else open(guard, stored), Charsets.UTF_8) }.getOrNull()
    }

    companion object { private const val ALIAS = "jarvis_main_key"; private const val WORK = "_work"; private const val NEW = "2:" }
}

@Serializable
data class AppSettings(
    val keys: Map<String, String> = emptyMap(),
    val models: Map<String, List<String>> = emptyMap(),
    val customBaseUrl: String = "",
    val customModel: String = "",
    val customFirst: Boolean = false,
    /** "en-IN" or "ta-IN". */
    val listenLanguage: String = "en-IN",
    val preferOnDeviceListening: Boolean = true,
    val speakReplies: Boolean = true,
    val speechRate: Float = 1.0f,
    val voiceEn: String = "",
    val voiceTa: String = "",
    val wakeEnabled: Boolean = false,
    /** 0 = low, 1 = medium, 2 = high sensitivity. */
    val wakeSensitivity: Int = 1,
    val keepPrivateOnPhone: Boolean = true,
    val privateWords: List<String> = emptyList(),
    val ownerName: String = "",
    val followUpListening: Boolean = true,
    // 0.2.0
    val customVision: Boolean = false,
    val speechPitch: Float = 1.0f,
    val sounds: Boolean = true,
    /** "glass" (0.5 Liquid Glass), "god" (0.4 voice mode), "hud" (0.3 arc HUD), "hologram" (3D) or "orb" (0.1). */
    val homeLook: String = "glass",
    val gestures: Boolean = false,
    val eyeControl: Boolean = false,
    val showCameraMirror: Boolean = true,
    /** Which phone model to use (see OfflineModels), and whether JARVIS may use it. Off by default. */
    val offlineModel: String = "",
    val offlineEnabled: Boolean = false,
    // 0.3.0
    /** "butler" (film-style, default) or "friend" (the 0.1 manner). */
    val persona: String = "butler",
    /** How JARVIS addresses the owner. */
    val addressAs: String = "sir",
    /** Prefer a British English voice when no English voice is chosen. */
    val britishVoice: Boolean = true,
    /** What JARVIS does when woken: "voice" ("Yes, sir?") or "chime". */
    val wakeReply: String = "voice",
    /** Speak a status briefing on the first talk of the morning. */
    val morningBriefing: Boolean = true,
    /** Speak up on its own about low battery and events coming up. */
    val headsUps: Boolean = true,
    /** Keep listening after every answer, not only after questions. */
    val conversationMode: Boolean = true,
    /** Say "Hey Jarvis" while it's talking to interrupt. */
    val bargeIn: Boolean = true,
    /** City for weather; empty means use the phone's location. */
    val weatherPlace: String = "",
    /** Set once so 0.2 users see the new HUD look after updating. */
    val lookUpgraded03: Boolean = false,
    // 0.4.0: voice first
    /** The neural voice, like "studio/george" or "alan"; empty means the phone's own voice. */
    val neuralVoice: String = "",
    /** Keep listening for "Hey Jarvis" with the screen off or locked. */
    val screenOffWake: Boolean = true,
    /** Light the screen and show the full-screen voice mode when woken, even over the lock screen. */
    val wakeScreen: Boolean = true,
    /** Set once so 0.3 users see the new God mode look after updating. */
    val lookUpgraded04: Boolean = false,
    /** Set once so 0.4 users see the Liquid Glass look after updating. */
    val lookUpgraded05: Boolean = false,
    // 0.6.0
    /** Which microphone input the wake word last heard sound on (see WakeService.INPUTS). */
    val wakeMicInput: Int = 0,
    /** 0 off, 1 normal, 2 very proactive: briefings on unlock, rain, bedtime and 30-minute heads-ups. */
    val proactive: Int = 2,
    /** Check for new JARVIS versions and install them. */
    val autoUpdate: Boolean = true,
    /** Siri-style colour glow round the screen edge, over other apps, while JARVIS listens. */
    val siriGlow: Boolean = true,
    // 0.7.0: alive and always on
    /** A small glowing orb that floats over other apps; tap it to talk. */
    val floatingOrb: Boolean = true,
    /** Where the orb sits: which side (0 left, 1 right) and how far down the screen (0 to 1). */
    val orbSide: Int = 1,
    val orbHeight: Float = 0.62f,
    /** Answer in the owner's own mix of Tamil and English. */
    val mirrorLanguage: Boolean = true,
    /** Listen for Tamil and English together and follow switches mid-sentence (Android 14+). */
    val listenBoth: Boolean = true,
    /** Calmer at night, brisk in the morning: voice pace, loudness and colours follow the time of day. */
    val moods: Boolean = true,
    /** Remember people, past chats and routines (kept on the phone). */
    val lifeMemory: Boolean = true,
    /** Offer routines JARVIS has noticed ("you usually play music around now"). */
    val routineOffers: Boolean = true,
    /** Only the owner's voice opens private things after "Hey Jarvis". */
    val voiceId: Boolean = false,
    /** Wave to wake and swipe to skip songs with the front camera, while the screen is on. */
    val handMotions: Boolean = false,
    /** The owner's Sony TV: its address on the home Wi-Fi and the IP control code. */
    val tvAddress: String = "",
    val tvCode: String = "",
    /** 1.2.0: how the TV is reached: "rest" (Sony web control), "gtv" (Google TV remote), "sip" (Sony Simple IP control). */
    val tvLink: String = "",
    /** JARVIS's own key and certificate for the Google TV link, and the paired TV's certificate fingerprint. */
    val tvGtvId: String = "",
    val tvGtvPin: String = "",
    /** The TV answers Sony's Simple IP control (power, volume, inputs, keys). */
    val tvSimpleIp: Boolean = false,
    /** What the TV calls itself, for messages. */
    val tvName: String = "",
    /** The owner's Windows computer running JARVIS PC Link: its address and code. */
    val pcAddress: String = "",
    val pcCode: String = "",
    /** Set once so 0.6 users get the 0.7 friend manner. */
    val upgraded07: Boolean = false,
    // 0.8.0: voice-first JARVIS.
    /** Which voice speaks: phone, neural (on the phone), elevenlabs or server. */
    val voiceEngine: String = "neural",
    val elevenKey: String = "",
    /** The original "JARVIS (original)" voice the owner chose on Dec 21 (in their own ElevenLabs account). */
    val elevenVoiceId: String = "dWexhrC8H0N83L6zRhuQ",
    val elevenModel: String = "eleven_flash_v2_5",
    /** 4.1.0: Tamil in the ElevenLabs voice too. It uses the plan's credits like English does, so it waits for the owner to switch it on. */
    val elevenTamil: Boolean = false,
    /** An OpenAI-style speech server the owner runs, e.g. next to OpenJarvis. */
    val voiceServer: String = "",
    val voiceServerVoice: String = "bm_george",
    val voiceServerKey: String = "",
    /** Shorter pauses before JARVIS answers. */
    val quickTurns: Boolean = true,
    /** Say who's calling and who messaged. */
    val announceCalls: Boolean = true,
    val announceMessages: Boolean = true,
    /** Read the message itself too, only while the phone is unlocked. */
    val announceText: Boolean = false,
    /** Play short acknowledgements ("Yes, sir?") from ready-made sound, with no delay. */
    val instantAcks: Boolean = true,
    val upgraded08: Boolean = false,
    val upgraded20: Boolean = false,
    /** Two quick claps wake JARVIS (while "Hey Jarvis" is on). */
    val clapWake: Boolean = true,
    /** "Daddy's home": a welcome when you get home or say "I'm home". */
    val homecoming: Boolean = true,
    /** Switch the TV on as part of the welcome home. */
    val homecomingTv: Boolean = true,
    val lastAwayMs: Long = 0,
    val lastWelcomeMs: Long = 0,
    // 0.9.0
    /** Reminders that ring like an alarm, as JSON (see core Reminders). */
    val reminders: String = "[]",
    /** Guide mode: point at what to tap instead of doing it. */
    val guideMode: Boolean = false,
    // 1.0.0: live agent
    /** JARVIS may carry out jobs in other apps step by step (needs Screen access). */
    val liveAgent: Boolean = true,
    /** The owner's OpenAI API key, for GPT-6.3 Astra on hard jobs. Paid by them per use. */
    val openaiKey: String = "",
    /** When to use Astra: "hard" (only jobs JARVIS judges hard), "always", or "never". */
    val astraUse: String = "hard",
    val liveMaxSteps: Int = 25,
    /** Astra spending so far in this app, in millionths of a dollar. */
    val astraSpentMicros: Long = 0,
    // 2.0.0
    /** What JARVIS does by itself at set times, as JSON (see core DailyRoutines). */
    val dailyRoutines: String = "[]",
    // 3.0.0
    /** What still needs one quick yes: paying, deleting for good, and (off) sending, calling and posting. */
    val askPay: Boolean = true,
    val askErase: Boolean = true,
    val askReach: Boolean = false,
    /** Pick up lasting things the owner says about themselves, and look back over talks for them. */
    val learn: Boolean = true,
    val learnFromTalks: Boolean = true,
    /** The TV's network card, to wake it from deep sleep. */
    val tvMac: String = "",
    /** Orders kept for a later time, as JSON (see engine LaterAlarms). */
    val laters: String = "[]",
    /** Which app each person is usually messaged on, and the one used otherwise ("" = WhatsApp when it's there). */
    val messageApps: Map<String, String> = emptyMap(),
    val messageApp: String = "",
    /** Keys for connected apps that aren't kept elsewhere, and apps switched off. */
    val appKeys: Map<String, String> = emptyMap(),
    val appsOff: Set<String> = emptySet(),
    /** Services added by their address, as JSON (see core ExtraApps). */
    val extraApps: String = "[]",
    val upgraded30: Boolean = false,
    // 3.1.0
    /** Keep what the owner puts right, and use it next time. */
    val learnFixes: Boolean = true,
    /** Notice messages the owner hasn't answered, after this many minutes, and get replies ready. */
    val followUps: Boolean = true,
    val followMinutes: Int = 120,
    /** Let the cloud brain write those replies; it never sees names, numbers or private messages. */
    val followCloud: Boolean = true,
    // 3.2.0
    /** Signed in with ChatGPT, and which of the plan's models to think with: a quick one for talk, a strong one for hard jobs. */
    val planSignedIn: Boolean = false,
    val planOn: Boolean = true,
    val planModel: String = "",
    val planName: String = "",
    val planDeep: String = "",
    val planDeepName: String = "",
    /** At most this many requests a week from the plan; 0 for no ceiling of JARVIS's own. */
    val planCap: Int = 500,
    /** Let JARVIS use the plan for things it starts by itself. Off until the owner says so. */
    val planUnasked: Boolean = false,
    val planFirst: Boolean = true,
    /** The purple light and the arrow while JARVIS works in other apps. */
    val workLight: Boolean = true,
    val upgraded32: Boolean = false,
    val upgraded34: Boolean = false,
    /** 3.3.0: how quickly it works in other apps, and whether a message is held for a breath before it goes. */
    val pace: String = "steady",
    val sendBreath: Boolean = true,
    /** 3.7.0: the TV's screen may name the jobs, and show what's said to the phone; what's said into the remote may do everything. */
    val wallNames: Boolean = true,
    val wallTalk: Boolean = true,
    val wallTrust: Boolean = false,
    /** 4.0.0: the character: over other apps in place of the orb, on the home screen, who it is and where it stands. */
    val personOn: Boolean = true,
    val personHome: Boolean = true,
    val personWho: String = "future",
    val personX: Float = 0.84f,
    val personY: Float = 0.46f,
    val personSize: Float = 0.42f,
    /** It may dance when music starts. */
    val personMoves: Boolean = true,
    val tvPerson: com.jithish.jarvis.persona.TvPerson = com.jithish.jarvis.persona.TvPerson(),
) {
    val askRules get() = com.jithish.jarvis.core.AskRules(askPay, askErase, askReach)

    val planReady: Boolean get() = planSignedIn && planOn && planModel.isNotBlank()

    fun brain() = BrainSettings(keys, models, customBaseUrl, customModel, customFirst, customVision,
        plan = if (planReady) com.jithish.jarvis.core.ChatGptPlan.route(planModel, planName.ifBlank { planModel }) else null, planFirst = planFirst)

    val wakeThreshold: Float get() = when (wakeSensitivity) { 0 -> 0.7f; 2 -> 0.35f; else -> 0.5f }

    val hasCloudKey: Boolean get() = Providers.all.any { keys[it.id]?.isNotBlank() == true } || customBaseUrl.isNotBlank() || planReady
}

/** All settings, saved encrypted, as a flow the screens can watch. */
class SettingsRepo(private val store: SecureStore) {
    private val state = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = state.asStateFlow()
    val value: AppSettings get() = state.value

    @Synchronized fun update(change: (AppSettings) -> AppSettings) {
        val next = change(state.value)
        state.value = next
        store.put(KEY, JarvisJson.encodeToString(AppSettings.serializer(), next))
    }

    private fun load(): AppSettings = store.get(KEY)?.let {
        runCatching { JarvisJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull()
    } ?: AppSettings()

    companion object { private const val KEY = "settings_v1" }
}
