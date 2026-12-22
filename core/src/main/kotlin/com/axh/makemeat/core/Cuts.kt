package com.axh.makemeat.core

import kotlinx.serialization.Serializable
import kotlin.math.pow

/**
 * How pink the middle is. This is cooking convention, not safety advice, and is kept apart from [SafetyRules].
 *
 * Ranges are peak temperatures for beef and lamb from Aliza Green, "Field Guide to Meat" (2005), pp. 294-295,
 * as tabulated in https://en.wikipedia.org/wiki/Doneness (read 2026-12-22). [targetC] is about the middle of each.
 */
@Serializable
enum class Doneness(val label: String, val targetC: Int, val range: String) {
  RARE("Rare", 54, "52 to 55 °C"),
  MEDIUM_RARE("Medium rare", 57, "55 to 60 °C"),
  MEDIUM("Medium", 63, "60 to 65 °C"),
  MEDIUM_WELL("Medium well", 67, "65 to 69 °C"),
  WELL_DONE("Well done", 71, "71 °C or more"),
}

/**
 * [shape] is 0 for a flat piece heated from both sides, 1 for a long round one and 2 for a ball.
 * Size and shape are only starting guesses for the estimate, which the live curve then corrects.
 */
data class Cut(
  val id: String,
  val meat: String,
  val name: String,
  val mayBePink: Boolean,
  val us: UsMinimum,
  val defaultGrams: Int,
  val defaultOvenC: Int,
  internal val shape: Double,
  internal val radiusAt1Kg: Double,
  internal val fixedRadius: Boolean = false,
) {
  val label get() = "$meat: ${name.lowercase()}"

  internal fun radius(grams: Int): Double =
    if (fixedRadius) radiusAt1Kg else radiusAt1Kg * (grams.coerceAtLeast(50) / 1000.0).pow(1.0 / 3)
}

object Cuts {
  private fun joint(id: String, meat: String, name: String, pink: Boolean, us: UsMinimum, grams: Int, oven: Int = 180, radius: Double = 0.038) =
    Cut(id, meat, name, pink, us, grams, oven, 1.0, radius)

  private fun flat(id: String, meat: String, name: String, pink: Boolean, us: UsMinimum, grams: Int, halfThickness: Double, oven: Int = 200) =
    Cut(id, meat, name, pink, us, grams, oven, 0.2, halfThickness, fixedRadius = true)

  private fun bird(id: String, meat: String, name: String, grams: Int, radius: Double = 0.034) =
    Cut(id, meat, name, false, UsMinimums.poultry, grams, 180, 1.2, radius)

  val all = listOf(
    joint("beef-joint", "Beef", "Roasting joint", true, UsMinimums.wholeCut, 1500),
    joint("beef-rib", "Beef", "Rib joint", true, UsMinimums.wholeCut, 2500),
    joint("beef-fillet", "Beef", "Whole fillet", true, UsMinimums.wholeCut, 1000, 200, 0.032),
    flat("beef-steak", "Beef", "Steak", true, UsMinimums.wholeCut, 250, 0.0125),
    joint("beef-rolled", "Beef", "Rolled joint", false, UsMinimums.wholeCut, 1500),
    joint("beef-mince", "Beef", "Meatloaf", false, UsMinimums.minced, 900),
    flat("beef-burger", "Beef", "Burger", false, UsMinimums.minced, 150, 0.0125),
    joint("lamb-leg", "Lamb", "Leg", true, UsMinimums.wholeCut, 2000),
    joint("lamb-shoulder", "Lamb", "Shoulder", true, UsMinimums.wholeCut, 2000, 170),
    joint("lamb-rack", "Lamb", "Rack", true, UsMinimums.wholeCut, 700, 200, 0.032),
    flat("lamb-steak", "Lamb", "Steak or chop", true, UsMinimums.wholeCut, 200, 0.0125),
    joint("lamb-rolled", "Lamb", "Rolled joint", false, UsMinimums.wholeCut, 1500),
    joint("pork-joint", "Pork", "Loin or leg joint", false, UsMinimums.wholeCut, 1800),
    joint("pork-shoulder", "Pork", "Shoulder", false, UsMinimums.wholeCut, 2000, 160),
    joint("pork-belly", "Pork", "Belly", false, UsMinimums.wholeCut, 1500, 180, 0.030),
    joint("pork-fillet", "Pork", "Fillet", false, UsMinimums.wholeCut, 500, 200, 0.034),
    flat("pork-chop", "Pork", "Chop", false, UsMinimums.wholeCut, 250, 0.0125),
    joint("pork-gammon", "Pork", "Gammon or raw ham", false, UsMinimums.wholeCut, 2000),
    flat("pork-sausage", "Pork", "Sausages", false, UsMinimums.minced, 70, 0.015, 190),
    bird("chicken-whole", "Chicken", "Whole", 1600),
    flat("chicken-breast", "Chicken", "Breast", false, UsMinimums.poultry, 180, 0.015),
    flat("chicken-thigh", "Chicken", "Thigh or leg", false, UsMinimums.poultry, 200, 0.017),
    bird("turkey-whole", "Turkey", "Whole", 5000),
    bird("turkey-crown", "Turkey", "Crown", 2500, 0.038),
    bird("duck-whole", "Duck", "Whole", 2200),
    flat("duck-breast", "Duck", "Breast", false, UsMinimums.poultry, 200, 0.0125),
    bird("goose-whole", "Goose", "Whole", 5000),
    joint("venison-joint", "Venison", "Joint", false, UsMinimums.game, 1500),
    joint("rabbit-whole", "Rabbit", "Whole", false, UsMinimums.game, 1200, 180, 0.028),
    flat("fish-fillet", "Fish", "Fillet", false, UsMinimums.fish, 180, 0.0125, 190),
    joint("fish-whole", "Fish", "Whole", false, UsMinimums.fish, 1200, 190, 0.030),
    joint("ham-cooked", "Cooked ham", "Reheated", false, UsMinimums.cookedHam, 2000, 160),
  )

  val meats = all.map { it.meat }.distinct()
  fun of(meat: String) = all.filter { it.meat == meat }
  fun byId(id: String): Cut = all.firstOrNull { it.id == id } ?: error("Unknown cut $id")
}
