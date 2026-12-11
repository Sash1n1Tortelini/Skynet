package com.macedonga.visor.stage

import com.macedonga.visor.core.identity.look.GlassesLook

/** A frame Visor has a model for, and the Meta style codes it covers. */
enum class FrameModel(val asset: String, val styles: Set<String>) {
    WAYFARER("glasses.glb", setOf("wayfarer", "wayfarer_large"))
}

/** Whether Visor has a model of [look]'s frame; an unknown look gets the one there is. */
fun modelled(look: GlassesLook?): Boolean = look?.style?.lowercase()?.let { style -> FrameModel.entries.any { style in it.styles } } ?: true

/** [look]'s material variants, best first: colour and lens, colour and tint, then the finish and tint every model has. */
fun variantsOf(look: GlassesLook?): List<String> {
    val color = look?.color?.lowercase()
    val tint = lensTint(look?.lens)
    val finish = if (color?.startsWith("matte") == true) "matte" else "shiny"
    // Havana and other tortoiseshells have their own frame. Skynet: so have caramel and clear acetate (showing the
    // electronics inside), jean blue and chalky grey. Any other colour gets the black one, shiny or matte.
    val frame = when {
        color == null -> finish
        TORTOISE.any { it in color } -> "havana"
        AMBER.any { it in color } -> "amber"
        CLEAR.any { it in color } -> "clear"
        JEANS.any { it in color } -> "jeans"
        CHALK.any { it in color } -> "chalk"
        else -> finish
    }
    return listOfNotNull(
        color?.let { c -> look.lens?.let { "${c}_${it.lowercase()}" } },
        color?.let { "${it}_$tint" },
        "${frame}_$tint",
        "${finish}_$tint",
    ).distinct()
}

private val TORTOISE = listOf("havana", "habana", "tortoise")
private val AMBER = listOf("caramel", "brown", "amber", "honey", "copper", "bronze")
private val CLEAR = listOf("transparent", "clear", "crystal")
private val JEANS = listOf("jean", "denim", "blue", "navy")
private val CHALK = listOf("chalk", "grey", "gray", "sand", "stone", "white")

/**
 * Lenses as a model can tint them: blues and sapphires blue, G15 and other greens green, Skynet: browns and ambers
 * brown; clear ones clear, any other dark, Transitions too.
 */
private fun lensTint(lens: String?): String = lens?.lowercase().let {
    when {
        it == null -> "clear"
        "blue" in it || "sapphire" in it -> "blue"
        "g15" in it || "green" in it || "emerald" in it -> "green"
        "brown" in it || "amber" in it || "bronze" in it || "copper" in it -> "brown"
        "transitions" in it -> "graphite"
        it.startsWith("clear") -> "clear"
        else -> "graphite"
    }
}
