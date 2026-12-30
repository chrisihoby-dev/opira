package org.opira.mobile.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.floats.shouldBeGreaterThanOrEqual
import io.kotest.matchers.maps.shouldBeEmpty

private const val TEXT_CONTRAST = 4.5f
private const val OUTLINE_CONTRAST = 3f
private val WHITE = Color.White

private fun contrast(first: Color, second: Color): Float {
    val (dark, light) = listOf(first.luminance(), second.luminance()).sorted()
    return (light + 0.05f) / (dark + 0.05f)
}

/** The colours of a scheme or a palette by name, read from the class so that one added later is checked too. */
private fun Any.colors(): Map<String, Color> = javaClass.methods
    .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
    .associate { it.name.removePrefix("get").substringBefore('-') to Color((it.invoke(this) as Long).toULong()) }

class ThemeColorsTest : BehaviorSpec({

    listOf(
        "light" to (LightPalette to DarkPalette),
        "dark" to (DarkPalette to LightPalette),
    ).forEach { (name, palettes) ->
        val (palette, inverse) = palettes
        val scheme = palette.toColorScheme(inverse)

        Given("the $name theme") {
            Then("every slot of its colour scheme holds one of our colours, never Material's own purple or pink") {
                val ours = palette.colors().values + inverse.colors().values + Color.Black
                scheme.colors().keys shouldContainAll listOf("Primary", "TertiaryFixedDim")
                scheme.colors().filterValues { it !in ours }.shouldBeEmpty()
            }

            Then("every text can be read on the surfaces it is used on") {
                val surfaces = listOf(palette.page, palette.card, palette.raised, palette.soft)
                val pairs = surfaces.flatMap { surface ->
                    listOf(palette.text, palette.textSecondary, palette.muted).map { it to surface }
                } + listOf(palette.page, palette.card, palette.raised).map { palette.action to it } + listOf(
                    scheme.onPrimary to scheme.primary,
                    scheme.onPrimaryContainer to scheme.primaryContainer,
                    scheme.onSecondary to scheme.secondary,
                    scheme.onSecondaryContainer to scheme.secondaryContainer,
                    scheme.onError to scheme.error,
                    scheme.onErrorContainer to scheme.errorContainer,
                    scheme.inverseOnSurface to scheme.inverseSurface,
                    scheme.inversePrimary to scheme.inverseSurface,
                    palette.success to palette.successSoft,
                    palette.success to palette.card,
                    palette.warning to palette.warningSoft,
                    palette.warning to palette.card,
                    palette.text to palette.successSoft,
                    palette.text to palette.warningSoft,
                    palette.text to palette.dangerSoft,
                    palette.text to palette.actionSoft,
                ) + palette.banner.map { WHITE to it }

                pairs.forEach { (text, surface) ->
                    withClue("$text on $surface") { contrast(text, surface) shouldBeGreaterThanOrEqual TEXT_CONTRAST }
                }
            }

            Then("the outline of a field stands out from the page and the card") {
                listOf(palette.page, palette.card).forEach {
                    contrast(palette.outline, it) shouldBeGreaterThanOrEqual OUTLINE_CONTRAST
                }
            }
        }
    }
})
