package app.zakhm.core

/** Cleans debug log lines before they're saved, so no line can carry a full VIN or Bluetooth address. */
object DebugText {
    private const val KEPT_VIN_CHARACTERS = 6
    // Needs a letter, so long decimal readings aren't mistaken for a VIN.
    private val VIN = Regex("\\b(?=[0-9]*[A-HJ-NPR-Za-hj-npr-z])[A-HJ-NPR-Z0-9]{17}\\b", RegexOption.IGNORE_CASE)
    private val ADDRESS = Regex("\\b(?:[0-9A-Fa-f]{2}:){5}([0-9A-Fa-f]{2})\\b")

    fun clean(line: String): String = line
        .replace(VIN) { "VIN-*" + it.value.takeLast(KEPT_VIN_CHARACTERS) }
        .replace(ADDRESS) { "**:**:**:**:**:" + it.groupValues[1] }
}
