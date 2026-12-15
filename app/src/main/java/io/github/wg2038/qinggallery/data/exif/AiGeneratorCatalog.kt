package io.github.wg2038.qinggallery.data.exif

import java.util.Locale

/**
 * How much a tool name alone tells us about a media file.
 */
internal enum class AiGeneratorCategory {
    /**
     * Generative-only tooling: seeing the bare tool name already implies synthetic media
     * (a Midjourney PNG is generated even when no Content Credentials are present).
     */
    GENERATIVE,

    /**
     * Editors that may apply AI but are also used for everyday edits. The tool name alone
     * never proves AI involvement, so it is only used as a display name once a
     * DigitalSourceType or a C2PA manifest confirms the edit.
     */
    AI_EDITOR,

    /**
     * Ordinary software (or camera hardware) that must never be reported as AI provenance.
     */
    NON_AI,
}

internal data class AiGeneratorBrand(
    val displayName: String,
    val vendor: String,
    val category: AiGeneratorCategory,
    val aliases: List<String>,
    /**
     * Legal entity that owns the product, taken from the official C2PA trust list or the
     * C2PA Conforming Products List. `null` when no authoritative source names the entity:
     * we would rather stay silent than guess a company name.
     */
    val legalName: String? = null,
)

/**
 * Single source of truth for "which tool made this file?".
 *
 * Matching is case-insensitive, normalized (underscores and repeated whitespace collapse),
 * and chooses the **longest** alias first so that "Adobe Photoshop" never resolves to
 * "Adobe" and "Google Gemini" never resolves to "Google". ASCII aliases additionally
 * require word boundaries, which keeps "Canvas" out of "Canva" and "Googleplex" out of
 * "Google". Non-ASCII aliases (Chinese brand names) fall back to plain substring matching
 * because CJK text has no word separators.
 */
internal object AiGeneratorCatalog {

    // Declared before [aliasEntries] so the object initializes top-down without nulls.
    private const val NON_ASCII_LIMIT = 0x80

    private val WHITESPACE_REGEX = Regex("\\s+")

