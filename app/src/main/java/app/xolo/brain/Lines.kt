package app.xolo.brain

import kotlin.random.Random

/**
 * Ready-made things Xolo says for reactions that don't need the language model
 * (they must be instant). Picked at random, never the same line twice in a row.
 */
object Lines {
    private val last = HashMap<String, String>()

    fun greeting(hour: Int, name: String = PetProfile.OWNER_NAME): String {
        val any = listOf(
            "Hey $name, you're back!",
            "Oh hi $name! I missed you.",
            "There you are, $name!",
            "Yay, $name is here!",
            "Welcome back, $name!",
        )
        val timed = when (hour) {
            in 5..11 -> listOf("Good morning, $name!", "Morning, $name! Did you sleep well?")
            in 12..17 -> listOf("Good afternoon, $name!")
            in 18..22 -> listOf("Good evening, $name!")
            else -> listOf("Oh, hi $name. It's late!")
        }
        return pick("greeting", timed + any)
    }

    // Not too short: the voice mumbles single tiny words like "Boop!".
    fun tap() = pick("tap", listOf("Oh, hello there!", "Hey, you poked me!", "Yes? I'm here!", "Hehe, hi there!", "Oh! You surprised me!"))
    fun annoyed() = pick("annoyed", listOf("Hey, stop poking me!", "Ow, that's enough!", "Hey! Not so fast!", "Stop it, please!"))
    fun pet() = pick("pet", listOf("Hehe, that's nice!", "Mmm, I like that.", "Ooh, that feels good!"))
    fun love() = pick("love", listOf("Aww, I love that!", "Hehe, that tickles!", "More, please!", "You're the best!"))
    fun shaken() = pick("shaken", listOf("Whoa, I'm so dizzy!", "Aaah, the room is spinning!", "Stop shaking me!"))
    fun pickedUp() = pick("pickedUp", listOf("Whoa, up we go!", "Hey, where are we going?", "Wheee, I'm flying!"))
    fun wokenByTouch() = pick("woken", listOf("Mm? I'm awake now.", "Oh, hi there!", "Hmm... hello, sleepy me!"))

    // Phase 5c: things Xolo says because of your routine.
    fun expecting(name: String = PetProfile.OWNER_NAME) =
        pick("expecting", listOf("Is it time? $name usually comes soon!", "Ooh, $name should be here any minute!"))
    fun worried(name: String = PetProfile.OWNER_NAME) =
        pick("worried", listOf("Hmm, where is $name today?", "$name is late today. I hope everything is okay."))
    fun welcomeLate(name: String = PetProfile.OWNER_NAME) =
        pick("welcomeLate", listOf("There you are, $name! You're late today. I was a bit worried.", "Oh, $name, finally! I was starting to worry."))
    fun stretch(minutes: Int, name: String = PetProfile.OWNER_NAME) =
        pick("stretch", listOf(
            "$name, you've been sitting for ${app.xolo.routine.Patterns.spokenMinutes(minutes / 15 * 15)}. Time to stretch!",
            "Stretch break, $name! Stand up and wiggle a bit.",
            "Hey $name, your back needs a break. Let's stretch!",
        ))
    fun bedtime(name: String = PetProfile.OWNER_NAME) =
        pick("bedtime", listOf("It's really late, $name. Time for bed?", "$name, you're working so late. I'm sleepy, and you should sleep too!"))

    @Synchronized
    private fun pick(kind: String, options: List<String>): String {
        val choices = options.filter { it != last[kind] }.ifEmpty { options }
        return choices[Random.nextInt(choices.size)].also { last[kind] = it }
    }
}

/** The night schedule: is this minute of the day (0..1439) inside "start hour to end hour"? */
object NightSchedule {
    fun isNight(minuteOfDay: Int, startHour: Int, endHour: Int): Boolean {
        val start = startHour * 60
        val end = endHour * 60
        return when {
            start == end -> false
            start < end -> minuteOfDay in start until end        // e.g. 01:00–06:00
            else -> minuteOfDay >= start || minuteOfDay < end     // e.g. 23:00–07:00 (over midnight)
        }
    }
}
