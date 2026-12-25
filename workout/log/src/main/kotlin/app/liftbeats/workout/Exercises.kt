package app.liftbeats.workout

enum class Muscle(val label: String) {
    CHEST("Chest"), BACK("Back"), SHOULDERS("Shoulders"), BICEPS("Biceps"), TRICEPS("Triceps"),
    LEGS("Legs"), GLUTES("Glutes"), CORE("Core"), OTHER("Other")
}

/** What is written down for a set. */
enum class Kind {
    /** Weight and repetitions. */
    WEIGHT,
    /** Repetitions, with extra weight if any. */
    BODY,
    /** Seconds. */
    TIME,
}

/** [id] is saved in every workout, so it must never change. [note] explains which weight to write down. */
data class Exercise(val id: String, val name: String, val muscle: Muscle, val kind: Kind = Kind.WEIGHT, val note: String? = null)

object Exercises {
    private const val EACH = "Weight of one dumbbell"
    private const val BAR = "Including the bar"

    private fun lift(id: String, name: String, m: Muscle, note: String? = null) = Exercise(id, name, m, Kind.WEIGHT, note)
    private fun body(id: String, name: String, m: Muscle) = Exercise(id, name, m, Kind.BODY, "Only extra weight")
    private fun time(id: String, name: String, m: Muscle) = Exercise(id, name, m, Kind.TIME)