    val brands: List<AiGeneratorBrand> = listOf(
        // ----- OpenAI -----
        AiGeneratorBrand(
            displayName = "ChatGPT",
            vendor = "OpenAI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("chatgpt"),
        ),
        AiGeneratorBrand(
            displayName = "Sora",
            vendor = "OpenAI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("sora"),
        ),
        AiGeneratorBrand(
            displayName = "OpenAI",
            vendor = "OpenAI",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "OpenAI OpCo, LLC",
            aliases = listOf("openai", "dall-e", "dall·e", "dall e", "gpt-image", "gpt-4o", "gpt4o"),
        ),

        // ----- Google -----
        AiGeneratorBrand(
            displayName = "Google",
            vendor = "Google",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "Google LLC",
            aliases = listOf("google", "google ai", "google llc", "deepmind", "pixel studio", "magic editor"),
        ),
        AiGeneratorBrand(
            displayName = "Gemini",
            vendor = "Google",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("google gemini", "gemini", "nano banana"),
        ),
        AiGeneratorBrand(
            displayName = "Imagen",
            vendor = "Google",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("google imagen", "imagen"),
        ),
        AiGeneratorBrand(
            displayName = "Veo",
            vendor = "Google",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("google veo", "veo"),
        ),

        // ----- Microsoft / Meta / xAI -----
        AiGeneratorBrand(
            displayName = "Microsoft Designer",
            vendor = "Microsoft",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf(
                "microsoft designer",
                "bing image creator",
                "image creator from designer",
            ),
        ),
        AiGeneratorBrand(
            displayName = "Copilot",
            vendor = "Microsoft",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("copilot"),
        ),
        AiGeneratorBrand(
            displayName = "Microsoft",
            vendor = "Microsoft",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("microsoft"),
        ),
        AiGeneratorBrand(
            displayName = "Meta AI",
            vendor = "Meta",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("meta ai"),
        ),
        AiGeneratorBrand(
            displayName = "Grok",
            vendor = "xAI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("grok", "xai"),
        ),

        // ----- Image generation services -----
        AiGeneratorBrand(
            displayName = "Midjourney",
            vendor = "Midjourney",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("midjourney"),
        ),
        AiGeneratorBrand(
            displayName = "Stable Diffusion",
            vendor = "Stability AI",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "Stability AI US Services Corporation",
            aliases = listOf("stable diffusion", "sdxl", "sd3", "stability ai", "dreamstudio", "stable assistant"),
        ),
        AiGeneratorBrand(
            displayName = "Stable Diffusion WebUI",
            vendor = "Stability AI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("stable diffusion webui", "automatic1111", "a1111", "sd webui", "sd.next", "vladmandic"),
        ),
        AiGeneratorBrand(
            displayName = "ComfyUI",
            vendor = "ComfyUI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("comfyui", "comfy ui"),
        ),
        AiGeneratorBrand(
            displayName = "FLUX",
            vendor = "Black Forest Labs",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("flux", "black forest labs"),
        ),
        AiGeneratorBrand(
            displayName = "NovelAI",
            vendor = "NovelAI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("novelai"),
        ),
        AiGeneratorBrand(
            displayName = "InvokeAI",
            vendor = "Invoke",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("invokeai", "invoke ai"),
        ),
        AiGeneratorBrand(
            displayName = "Fooocus",
            vendor = "Fooocus",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("fooocus"),
        ),
        AiGeneratorBrand(
            displayName = "Leonardo.Ai",
            vendor = "Leonardo",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("leonardo.ai", "leonardo ai"),
        ),
        AiGeneratorBrand(
            displayName = "Ideogram",
            vendor = "Ideogram",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("ideogram"),
        ),
        AiGeneratorBrand(
            displayName = "Recraft",
            vendor = "Recraft",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("recraft"),
        ),
        AiGeneratorBrand(
            displayName = "Playground AI",
            vendor = "Playground",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("playground ai", "playgroundai"),
        ),
        AiGeneratorBrand(
            displayName = "Krea",
            vendor = "Krea",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("krea"),
        ),
        AiGeneratorBrand(
            displayName = "Freepik",
            vendor = "Freepik",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("freepik"),
        ),
        AiGeneratorBrand(
            displayName = "Clipdrop",
            vendor = "Clipdrop",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("clipdrop"),
        ),
        AiGeneratorBrand(
            displayName = "Draw Things",
            vendor = "Draw Things",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("draw things", "drawthings"),
        ),
        AiGeneratorBrand(
            displayName = "Krita AI",
            vendor = "Krita",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("krita ai"),
        ),
        AiGeneratorBrand(
            displayName = "SwarmUI",
            vendor = "SwarmUI",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("swarmui"),
        ),
        AiGeneratorBrand(
            displayName = "Diffusers",
            vendor = "Hugging Face",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("diffusers", "hugging face", "huggingface"),
        ),
        AiGeneratorBrand(
            displayName = "Qwen Image",
            vendor = "Alibaba",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("qwen-image", "qwen image"),
        ),
        AiGeneratorBrand(
            displayName = "Seedream",
            vendor = "ByteDance",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("seedream", "seedance"),
        ),

        // ----- Video generation -----
        AiGeneratorBrand(
            displayName = "Runway",
            vendor = "Runway",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "Runway AI, Inc.",
            aliases = listOf("runwayml", "runway"),
        ),
        AiGeneratorBrand(
            displayName = "Luma",
            vendor = "Luma AI",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "Luma AI, Inc.",
            aliases = listOf("dream machine", "lumalabs", "luma"),
        ),
        AiGeneratorBrand(
            displayName = "Pika",
            vendor = "Pika",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("pika"),
        ),
        AiGeneratorBrand(
            displayName = "Haiper",
            vendor = "Haiper",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("haiper"),
        ),
        AiGeneratorBrand(
            displayName = "Kling",
            vendor = "Kuaishou",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("kling", "可灵"),
        ),
        AiGeneratorBrand(
            displayName = "Hailuo",
            vendor = "MiniMax",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("hailuo", "海螺", "minimax"),
        ),
        AiGeneratorBrand(
            displayName = "Vidu",
            vendor = "Shengshu",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("vidu"),
        ),
        AiGeneratorBrand(
            displayName = "PixVerse",
            vendor = "AIsphere",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("pixverse"),
        ),
        AiGeneratorBrand(
            displayName = "LTX",
            vendor = "Lightricks",
            category = AiGeneratorCategory.GENERATIVE,
            legalName = "Lightricks Ltd",
            aliases = listOf("lightricks", "ltx-video"),
        ),

        // ----- Adobe / desktop editors -----
        AiGeneratorBrand(
            displayName = "Adobe Firefly",
            vendor = "Adobe",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("adobe firefly", "firefly"),
        ),
        AiGeneratorBrand(
            displayName = "Adobe Photoshop",
            vendor = "Adobe",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("adobe photoshop", "photoshop"),
        ),
        AiGeneratorBrand(
            displayName = "Adobe Lightroom",
            vendor = "Adobe",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("adobe lightroom", "lightroom"),
        ),
        AiGeneratorBrand(
            displayName = "Adobe Express",
            vendor = "Adobe",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("adobe express"),
        ),
        AiGeneratorBrand(
            displayName = "Adobe",
            vendor = "Adobe",
            category = AiGeneratorCategory.AI_EDITOR,
            legalName = "Adobe Inc.",
            aliases = listOf("adobe"),
        ),
        AiGeneratorBrand(
            displayName = "Canva",
            vendor = "Canva",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("canva"),
        ),

        // ----- Phone makers -----
        AiGeneratorBrand(
            displayName = "Apple Intelligence",
            vendor = "Apple",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("apple intelligence", "image playground"),
        ),
        AiGeneratorBrand(
            displayName = "Galaxy AI",
            vendor = "Samsung",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("galaxy ai"),
        ),
        AiGeneratorBrand(
            displayName = "Apple",
            vendor = "Apple",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("apple"),
        ),
        AiGeneratorBrand(
            displayName = "Samsung",
            vendor = "Samsung",
            category = AiGeneratorCategory.NON_AI,
            legalName = "Samsung Electronics Co., Ltd.",
            aliases = listOf("samsung"),
        ),
        AiGeneratorBrand(
            displayName = "Xiaomi",
            vendor = "Xiaomi",
            category = AiGeneratorCategory.NON_AI,
            legalName = "Xiaomi Communications Co., Ltd.",
            aliases = listOf("xiaomi", "小米"),
        ),
        AiGeneratorBrand(
            displayName = "Huawei",
            vendor = "Huawei",
            category = AiGeneratorCategory.NON_AI,
            legalName = "Huawei Technologies Co., Ltd.",
            aliases = listOf("huawei", "华为"),
        ),
        AiGeneratorBrand(
            displayName = "OPPO",
            vendor = "OPPO",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("oppo", "coloros"),
        ),
        AiGeneratorBrand(
            displayName = "vivo",
            vendor = "vivo",
            category = AiGeneratorCategory.NON_AI,
            legalName = "vivo Mobile Communication Co., Ltd.",
            aliases = listOf("vivo"),
        ),
        AiGeneratorBrand(
            displayName = "Honor",
            vendor = "Honor",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("honor"),
        ),
        AiGeneratorBrand(
            displayName = "OnePlus",
            vendor = "OnePlus",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("oneplus", "一加"),
        ),

        // ----- Chinese AI ecosystem -----
        AiGeneratorBrand(
            displayName = "豆包",
            vendor = "ByteDance",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("doubao", "豆包"),
        ),
        AiGeneratorBrand(
            displayName = "即梦",
            vendor = "ByteDance",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("dreamina", "即梦", "jimeng"),
        ),
        AiGeneratorBrand(
            displayName = "醒图",
            vendor = "ByteDance",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("xingtu", "醒图"),
        ),
        AiGeneratorBrand(
            displayName = "剪映",
            vendor = "ByteDance",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("capcut", "剪映"),
        ),
        AiGeneratorBrand(
            displayName = "美图",
            vendor = "Meitu",
            category = AiGeneratorCategory.AI_EDITOR,
            aliases = listOf("meitu", "美图", "美图秀秀"),
        ),
        AiGeneratorBrand(
            displayName = "通义万相",
            vendor = "Alibaba",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("tongyi", "通义", "wanx", "万相"),
        ),
        AiGeneratorBrand(
            displayName = "文心一格",
            vendor = "Baidu",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("wenxin", "文心", "ernie"),
        ),
        AiGeneratorBrand(
            displayName = "腾讯混元",
            vendor = "Tencent",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("hunyuan", "混元"),
        ),
        AiGeneratorBrand(
            displayName = "秒画",
            vendor = "SenseTime",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("miaohua", "秒画"),
        ),
        AiGeneratorBrand(
            displayName = "CogView",
            vendor = "Zhipu",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("cogview", "zhipu", "智谱"),
        ),
        AiGeneratorBrand(
            displayName = "SkyReels",
            vendor = "Kunlun",
            category = AiGeneratorCategory.GENERATIVE,
            aliases = listOf("skyreels", "昆仑万维"),
        ),

        // ----- Hardware / capture provenance (credentials, never "AI") -----
        AiGeneratorBrand(
            displayName = "Truepic",
            vendor = "Truepic",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("truepic"),
        ),
        AiGeneratorBrand(
            displayName = "Leica",
            vendor = "Leica",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("leica"),
        ),
        AiGeneratorBrand(
            displayName = "Sony",
            vendor = "Sony",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("sony"),
        ),
        AiGeneratorBrand(
            displayName = "Nikon",
            vendor = "Nikon",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("nikon"),
        ),
        AiGeneratorBrand(
            displayName = "Canon",
            vendor = "Canon",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("canon"),
        ),
        AiGeneratorBrand(
            displayName = "Fujifilm",
            vendor = "Fujifilm",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("fujifilm"),
        ),

        // ----- Ordinary software -----
        AiGeneratorBrand(
            displayName = "Picasa",
            vendor = "Google",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("picasa"),
        ),
        AiGeneratorBrand(
            displayName = "GIMP",
            vendor = "GIMP",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("gimp"),
        ),
        AiGeneratorBrand(
            displayName = "Snapseed",
            vendor = "Google",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("snapseed"),
        ),
        AiGeneratorBrand(
            displayName = "VSCO",
            vendor = "VSCO",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("vsco"),
        ),
        AiGeneratorBrand(
            displayName = "Instagram",
            vendor = "Meta",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("instagram"),
        ),
        AiGeneratorBrand(
            displayName = "Android",
            vendor = "Google",
            category = AiGeneratorCategory.NON_AI,
            aliases = listOf("android"),
        ),
    )

