package com.github.dm17ryk.smartaikeyboard.llm.catalog

import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelLimits
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem

/**
 * Whether a catalogue model would run on this phone (#327), before its files are known: its size is
 * worked out from its parameter count and the quantisation, then checked as part 1 checks a file
 * ([ModelLimits]). The exact size shows on the model's page and before a download starts.
 */
object ModelFit {
    /** The quantisation shown for a model when the Quant filter has none: a good size for a phone first. */
    val PREFERRED = listOf("Q4_K_M", "Q4_0", "Q4_K_S", "IQ4_NL", "IQ4_XS", "Q5_K_M", "Q5_K_S", "Q6_K", "Q8_0")

    /** Bits a weight takes in each quantisation, roughly (llama.cpp's figures), for a size estimate. */
    private val BITS_PER_WEIGHT = mapOf(
        "Q2_K" to 3.35, "Q3_K_S" to 3.5, "Q3_K_M" to 3.91, "Q3_K_L" to 4.27, "IQ4_XS" to 4.25, "IQ4_NL" to 4.5,
        "Q4_0" to 4.55, "Q4_K_S" to 4.58, "Q4_K_M" to 4.89, "Q5_0" to 5.54, "Q5_K_S" to 5.54, "Q5_K_M" to 5.69,
        "Q6_K" to 6.56, "Q8_0" to 8.5, "F16" to 16.0, "BF16" to 16.0, "F32" to 32.0,
    )
    private const val UNKNOWN_BITS = 8.5
    private const val BITS_PER_BYTE = 8

    /** The quantisation to show for [model]: [wanted] when it has it, else the first of [PREFERRED], else its first. */
    fun quantFor(model: CatalogModel, wanted: String? = null): String? =
        wanted?.takeIf { it in model.quants } ?: PREFERRED.firstOrNull { it in model.quants } ?: model.quants.firstOrNull()

    /** About how big a file of [parameters] in [quant] is; 0 when the parameter count is not known. */
    fun estimate(parameters: Long, quant: String?): Long =
        if (parameters <= 0) 0 else (parameters * (BITS_PER_WEIGHT[quant] ?: UNKNOWN_BITS) / BITS_PER_BYTE).toLong()

    fun estimate(model: CatalogModel, quant: String?): Long = estimate(model.parameters, quant)

    /** Why [model] in [quant] would not run on [phone], or null when it would. Greyed on the page with this. */
    fun problem(model: CatalogModel, quant: String?, phone: ModelImport.Phone): ModelProblem? {
        if (!model.hasChatTemplate) return ModelProblem.NotChat
        val size = estimate(model, quant)
        if (size <= 0) return null
        return ModelLimits.memoryProblem(size, phone.totalRamBytes) ?: ModelLimits.spaceProblem(size, phone.freeBytes)
    }
}

/** One of "For this phone"'s picks: [model] in [quant], about [sizeBytes]. */
data class Pick(val tier: Tier, val model: CatalogModel, val quant: String, val sizeBytes: Long) {
    /**
     * The three picks, by how much of what the phone can hold they take: [Fast] up to a third of it,
     * [Balanced] up to two thirds, [Best] the rest.
     */
    enum class Tier(val label: String, val upTo: Double) {
        FAST("Fast", 1.0 / 3),
        BALANCED("Balanced", 2.0 / 3),
        BEST("Best", 1.0),
    }
}

/**
 * "For this phone" (#327): three models that fit, chosen by the phone's memory and free room. Of the
 * models that run here (a chat template, not gated, a known size, room in memory and storage), each
 * tier takes the most downloaded one of its share of the room. The filters narrow it like the list.
 */
object PhonePicks {
    /** The most a model may take on [phone]: its share of memory, and the free room less what must stay free. */
    fun room(phone: ModelImport.Phone): Long {
        val memory = if (phone.totalRamBytes > 0) (phone.totalRamBytes * ModelLimits.MAX_RAM_SHARE).toLong() else Long.MAX_VALUE
        return minOf(memory, phone.freeBytes - ModelLimits.SPARE_BYTES).coerceAtLeast(0)
    }

    /** The picks among [models] (already searched and filtered), Fast first; a tier with no model is left out. */
    fun picks(models: List<CatalogModel>, phone: ModelImport.Phone, quant: String? = null): List<Pick> {
        val room = room(phone)
        if (room <= 0) return emptyList()
        val candidates = models.filter { !it.gated && it.hasChatTemplate }.mapNotNull { model ->
            val q = ModelFit.quantFor(model, quant) ?: return@mapNotNull null
            val size = ModelFit.estimate(model, q)
            if (size <= 0 || size > room || ModelFit.problem(model, q, phone) != null) null else Triple(model, q, size)
        }
        val taken = HashSet<String>()
        var floor = 0L
        return Pick.Tier.entries.mapNotNull { tier ->
            val ceiling = (room * tier.upTo).toLong()
            val best = candidates.filter { it.third in (floor + 1)..ceiling && it.first.repo !in taken }
                .maxWithOrNull(compareBy<Triple<CatalogModel, String, Long>> { it.first.downloads }.thenBy { it.first.repo })
            floor = ceiling
            best?.let {
                taken += it.first.repo
                Pick(tier, it.first, it.second, it.third)
            }
        }
    }
}
