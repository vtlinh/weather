package vu.linh.weather

/** Where the widget has a clock. */
enum class ClockPlace {
    OFF,

    /** Between the place and a favorite's weather. */
    MIDDLE,

    /** Where otherwise a favorite's weather is while the person is away. */
    TOP_RIGHT,
}

enum class ClockStyle(
    val label: Int,
    val layout: Int,
) {
    PLAIN(R.string.clock_plain, R.layout.clock_plain),
    THIN(R.string.clock_thin, R.layout.clock_thin),
    BOLD(R.string.clock_bold, R.layout.clock_bold),
    SERIF(R.string.clock_serif, R.layout.clock_serif),
    DIGITAL(R.string.clock_digital, R.layout.clock_digital),
    HANDWRITTEN(R.string.clock_handwritten, R.layout.clock_handwritten),
}