    private data class AliasEntry(
        val brand: AiGeneratorBrand,
        val alias: String,
        val boundarySensitive: Boolean,
    )

    private val aliasEntries: List<AliasEntry> = brands
        .flatMap { brand -> brand.aliases.mapNotNull { alias -> toEntry(brand, alias) } }
        .sortedWith(compareByDescending<AliasEntry> { it.alias.length }.thenBy { it.alias })

    private fun toEntry(brand: AiGeneratorBrand, alias: String): AliasEntry? {
        val normalized = alias.lowercase(Locale.US).replace(WHITESPACE_REGEX, " ").trim()
        if (normalized.isEmpty()) return null
        return AliasEntry(
            brand = brand,
            alias = normalized,
            boundarySensitive = normalized.all { it.code < NON_ASCII_LIMIT },
        )
    }

    /** Longest, most specific brand match for a raw metadata string, or `null`. */
    fun find(raw: String?): AiGeneratorBrand? {
        val text = normalizeText(raw) ?: return null
        for (entry in aliasEntries) {
            if (matches(text, entry)) return entry.brand
        }
        return null
    }

    /** Brand match that excludes ordinary (non-AI) software. */
    fun findAiTool(raw: String?): AiGeneratorBrand? =
        find(raw)?.takeIf { it.category != AiGeneratorCategory.NON_AI }

