package com.jithish.jarvis.core

/**
 * The free cloud services JARVIS can think with. All of them speak the same OpenAI-style
 * chat API, so one client works for every one. Keys are made by the owner on each site.
 */
data class Provider(
    val id: String,
    val label: String,
    val baseUrl: String,
    /** Where the owner makes a free key. */
    val keyPage: String,
    /** Models tried in this order, best first. The owner can change them in Settings. */
    val defaultModels: List<String>,
    /** Models here that can look at pictures, best first. */
    val visionModels: List<String> = emptyList(),
)

object Providers {
    val GROQ = Provider(
        "groq", "Groq", "https://api.groq.com/openai/v1", "https://console.groq.com/keys",
        listOf("openai/gpt-oss-120b", "qwen/qwen3.8-27b", "openai/gpt-oss-20b"),
        // Groq's vision page (Dec 2026): qwen/qwen3.8-27b takes up to 3 images per request.
        visionModels = listOf("qwen/qwen3.8-27b"),
    )
    /** 3.0.0: Google's free tier (Dec 2026): roomy enough for long jobs, and it can see. */
    val GEMINI = Provider(
        "gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey",
        listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"),
        visionModels = listOf("gemini-3.8-flash"),
    )
    val CEREBRAS = Provider(
        "cerebras", "Cerebras", "https://api.cerebras.ai/v1", "https://cloud.cerebras.ai",
        // Their models page (Dec 2026): Llama 3.3 is gone, and Qwen 3.8 has no daily cap and can see. New accounts need a card on file there.
        listOf("qwen-3.8-27b", "gpt-oss-120b"),
        visionModels = listOf("qwen-3.8-27b"),
    )
    val OPENROUTER = Provider(
        "openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys",
        // Their own router takes whichever free model is up and can use tools.
        listOf("openai/gpt-oss-120b:free", "openrouter/free"),
    )
    val NVIDIA = Provider(
        "nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1", "https://build.nvidia.com",
        listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b"),
    )
    /** The owner's own model, for example on Modal. Off until a web address is set. */
    val CUSTOM = Provider("custom", "Your own model", "", "https://modal.com", emptyList())

    val all = listOf(GROQ, GEMINI, CEREBRAS, OPENROUTER, NVIDIA, CUSTOM)

    fun byId(id: String) = all.firstOrNull { it.id == id }
}

/** One place to send a question: a provider, a model and the key to use. */
data class Route(
    val providerId: String,
    val label: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
) {
    val key: String get() = "$providerId/$model"

    /** The owner's own computer: slower to start than the big clouds, and chosen on purpose, so it gets longer. */
    val own: Boolean get() = baseUrl.startsWith("http://") || baseUrl.contains(".ts.net")

    /** How many times longer than a quick cloud this one may stay silent before the next is asked too. */
    val patience: Int get() = if (own) 6 else if (providerId == ChatGptPlan.PROVIDER) 3 else 1

    /**
     * How much hidden thinking to ask for: little, so the first word comes soon. 4.1.0: Qwen thinks at length unless it's told not to,
     * which ate the answer's own room; it gets a little for jobs with tools and none for plain talk. The owner's own model is left alone.
     */
    fun effort(tools: Boolean): String? = when {
        own || providerId == Providers.CUSTOM.id || providerId == ChatGptPlan.PROVIDER -> null
        providerId == "gemini" || model.contains("gpt-oss") -> "low"
        model.contains("qwen") && providerId in setOf("groq", "cerebras") -> if (tools) "low" else "none"
        else -> null
    }
}

/** What the owner has set up: keys, model lists and the optional own model. */
data class BrainSettings(
    val keys: Map<String, String> = emptyMap(),
    val models: Map<String, List<String>> = emptyMap(),
    val customBaseUrl: String = "",
    val customModel: String = "",
    val customFirst: Boolean = false,
    /** True when the owner's own model can look at pictures too. */
    val customVision: Boolean = false,
    /** 3.2.0: the owner's ChatGPT plan, when they've signed in, and whether it's asked before the free brains. */
    val plan: Route? = null,
    val planFirst: Boolean = true,
) {
    fun routes(): List<Route> {
        val free = free(); val p = plan ?: return free
        return if (planFirst) listOf(p) + free else free + p
    }

    private fun free(): List<Route> {
        val list = mutableListOf<Route>()
        for (p in Providers.all) {
            if (p.id == Providers.CUSTOM.id) continue
            val key = keys[p.id]?.trim().orEmpty()
            if (key.isEmpty()) continue
            val models = models[p.id]?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: p.defaultModels
            models.forEach { m -> list += Route(p.id, "${p.label} · $m", p.baseUrl, m, key) }
        }
        val customUrl = customBaseUrl.trim().trimEnd('/')
        // Plain http only inside the home network or Tailscale (0.8.0), never over the open internet.
        val customHost = customUrl.substringAfter("://").substringBefore("/").substringBefore(":")
        if (customUrl.startsWith("https://") || (customUrl.startsWith("http://") && OpenJarvisLink.isPrivate(customHost))) {
            val custom = Route(
                Providers.CUSTOM.id, "Your model · ${customModel.ifBlank { "default" }}", customUrl,
                customModel.trim(), keys[Providers.CUSTOM.id]?.trim().orEmpty(),
            )
            if (customFirst) list.add(0, custom) else list += custom
        }
        return list
    }

    /** Where questions about a photo go: only models that can see. */
    fun visionRoutes(): List<Route> {
        val list = mutableListOf<Route>()
        for (p in Providers.all) {
            val key = keys[p.id]?.trim().orEmpty()
            if (key.isEmpty() || p.visionModels.isEmpty()) continue
            p.visionModels.forEach { m -> list += Route(p.id, "${p.label} vision · $m", p.baseUrl, m, key) }
        }
        if (customVision) routes().firstOrNull { it.providerId == Providers.CUSTOM.id }?.let { if (customFirst) list.add(0, it) else list += it }
        plan?.let { if (planFirst) list.add(0, it) else list += it }
        return list
    }
}
