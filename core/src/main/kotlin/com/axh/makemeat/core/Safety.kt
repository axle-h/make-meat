package com.axh.makemeat.core

/**
 * Safety temperatures. The figures come only from the two sources in PLAN.md:
 * UK Food Standards Agency, https://www.gov.uk/government/publications/cooking-your-food/cooking-your-food
 * US foodsafety.gov chart, https://www.foodsafety.gov/food-safety-charts/safe-minimum-internal-temperatures
 */
object SafetyRules {
  /** Recorded with each cook. Increase when a figure or the way it is applied changes. */
  const val VERSION = 1

  data class HoldPoint(val celsius: Int, val seconds: Int)

  /** The middle must reach one of these. */
  val fsa = listOf(HoldPoint(60, 2700), HoldPoint(65, 600), HoldPoint(70, 120), HoldPoint(75, 30), HoldPoint(80, 6))

  /** The probe sends whole degrees and may round up. */
  const val READING_ALLOWANCE_C = 1.0

  /** The lowest target for cooked-through meat: 70 °C for 2 minutes, plus the reading allowance. */
  const val THROUGH_FLOOR_C = 71

  /**
   * How long the middle must stay at a reading, or null if no time is long enough. Between two points
   * this uses the longer time of the cooler one, so it never claims more than the source says.
   */
  fun requiredSeconds(readingC: Double): Int? =
    fsa.lastOrNull { readingC - READING_ALLOWANCE_C >= it.celsius }?.seconds

  fun minimumTarget(setup: CookSetup): Int = if (setup.mustCookThrough) THROUGH_FLOOR_C else PINK_LOWEST_C

  /** Raises a target to the floor. Nothing in the app may use a target that has not been through here. */
  fun allowedTarget(setup: CookSetup, wanted: Int): Int = wanted.coerceIn(minimumTarget(setup), HIGHEST_C)

  /** The coolest end of "rare" in [Doneness]. Not a safety figure. */
  const val PINK_LOWEST_C = 52
  const val HIGHEST_C = 95
}

data class UsMinimum(val food: String, val celsius: Int, val note: String = "")

object UsMinimums {
  val wholeCut = UsMinimum("Beef, lamb, veal, pork, raw ham: whole cuts", 63, "then 3 min rest")
  val minced = UsMinimum("Beef, lamb, veal, pork: minced, sausages", 71)
  val poultry = UsMinimum("All poultry", 74)
  val game = UsMinimum("Rabbit, venison", 71)
  val fish = UsMinimum("Fish", 63)
  val cookedHam = UsMinimum("Cooked ham, reheated", 74, "60 °C if packed in a USDA-inspected plant")
  val all = listOf(wholeCut, minced, poultry, game, fish, cookedHam)
}

/** Adds up time spent at safe temperatures. 1.0 means the FSA rule has been measured as met. */
class HoldTime {
  var fraction = 0.0
    private set
  val complete get() = fraction >= 1.0 - 1e-9

  fun add(readingC: Double, seconds: Double) {
    val needed = SafetyRules.requiredSeconds(readingC) ?: return
    if (seconds > 0) fraction += seconds / needed
  }

  companion object {
    /**
     * A silent probe usually means nothing changed, but a dead one is silent too. Time stops counting
     * this long after the probe was last heard.
     */
    const val MAX_SILENCE_MS = 180_000L
  }
}

data class SafeFood(
  val name: String,
  val through: Boolean,
  val advice: String,
  val us: UsMinimum?,
  val keywords: String = "",
)

object SafeFoods {
  private const val THROUGH = "Cook all the way through. The middle must meet the UK time and temperature rule."
  private const val PINK = "May be pink in the middle if all of the outside is seared."

  val all = listOf(
    SafeFood("Beef: steaks and whole joints", false, PINK, UsMinimums.wholeCut, "roast sirloin rump topside fillet rib"),
    SafeFood("Lamb: steaks, chops and whole joints", false, PINK, UsMinimums.wholeCut, "leg rack shoulder mutton"),
    SafeFood("Veal: whole cuts", true, "Not named in the UK advice, so we use the cooked-through rule.", UsMinimums.wholeCut),
    SafeFood("Rolled or stuffed joints", true, THROUGH, UsMinimums.wholeCut, "beef lamb pork boned"),
    SafeFood("Pork", true, THROUGH, UsMinimums.wholeCut, "loin shoulder belly chop tenderloin fillet"),
    SafeFood("Raw ham and gammon", true, THROUGH, UsMinimums.wholeCut, "pork"),
    SafeFood("Mince, burgers and meatballs", true, THROUGH, UsMinimums.minced, "beef lamb pork ground meatloaf hamburger"),
    SafeFood("Sausages", true, THROUGH, UsMinimums.minced, "pork beef banger"),
    SafeFood("Kebabs", true, THROUGH, null, "skewer lamb chicken beef"),
    SafeFood("Liver, kidney and other offal", true, THROUGH, null, "giblets heart"),
    SafeFood("Chicken", true, THROUGH, UsMinimums.poultry, "poultry breast thigh whole wing"),
    SafeFood("Turkey", true, THROUGH, UsMinimums.poultry, "poultry crown christmas"),
    SafeFood("Duck and goose", true, THROUGH, UsMinimums.poultry, "poultry breast"),
    SafeFood("Game birds", true, THROUGH, UsMinimums.poultry, "poultry pheasant partridge grouse"),
    SafeFood("Rabbit and venison", true, "Not named in the UK advice, so we use the cooked-through rule.", UsMinimums.game, "game deer"),
    SafeFood("Fish", true, "The UK advice gives no fish temperature, so we use the cooked-through rule. The flesh should be opaque and flake easily.", UsMinimums.fish, "salmon cod trout tuna haddock"),
    SafeFood("Cooked ham, reheated", true, THROUGH, UsMinimums.cookedHam, "gammon leftovers"),
  )

  fun search(query: String): List<SafeFood> {
    val words = query.lowercase().split(' ').filter { it.isNotBlank() }
    return all.filter { food -> words.all { it in "${food.name} ${food.keywords}".lowercase() } }
  }
}
