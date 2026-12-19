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
 */
class SecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_secure", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun put(name: String, value: String?) {
        if (value.isNullOrEmpty()) { prefs.edit().remove(name).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }

    fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return runCatching {
            val data = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
            String(cipher.doFinal(data, 12, data.size - 12), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object { private const val ALIAS = "jarvis_main_key" }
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
    /** "hologram" (3D) or "orb" (the 0.1 look). */
    val homeLook: String = "hologram",
    val gestures: Boolean = false,
    val eyeControl: Boolean = false,
    val showCameraMirror: Boolean = true,
    /** Which phone model to use (see OfflineModels), and whether JARVIS may use it. Off by default. */
    val offlineModel: String = "",
    val offlineEnabled: Boolean = false,
) {
    fun brain() = BrainSettings(keys, models, customBaseUrl, customModel, customFirst, customVision)

    val wakeThreshold: Float get() = when (wakeSensitivity) { 0 -> 0.7f; 2 -> 0.35f; else -> 0.5f }

    val hasCloudKey: Boolean get() = Providers.all.any { keys[it.id]?.isNotBlank() == true } || customBaseUrl.isNotBlank()
}

/** All settings, saved encrypted, as a flow the screens can watch. */
class SettingsRepo(private val store: SecureStore) {
    private val state = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = state.asStateFlow()
    val value: AppSettings get() = state.value

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(state.value)
        state.value = next
        store.put(KEY, JarvisJson.encodeToString(AppSettings.serializer(), next))
    }

    private fun load(): AppSettings = store.get(KEY)?.let {
        runCatching { JarvisJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull()
    } ?: AppSettings()

    companion object { private const val KEY = "settings_v1" }
}