    /**
     * Brand for a name read from a signing certificate. Exact legal-entity matches win,
     * then the normal alias matcher handles trading names such as "Google LLC".
     */
    fun findSigner(raw: String?): AiGeneratorBrand? {
        val text = normalizeText(raw) ?: return null
        brands.firstOrNull { brand ->
            brand.legalName != null && normalizeText(brand.legalName) == text
        }?.let { return it }
        return find(text)
    }

    /** Brand match that is safe to treat as proof of generation on its own. */
    fun findGenerativeTool(raw: String?): AiGeneratorBrand? =
        find(raw)?.takeIf { it.category == AiGeneratorCategory.GENERATIVE }

    private fun matches(text: String, entry: AliasEntry): Boolean =
        containsWord(text, entry.alias, entry.boundarySensitive)

    private fun containsWord(
        text: String,
        word: String,
        boundarySensitive: Boolean = true,
    ): Boolean {
        var from = 0
        while (true) {
            val index = text.indexOf(word, from)
            if (index < 0) return false
            if (!boundarySensitive) return true
            val beforeOk = index == 0 || !text[index - 1].isLetterOrDigit()
            val end = index + word.length
            val afterOk = end >= text.length || !text[end].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            from = index + 1
        }
    }

    private fun normalizeText(raw: String?): String? {
        val clean = raw
            ?.replace('\u0000', ' ')
            ?.replace('_', ' ')
            ?.replace(WHITESPACE_REGEX, " ")
            ?.trim()
            ?.lowercase(Locale.US)
        return clean?.takeIf { it.isNotEmpty() }
    }
}
