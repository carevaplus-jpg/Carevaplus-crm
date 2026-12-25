package com.jithish.jarvis.offline

/** The bridge to the llama.cpp engine built into the app (see src/main/cpp). */
object LlamaNative {
    fun interface ByteSink {
        /** Gets whole UTF-8 characters as they are made. Return false to stop. */
        fun onBytes(bytes: ByteArray): Boolean
    }

    val available: Boolean by lazy { runCatching { System.loadLibrary("jarvis_llm"); true }.getOrDefault(false) }

    external fun load(path: String, nCtx: Int, nThreads: Int, errorOut: Array<String?>): Long
    external fun generate(
        handle: Long, roles: Array<String>, contents: Array<String>, maxTokens: Int, temperature: Float,
        callback: ByteSink, errorOut: Array<String?>,
    ): ByteArray
    external fun stop(handle: Long)
    external fun free(handle: Long)
}
