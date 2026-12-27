package intervals

enum class Kind { WORK, REST, OTHER }

data class Phase(val name: String, val seconds: Int, val kind: Kind)

/** The plan the timer used until now. */
val defaultPhases = listOf(
    Phase("work", 40, Kind.WORK),
    Phase("rest", 20, Kind.REST),
)
