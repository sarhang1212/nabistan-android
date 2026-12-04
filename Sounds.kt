package app.nabistan.wear

import java.util.Locale

/** One kind of sound the watch warns about: the model labels that mean it, how sure it must be, and its name. */
class Kind(
    val id: String, val labels: Set<String>, val min: Float, val urgent: Boolean,
    val emoji: String, val color: Int, val ku: String, val en: String, val ar: String,
) {
    fun name(): String = when (Locale.getDefault().language) { "ar" -> ar; "en" -> en; else -> ku }
}

object Sounds {
    private const val RED = 0xFFE0243A.toInt(); private const val ORANGE = 0xFFFF6A2A.toInt()
    private const val PINK = 0xFFE0457B.toInt(); private const val BLUE = 0xFF2F8BFF.toInt(); private const val TEAL = 0xFF14A89B.toInt()

    // order = priority
    val kinds = listOf(
        Kind("gun", setOf("Gunshot, gunfire", "Machine gun", "Cap gun"), 0.19f, true, "💥", RED, "تەقە", "Gunshot", "إطلاق نار"),
        Kind("explosion", setOf("Explosion", "Artillery fire", "Boom"), 0.19f, true, "💥", RED, "تەقینەوە", "Explosion", "انفجار"),
        Kind("siren", setOf("Siren", "Civil defense siren", "Emergency vehicle", "Ambulance (siren)", "Police car (siren)", "Fire engine, fire truck (siren)"), 0.17f, true, "🚨", RED, "سایرێن", "Siren", "صفارة إنذار"),
        Kind("alarm", setOf("Smoke detector, smoke alarm", "Fire alarm", "Alarm", "Alarm clock", "Buzzer"), 0.22f, true, "🔥", ORANGE, "ئاگادارکەرەوەی ئاگر / زەنگ", "Alarm", "إنذار"),
        Kind("shatter", setOf("Shatter", "Glass", "Smash, crash", "Breaking"), 0.22f, true, "🪟", ORANGE, "شکانی شووشە", "Glass breaking", "تحطم زجاج"),
        Kind("scream", setOf("Screaming", "Yell", "Shout", "Children shouting"), 0.26f, true, "😱", RED, "هاوار", "Scream", "صراخ"),
        Kind("baby", setOf("Baby cry, infant cry"), 0.22f, true, "👶", PINK, "گریانی منداڵ", "Baby crying", "بكاء طفل"),
        Kind("horn", setOf("Vehicle horn, car horn, honking", "Air horn, truck horn", "Car alarm", "Honk", "Toot"), 0.19f, true, "🚗", ORANGE, "هۆڕنی ئۆتۆمبێل", "Car horn", "بوق سيارة"),
        Kind("door", setOf("Doorbell", "Ding-dong"), 0.22f, false, "🔔", BLUE, "زەنگی دەرگا", "Doorbell", "جرس الباب"),
        Kind("knock", setOf("Knock"), 0.24f, false, "🚪", BLUE, "لێدانی دەرگا", "Knocking", "طرق على الباب"),
        Kind("phone", setOf("Telephone bell ringing", "Ringtone", "Telephone"), 0.22f, false, "📞", BLUE, "زەنگی تەلەفۆن", "Phone ringing", "رنين الهاتف"),
        Kind("kettle", setOf("Boiling", "Steam whistle", "Whistle"), 0.26f, false, "♨️", TEAL, "کەتڵی / کوڵان", "Kettle / boiling", "غلاية / غليان"),
        Kind("microwave", setOf("Microwave oven"), 0.26f, false, "🍽️", TEAL, "مایکرۆوەیڤ", "Microwave", "ميكروويف"),
        Kind("water", setOf("Water tap, faucet", "Sink (filling or washing)", "Bathtub (filling or washing)"), 0.30f, false, "🚰", TEAL, "ئاو دەڕوات", "Water running", "ماء جارٍ"),
        Kind("dog", setOf("Dog", "Bark", "Growling"), 0.24f, false, "🐕", TEAL, "سەگ", "Dog barking", "نباح كلب"),
        Kind("typing", setOf("Typing", "Computer keyboard", "Typewriter"), 0.30f, false, "⌨️", BLUE, "کەسێک تایپ دەکات", "Someone is typing", "شخص يكتب"),
        Kind("speech", setOf("Speech", "Conversation", "Male speech, man speaking", "Female speech, woman speaking", "Child speech, kid speaking"), 0.45f, false, "🗣️", BLUE, "کەسێک قسە دەکات", "Someone is talking", "شخص يتكلم"),
    )
    val byLabel: Map<String, Kind> = HashMap<String, Kind>().also { m -> for (k in kinds) for (l in k.labels) m.putIfAbsent(l, k) }

    fun t(ku: String, en: String, ar: String) = when (Locale.getDefault().language) { "ar" -> ar; "en" -> en; else -> ku }
}
