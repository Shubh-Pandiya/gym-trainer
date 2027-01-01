package com.shubhpandiya.gymtrainer

enum class EnergyEquation(val label: String, val offset: Int) {
    MALE("Original male equation", 5), FEMALE("Original female equation", -161)
}
data class NutritionEstimate(val maintenance: Double, val target: Double, val protein: Double, val fat: Double, val carbs: Double)

fun estimateNutrition(age: Int, height: Double, weight: Double, equation: EnergyEquation, activity: ActivityFactor,
    goal: NutritionGoal, adjustment: Int, proteinPerKg: Double, fatFraction: Double): NutritionEstimate {
    require(age in 18..120 && height in 100.0..250.0 && weight in 30.0..350.0) { "Enter adult age, height in cm and weight in kg." }
    require(activity.factor in 1.0..2.5 && adjustment in goal.adjustments.first()..goal.adjustments.last() &&
        proteinPerKg in goal.protein.first()..goal.protein.last() && fatFraction in goal.fat.first()..goal.fat.last()) {
        "Choose values within the displayed ranges."
    }
    val rest = 10 * weight + 6.25 * height - 5 * age + equation.offset
    val maintenance = rest * activity.factor
    val target = maintenance + adjustment
    val protein = weight * proteinPerKg
    val fat = target * fatFraction / 9
    val carbs = (target - protein * 4 - fat * 9) / 4
    require(rest > 0 && target >= rest && carbs > 0) {
        "These inputs do not give a useful estimate. Skip the calculation or choose a less restrictive option."
    }
    return NutritionEstimate(maintenance, target, protein, fat, carbs)
}
