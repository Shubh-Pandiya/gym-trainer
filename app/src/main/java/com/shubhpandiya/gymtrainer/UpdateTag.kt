package com.shubhpandiya.gymtrainer

data class UpdateTag(val name: String, val code: Int) {
    val assetName get() = "gym-trainer-$code.apk"
    fun isNewerThan(installedCode: Int) = code > installedCode

    companion object {
        private val pattern = Regex("""v((?:0|[1-9][0-9]{0,5})\.(?:0|[1-9][0-9]{0,5})\.(?:0|[1-9][0-9]{0,5}))-build\.([1-9][0-9]{0,9})""")
        fun parse(value: String): UpdateTag? {
            val match = pattern.matchEntire(value) ?: return null
            val code = match.groupValues[2].toIntOrNull()?.takeIf { it in 1..2_100_000_000 } ?: return null
            return UpdateTag(match.groupValues[1], code)
        }
    }
}
