package com.macedonga.visor.core.skynet

/**
 * Skynet: a guided walk along a route. Fed the wearer's position now and then, it says what to tell them, and only at
 * the moments that matter: the next turn as it comes near, that they are going the wrong way or are off the route, or
 * that they have arrived.
 */
class Walk(val steps: List<Step>, val destination: Geo.Point) {

    /** One step of the route: the manoeuvre at its [start], its line, and what to say for it. */
    data class Step(val start: Geo.Point, val line: List<Geo.Point>, val instruction: String, val meters: Int)

    sealed interface Cue {
        /** [step], number [index], starts [meters] ahead: say its instruction. */
        data class Turn(val index: Int, val step: Step, val meters: Double) : Cue
        data object WrongWay : Cue
        data object OffRoute : Cue
        data object Arrived : Cue
    }

    /** The step the wearer is on. */
    var step = 0
        private set

    var arrived = false
        private set

    private val announced = hashSetOf(0)
    private var off = 0
    private var wrong = 0
    private var lastWrongAt = Long.MIN_VALUE / 2
    private var lastTurnAt = Long.MIN_VALUE / 2

    init {
        require(steps.isNotEmpty() && steps.all { it.line.isNotEmpty() }) { "a route without steps" }
    }

    /**
     * What to tell the wearer at [p], known within [accuracy] metres, walking towards [heading] (null when not known),
     * at [now].
     */
    fun update(p: Geo.Point, accuracy: Double, heading: Double?, now: Long): List<Cue> {
        if (arrived) return emptyList()
        val slack = accuracy.coerceIn(0.0, MAX_SLACK_M)
        if (Geo.distance(p, destination) <= ARRIVE_M + slack) {
            arrived = true
            return listOf(Cue.Arrived)
        }
        // The step the wearer is on: the nearest of this one and the next few, never one already behind.
        var best = step
        var near = Geo.nearest(p, steps[step].line)
        for (i in step + 1..minOf(step + LOOK_AHEAD, steps.lastIndex)) {
            val n = Geo.nearest(p, steps[i].line)
            if (n.meters < near.meters) {
                best = i
                near = n
            }
        }
        step = best
        // A turn reached without its cue is not called out after it.
        announced += step
        if (near.meters > OFF_M + slack) {
            if (++off >= CONFIRM) {
                off = 0
                wrong = 0
                return listOf(Cue.OffRoute)
            }
            return emptyList()
        }
        off = 0
        val cues = ArrayList<Cue>()
        val next = step + 1
        if (next <= steps.lastIndex && next !in announced) {
            val d = Geo.distance(p, steps[next].start)
            if (d <= CUE_M) {
                announced += next
                lastTurnAt = now
                cues += Cue.Turn(next, steps[next], d)
            }
        }
        // Just after a turn the heading still says where they came from.
        if (heading != null && now - lastTurnAt >= TURN_GRACE_MS) {
            val way = Geo.along(steps[step].line, near.segment)
            when {
                Geo.opposed(heading, way) -> if (++wrong >= CONFIRM && now - lastWrongAt >= WRONG_EVERY_MS) {
                    wrong = 0
                    lastWrongAt = now
                    cues += Cue.WrongWay
                }
                !Geo.opposed(heading, way, AGREE_DEGREES) -> wrong = 0
            }
        }
        return cues
    }

    companion object {
        const val ARRIVE_M = 20.0
        const val MAX_SLACK_M = 25.0
        const val OFF_M = 35.0
        const val CUE_M = 40.0
        const val LOOK_AHEAD = 3
        const val CONFIRM = 2
        const val WRONG_EVERY_MS = 60_000L
        const val TURN_GRACE_MS = 20_000L
        const val AGREE_DEGREES = 60.0

        /** What the wearer hears for [cue], walking to [place]. */
        fun words(cue: Cue, language: String, place: String): String {
            val bg = language == "bg"
            return when (cue) {
                is Cue.Turn -> {
                    val what = cue.step.instruction.trim().ifEmpty { if (bg) "Следващата стъпка" else "The next step" }
                    if (cue.meters < NOW_M) what
                    else (if (bg) "След ${Geo.spoken(cue.meters, language)}: " else "In ${Geo.spoken(cue.meters, language)}: ") + what
                }
                Cue.WrongWay -> if (bg) "Изглежда вървиш в грешна посока. Обърни се." else "You seem to be going the wrong way. Turn around."
                Cue.OffRoute -> if (bg) "Отклони се от маршрута. Търся нов." else "You're off the route. Finding a new one."
                Cue.Arrived -> if (bg) "Пристигна: $place." else "You've arrived at $place."
            }
        }

        /** What the wearer hears as the walk starts. */
        fun opening(place: String, meters: Int, minutes: Int, first: String, language: String): String {
            val bg = language == "bg"
            val far = Geo.spoken(meters.toDouble(), language)
            val time = if (bg) "около $minutes мин" else "about $minutes min"
            val start = first.trim().takeIf { it.isNotEmpty() }?.let { if (bg) " Първо: $it" else " First: $it" }.orEmpty()
            return (if (bg) "Към $place, $far, $time." else "To $place, $far, $time.") + start
        }

        private const val NOW_M = 15.0
    }
}
