package com.jithish.jarvis.core

/** A small open model that can run on the phone itself, downloaded only if the owner asks. */
data class LocalModel(
    val id: String,
    val label: String,
    val file: String,
    val url: String,
    val bytes: Long,
    val note: String,
)

object OfflineModels {
    // Qwen's own GGUF files on Hugging Face (Apache 2.0). Sizes from the repo listing, Dec 2026.
    val SMALL = LocalModel(
        "qwen2.5-0.5b", "Small · Qwen2.5 0.5B", "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        491_400_032L, "Fast on most phones. Simple answers in English; weak at Tamil.",
    )
    val BETTER = LocalModel(
        "qwen2.5-1.5b", "Better · Qwen2.5 1.5B", "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        1_117_320_736L, "Smarter and a little better at Tamil. Needs a phone with 6 GB RAM or more.",
    )
    val all = listOf(SMALL, BETTER)
    fun byId(id: String) = all.firstOrNull { it.id == id }

    /** The system prompt for the phone model: shorter, since small models follow less. */
    fun shortSystem(full: String): String =
        full.lineSequence().filterNot { it.contains("tool", ignoreCase = true) }.joinToString("\n").take(1800) +
            "\nYou are running offline on the phone, so you can't use tools or the internet right now. Keep answers to two sentences."
}