    val all: List<Exercise> = listOf(
        lift("bench", "Bench press", Muscle.CHEST, BAR), lift("incline-bench", "Incline bench press", Muscle.CHEST, BAR),
        lift("decline-bench", "Decline bench press", Muscle.CHEST, BAR), lift("db-bench", "Dumbbell bench press", Muscle.CHEST, EACH),
        lift("incline-db", "Incline dumbbell press", Muscle.CHEST, EACH), lift("db-fly", "Dumbbell fly", Muscle.CHEST, EACH),
        lift("cable-fly", "Cable fly", Muscle.CHEST), lift("pec-deck", "Pec deck", Muscle.CHEST), lift("chest-machine", "Chest press machine", Muscle.CHEST),
        lift("smith-incline", "Smith machine incline press", Muscle.CHEST), body("push-up", "Push-up", Muscle.CHEST), body("chest-dip", "Chest dip", Muscle.CHEST),

        lift("deadlift", "Deadlift", Muscle.BACK, BAR), body("pull-up", "Pull-up", Muscle.BACK), body("chin-up", "Chin-up", Muscle.BACK),
        lift("lat-pulldown", "Lat pulldown", Muscle.BACK), lift("close-pulldown", "Close-grip pulldown", Muscle.BACK), lift("barbell-row", "Barbell row", Muscle.BACK, BAR),
        lift("db-row", "Dumbbell row", Muscle.BACK, EACH), lift("cable-row", "Seated cable row", Muscle.BACK), lift("t-bar-row", "T-bar row", Muscle.BACK),
        lift("machine-row", "Machine row", Muscle.BACK), lift("straight-pulldown", "Straight-arm pulldown", Muscle.BACK), lift("shrug", "Shrug", Muscle.BACK),
        lift("rack-pull", "Rack pull", Muscle.BACK, BAR), body("back-extension", "Back extension", Muscle.BACK),

        lift("overhead-press", "Overhead press", Muscle.SHOULDERS, BAR), lift("db-shoulder", "Dumbbell shoulder press", Muscle.SHOULDERS, EACH),
        lift("arnold", "Arnold press", Muscle.SHOULDERS, EACH), lift("shoulder-machine", "Shoulder press machine", Muscle.SHOULDERS),
        lift("lateral-raise", "Lateral raise", Muscle.SHOULDERS, EACH), lift("cable-lateral", "Cable lateral raise", Muscle.SHOULDERS),
        lift("front-raise", "Front raise", Muscle.SHOULDERS, EACH), lift("rear-delt", "Rear delt fly", Muscle.SHOULDERS), lift("face-pull", "Face pull", Muscle.SHOULDERS),
        lift("upright-row", "Upright row", Muscle.SHOULDERS),

        lift("barbell-curl", "Barbell curl", Muscle.BICEPS, BAR), lift("db-curl", "Dumbbell curl", Muscle.BICEPS, EACH), lift("hammer-curl", "Hammer curl", Muscle.BICEPS, EACH),
        lift("incline-curl", "Incline dumbbell curl", Muscle.BICEPS, EACH), lift("preacher-curl", "Preacher curl", Muscle.BICEPS), lift("cable-curl", "Cable curl", Muscle.BICEPS),
        lift("concentration-curl", "Concentration curl", Muscle.BICEPS, EACH), lift("ez-curl", "EZ-bar curl", Muscle.BICEPS, BAR),

        lift("pushdown", "Triceps pushdown", Muscle.TRICEPS), lift("overhead-triceps", "Overhead triceps extension", Muscle.TRICEPS),
        lift("skull-crusher", "Skull crusher", Muscle.TRICEPS, BAR), lift("close-bench", "Close-grip bench press", Muscle.TRICEPS, BAR),
        body("triceps-dip", "Triceps dip", Muscle.TRICEPS), lift("kickback", "Triceps kickback", Muscle.TRICEPS, EACH),

        lift("squat", "Squat", Muscle.LEGS, BAR), lift("front-squat", "Front squat", Muscle.LEGS, BAR), lift("goblet-squat", "Goblet squat", Muscle.LEGS),
        lift("hack-squat", "Hack squat", Muscle.LEGS), lift("smith-squat", "Smith machine squat", Muscle.LEGS), lift("leg-press", "Leg press", Muscle.LEGS),
        lift("leg-extension", "Leg extension", Muscle.LEGS), lift("lying-leg-curl", "Lying leg curl", Muscle.LEGS), lift("seated-leg-curl", "Seated leg curl", Muscle.LEGS),
        lift("romanian-deadlift", "Romanian deadlift", Muscle.LEGS, BAR), lift("bulgarian", "Bulgarian split squat", Muscle.LEGS, EACH), lift("lunge", "Lunge", Muscle.LEGS, EACH),
        lift("standing-calf", "Standing calf raise", Muscle.LEGS), lift("seated-calf", "Seated calf raise", Muscle.LEGS), lift("adductor", "Hip adduction", Muscle.LEGS),

        lift("hip-thrust", "Hip thrust", Muscle.GLUTES, BAR), lift("sumo-deadlift", "Sumo deadlift", Muscle.GLUTES, BAR), lift("abductor", "Hip abduction", Muscle.GLUTES),
        lift("glute-kickback", "Cable kickback", Muscle.GLUTES), lift("kettlebell-swing", "Kettlebell swing", Muscle.GLUTES),

        time("plank", "Plank", Muscle.CORE), lift("cable-crunch", "Cable crunch", Muscle.CORE), body("crunch", "Crunch", Muscle.CORE), body("sit-up", "Sit-up", Muscle.CORE),
        body("hanging-leg-raise", "Hanging leg raise", Muscle.CORE), body("ab-wheel", "Ab wheel", Muscle.CORE), body("russian-twist", "Russian twist", Muscle.CORE),
        time("side-plank", "Side plank", Muscle.CORE), time("farmers-walk", "Farmer's walk", Muscle.OTHER), time("dead-hang", "Dead hang", Muscle.OTHER),
    )

    /** Ready-made workouts for someone who has none yet. */
    val examples: List<Pair<String, List<PlanItem>>> = listOf(
        "Push" to listOf(PlanItem("bench", 3, 8), PlanItem("incline-db", 3, 10), PlanItem("overhead-press", 3, 8), PlanItem("lateral-raise", 3, 12), PlanItem("pushdown", 3, 12)),
        "Pull" to listOf(PlanItem("pull-up", 3, 8), PlanItem("barbell-row", 3, 8), PlanItem("lat-pulldown", 3, 10), PlanItem("face-pull", 3, 15), PlanItem("db-curl", 3, 10)),
        "Legs" to listOf(PlanItem("squat", 3, 8), PlanItem("romanian-deadlift", 3, 10), PlanItem("leg-press", 3, 10), PlanItem("lying-leg-curl", 3, 12), PlanItem("standing-calf", 3, 15)),
    )
}
