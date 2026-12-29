package vu.linh.weather

/** The kinds of weather that the line through the temperatures tells apart, each [standard] in color until the person picks another. */
enum class LineColor(
    val label: Int,
    /** The one whose icon stands for this kind. */
    val condition: Condition,
    val standard: Int,
) {
    SUNNY(R.string.sunny, Condition.CLEAR, 0xFFFFD93B.toInt()),
    CLEAR_NIGHT(R.string.clear_night, Condition.CLEAR, 0xFFA0A4EE.toInt()),
    PARTLY_CLOUDY(R.string.partly_cloudy, Condition.PARTLY_CLOUDY, 0xFFE3D6A2.toInt()),
    CLOUDY(R.string.cloudy, Condition.CLOUDY, 0xFFA3AFBC.toInt()),
    FOG(R.string.fog, Condition.FOG, 0xFFA3AFBC.toInt()),
    LIGHT_RAIN(R.string.light_or_possible_rain, Condition.LIGHT_RAIN, 0xFF6DB3FF.toInt()),
    HEAVY_RAIN(R.string.heavy_rain, Condition.RAIN, 0xFF1B45D0.toInt()),
    SNOW(R.string.snow, Condition.SNOW, 0xFFFFFFFF.toInt()),
    THUNDERSTORM(R.string.thunderstorm, Condition.THUNDERSTORM, 0xFF9B5CFF.toInt()),
    ;

    companion object {
        fun of(
            condition: Condition,
            isDay: Boolean,
        ): LineColor =
            when (condition) {
                Condition.CLEAR -> if (isDay) SUNNY else CLEAR_NIGHT
                Condition.PARTLY_CLOUDY -> PARTLY_CLOUDY
                Condition.CLOUDY -> CLOUDY
                Condition.FOG -> FOG
                Condition.POSSIBLE_RAIN, Condition.LIGHT_RAIN -> LIGHT_RAIN
                Condition.RAIN -> HEAVY_RAIN
                Condition.POSSIBLE_SNOW, Condition.SNOW -> SNOW
                Condition.THUNDERSTORM -> THUNDERSTORM
            }

        /**
         * How strong the color is, up to 1: what falls has a stronger one the higher its [chance]. One that isn't known
         * counts as certain, as in [Hour.isLikelyWet].
         */
        fun strengthOf(
            condition: Condition,
            chance: Int?,
        ): Float {
            val falls =
                condition.isWet || condition == Condition.POSSIBLE_RAIN || condition == Condition.POSSIBLE_SNOW
            return if (falls) LEAST_STRENGTH + (1 - LEAST_STRENGTH) * (chance ?: 100) / 100 else 1f
        }

        private const val LEAST_STRENGTH = 0.4f
    }
}
