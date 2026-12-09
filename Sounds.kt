package app.nabistan.wear

import java.util.Locale

/** One kind of sound the watch warns about. Generated from the table shared with the phone app. */
class Kind(
    val id: String, val cat: String, val labels: Set<String>, val min: Float, val urgent: Boolean, val on: Boolean,
    val emoji: String, val color: Int, val ku: String, val en: String, val ar: String,
) {
    fun name(): String = when (Locale.getDefault().language) { "ar" -> ar; "en" -> en; else -> ku }
}

class Group(val id: String, val emoji: String, val color: Int, val ku: String, val en: String, val ar: String) {
    fun name(): String = when (Locale.getDefault().language) { "ar" -> ar; "en" -> en; else -> ku }
}

object Sounds {
    val groups = listOf(
        Group("human", "🧑", 0xFF14A3A0.toInt(), "مرۆڤ", "People", "الإنسان"),
        Group("child", "👶", 0xFFFF7AA8.toInt(), "منداڵ", "Children", "الأطفال"),
        Group("emergency", "🚨", 0xFFFF3B4E.toInt(), "فریاکەوتن", "Emergency", "الطوارئ"),
        Group("events", "💥", 0xFFFF6B3D.toInt(), "ڕووداوەکان", "Incidents", "الحوادث"),
        Group("alerts", "🔔", 0xFF2FB7FF.toInt(), "زەنگ و ئاگادارکەرەوە", "Bells & signals", "الأجراس والتنبيهات"),
        Group("traffic", "🚗", 0xFFFFB21F.toInt(), "ئۆتۆمبێل و هاتوچۆ", "Vehicles & traffic", "المركبات والمرور"),
        Group("animals", "🐾", 0xFF1FBF93.toInt(), "ئاژەڵ", "Animals", "الحيوانات"),
        Group("nature", "🌦️", 0xFF4A9BE0.toInt(), "سروشت و کەشوهەوا", "Nature & weather", "الطبيعة والطقس"),
        Group("home", "🏠", 0xFFE8903A.toInt(), "ماڵ و ئامێرەکان", "Home & appliances", "المنزل والأجهزة"),
        Group("music", "🎵", 0xFF9B6BFF.toInt(), "مۆسیقا", "Music", "الموسيقى"),
    )
    // order = priority: danger first
    val kinds = listOf(
        Kind("scream", "human", setOf("Screaming", "Yell", "Shout"), 0.26f, true, true, "😱", 0xFF14A3A0.toInt(), "هاوار", "Scream", "صراخ"),
        Kind("baby", "child", setOf("Baby cry, infant cry"), 0.22f, true, true, "👶", 0xFFFF7AA8.toInt(), "گریانی منداڵ", "Baby crying", "بكاء طفل"),
        Kind("kidshout", "child", setOf("Children shouting"), 0.26f, true, true, "📣", 0xFFFF7AA8.toInt(), "هاواری منداڵ", "Children shouting", "صراخ أطفال"),
        Kind("ambulance", "emergency", setOf("Ambulance (siren)"), 0.17f, true, true, "🚑", 0xFFFF3B4E.toInt(), "ئامبولانس", "Ambulance", "إسعاف"),
        Kind("police", "emergency", setOf("Police car (siren)"), 0.17f, true, true, "🚓", 0xFFFF3B4E.toInt(), "پۆلیس", "Police", "شرطة"),
        Kind("firetruck", "emergency", setOf("Fire engine, fire truck (siren)"), 0.17f, true, true, "🚒", 0xFFFF3B4E.toInt(), "ئاگرکوژێنەوە", "Fire truck", "إطفاء"),
        Kind("siren", "emergency", setOf("Siren", "Civil defense siren", "Emergency vehicle"), 0.19f, true, true, "🚨", 0xFFFF3B4E.toInt(), "سایرێن", "Siren", "صفارة إنذار"),
        Kind("smoke", "emergency", setOf("Smoke detector, smoke alarm", "Fire alarm"), 0.20f, true, true, "🔥", 0xFFFF3B4E.toInt(), "ئاگادارکەرەوەی دووکەڵ و ئاگر", "Smoke / fire alarm", "إنذار دخان وحريق"),
        Kind("alarm", "emergency", setOf("Alarm", "Buzzer"), 0.22f, true, true, "⏰", 0xFFFF3B4E.toInt(), "زەنگی ئاگادارکەرەوە", "Alarm", "إنذار"),
        Kind("gun", "events", setOf("Gunshot, gunfire", "Cap gun"), 0.19f, true, true, "🔫", 0xFFFF6B3D.toInt(), "تەقەی دەمانچە", "Gunshot", "إطلاق نار"),
        Kind("machinegun", "events", setOf("Machine gun"), 0.19f, true, true, "💥", 0xFFFF6B3D.toInt(), "تەقەی چەکی ئۆتۆماتیک", "Machine gun", "رشاش"),
        Kind("explosion", "events", setOf("Explosion", "Artillery fire", "Boom"), 0.19f, true, true, "💥", 0xFFFF6B3D.toInt(), "تەقینەوە", "Explosion", "انفجار"),
        Kind("shatter", "events", setOf("Shatter", "Glass", "Breaking"), 0.22f, true, true, "🪟", 0xFFFF6B3D.toInt(), "شکانی شووشە", "Glass breaking", "تحطم زجاج"),
        Kind("crash", "events", setOf("Smash, crash", "Thump, thud"), 0.28f, true, true, "💢", 0xFFFF6B3D.toInt(), "کەوتن و پێکدادان", "Crash / fall", "ارتطام وسقوط"),
        Kind("horn", "traffic", setOf("Vehicle horn, car horn, honking", "Air horn, truck horn", "Toot", "Honk"), 0.19f, true, true, "📯", 0xFFFFB21F.toInt(), "هۆڕنی ئۆتۆمبێل", "Car horn", "بوق سيارة"),
        Kind("caralarm", "traffic", setOf("Car alarm"), 0.20f, true, true, "🚨", 0xFFFFB21F.toInt(), "ئاگادارکەرەوەی ئۆتۆمبێل", "Car alarm", "إنذار سيارة"),
        Kind("speech", "human", setOf("Speech", "Conversation", "Narration, monologue"), 0.38f, false, true, "🗣️", 0xFF14A3A0.toInt(), "کەسێک قسە دەکات", "Someone is talking", "شخص يتكلم"),
        Kind("crowd", "human", setOf("Crowd", "Chatter", "Hubbub, speech noise, speech babble", "Cheering"), 0.22f, false, true, "👥", 0xFF14A3A0.toInt(), "خەڵک قسە دەکەن", "People talking", "أناس يتحدثون"),
        Kind("laugh", "human", setOf("Laughter", "Giggle", "Chuckle, chortle", "Belly laugh", "Snicker"), 0.30f, false, true, "😂", 0xFF14A3A0.toInt(), "پێکەنین", "Laughter", "ضحك"),
        Kind("cry", "human", setOf("Crying, sobbing", "Wail, moan", "Whimper"), 0.30f, false, true, "😢", 0xFF14A3A0.toInt(), "گریان", "Crying", "بكاء"),
        Kind("singing", "human", setOf("Singing", "Choir", "Humming", "Rapping", "Chant"), 0.32f, false, false, "🎤", 0xFF14A3A0.toInt(), "گۆرانی گوتن", "Singing", "غناء"),
        Kind("whisper", "human", setOf("Whispering"), 0.35f, false, false, "🤫", 0xFF14A3A0.toInt(), "چرپە", "Whispering", "همس"),
        Kind("cough", "human", setOf("Cough", "Sneeze", "Throat clearing"), 0.30f, false, false, "🤧", 0xFF14A3A0.toInt(), "کۆکە و پژمین", "Cough & sneeze", "سعال وعطاس"),
        Kind("clap", "human", setOf("Clapping", "Applause"), 0.30f, false, false, "👏", 0xFF14A3A0.toInt(), "چەپڵە", "Clapping", "تصفيق"),
        Kind("whistling", "human", setOf("Whistling"), 0.32f, false, false, "😗", 0xFF14A3A0.toInt(), "فیکە لێدان", "Whistling", "صفير"),
        Kind("steps", "human", setOf("Walk, footsteps", "Run"), 0.30f, false, false, "👣", 0xFF14A3A0.toInt(), "پێی کەسێک", "Footsteps", "خطوات"),
        Kind("babylaugh", "child", setOf("Baby laughter"), 0.28f, false, true, "🥰", 0xFFFF7AA8.toInt(), "پێکەنینی منداڵ", "Baby laughing", "ضحك طفل"),
        Kind("kidtalk", "child", setOf("Child speech, kid speaking"), 0.32f, false, true, "🧒", 0xFFFF7AA8.toInt(), "قسەی منداڵ", "Child talking", "كلام طفل"),
        Kind("babble", "child", setOf("Babbling"), 0.30f, false, false, "🍼", 0xFFFF7AA8.toInt(), "دەنگی ساوا", "Baby babbling", "مناغاة الرضيع"),
        Kind("kidplay", "child", setOf("Children playing"), 0.28f, false, false, "🧸", 0xFFFF7AA8.toInt(), "یاری منداڵان", "Children playing", "لعب الأطفال"),
        Kind("fireworks", "events", setOf("Fireworks", "Firecracker"), 0.21f, false, true, "🎆", 0xFFFF6B3D.toInt(), "یاری ئاگرین", "Fireworks", "ألعاب نارية"),
        Kind("door", "alerts", setOf("Doorbell", "Ding-dong"), 0.22f, false, true, "🔔", 0xFF2FB7FF.toInt(), "زەنگی دەرگا", "Doorbell", "جرس الباب"),
        Kind("knock", "alerts", setOf("Knock"), 0.22f, false, true, "🚪", 0xFF2FB7FF.toInt(), "لێدانی دەرگا", "Knocking", "طرق على الباب"),
        Kind("doorclose", "alerts", setOf("Door", "Sliding door", "Slam", "Creak"), 0.24f, false, true, "🚪", 0xFF2FB7FF.toInt(), "کردنەوە و داخستنی دەرگا", "Door opening / closing", "فتح وإغلاق الباب"),
        Kind("phone", "alerts", setOf("Telephone bell ringing", "Ringtone", "Telephone", "Telephone dialing, DTMF"), 0.22f, false, true, "📞", 0xFF2FB7FF.toInt(), "زەنگی تەلەفۆن", "Phone ringing", "رنين الهاتف"),
        Kind("alarmclock", "alerts", setOf("Alarm clock"), 0.22f, false, true, "⏰", 0xFF2FB7FF.toInt(), "زەنگی کاتژمێر", "Alarm clock", "منبّه"),
        Kind("beep", "alerts", setOf("Beep, bleep", "Ding", "Chime", "Bell"), 0.30f, false, false, "📟", 0xFF2FB7FF.toInt(), "بیپ و زەنگی ئامێر", "Beep / chime", "صفير وجرس"),
        Kind("typing", "alerts", setOf("Typing", "Computer keyboard", "Typewriter"), 0.22f, false, true, "⌨️", 0xFF2FB7FF.toInt(), "تایپکردن", "Typing", "كتابة"),
        Kind("keys", "alerts", setOf("Keys jangling"), 0.22f, false, true, "🔑", 0xFF2FB7FF.toInt(), "کلیل", "Keys", "مفاتيح"),
        Kind("clock", "alerts", setOf("Clock", "Tick", "Tick-tock"), 0.34f, false, false, "🕰️", 0xFF2FB7FF.toInt(), "تیکەی کاتژمێر", "Clock ticking", "تكتكة الساعة"),
        Kind("engine", "traffic", setOf("Engine starting", "Engine", "Idling", "Accelerating, revving, vroom", "Car"), 0.28f, false, true, "🚙", 0xFFFFB21F.toInt(), "هەڵکردنی ئۆتۆمبێل و بزوێنەر", "Engine starting", "تشغيل المحرك"),
        Kind("motorcycle", "traffic", setOf("Motorcycle"), 0.26f, false, true, "🏍️", 0xFFFFB21F.toInt(), "ماتۆڕ", "Motorcycle", "دراجة نارية"),
        Kind("reverse", "traffic", setOf("Reversing beeps"), 0.26f, false, true, "🔶", 0xFFFFB21F.toInt(), "بیپی گەڕانەوەی ئۆتۆمبێل", "Reversing beeps", "صفير الرجوع"),
        Kind("bicycle", "traffic", setOf("Bicycle bell"), 0.24f, false, true, "🚲", 0xFFFFB21F.toInt(), "زەنگی پاسکیل", "Bicycle bell", "جرس دراجة"),
        Kind("train", "traffic", setOf("Train", "Train horn", "Train whistle", "Rail transport", "Railroad car, train wagon", "Subway, metro, underground"), 0.26f, false, true, "🚆", 0xFFFFB21F.toInt(), "شەمەندەفەر", "Train", "قطار"),
        Kind("truck", "traffic", setOf("Truck", "Bus"), 0.28f, false, false, "🚚", 0xFFFFB21F.toInt(), "بارهەڵگر و پاس", "Truck / bus", "شاحنة وحافلة"),
        Kind("plane", "traffic", setOf("Aircraft", "Helicopter", "Jet engine", "Fixed-wing aircraft, airplane", "Aircraft engine"), 0.26f, false, false, "✈️", 0xFFFFB21F.toInt(), "فڕۆکە و هەلیکۆپتەر", "Plane / helicopter", "طائرة ومروحية"),
        Kind("street", "traffic", setOf("Traffic noise, roadway noise"), 0.30f, false, false, "🛣️", 0xFFFFB21F.toInt(), "دەنگی شەقام", "Street noise", "ضجيج الشارع"),
        Kind("dog", "animals", setOf("Dog", "Bark", "Bow-wow", "Yip", "Howl", "Growling", "Whimper (dog)"), 0.22f, false, true, "🐕", 0xFF1FBF93.toInt(), "سەگ", "Dog barking", "نباح كلب"),
        Kind("cat", "animals", setOf("Cat", "Meow", "Purr", "Caterwaul"), 0.22f, false, false, "🐈", 0xFF1FBF93.toInt(), "پشیلە", "Cat", "قطة"),
        Kind("bird", "animals", setOf("Bird", "Bird vocalization, bird call, bird song", "Chirp, tweet", "Pigeon, dove", "Coo", "Crow", "Caw", "Owl", "Hoot", "Squawk"), 0.22f, false, false, "🐦", 0xFF1FBF93.toInt(), "باڵندە", "Birds", "طيور"),
        Kind("rooster", "animals", setOf("Chicken, rooster", "Crowing, cock-a-doodle-doo", "Cluck", "Fowl", "Duck", "Quack", "Goose"), 0.22f, false, false, "🐓", 0xFF1FBF93.toInt(), "کەڵەشێر و مریشک", "Rooster & chickens", "ديك ودجاج"),
        Kind("farm", "animals", setOf("Livestock, farm animals, working animals", "Cattle, bovinae", "Moo", "Sheep", "Goat", "Bleat", "Horse", "Neigh, whinny"), 0.22f, false, false, "🐄", 0xFF1FBF93.toInt(), "ئاژەڵی ماڵی", "Farm animals", "حيوانات المزرعة"),
        Kind("wild", "animals", setOf("Wild animals", "Roaring cats (lions, tigers)", "Roar"), 0.24f, false, false, "🐺", 0xFF1FBF93.toInt(), "ئاژەڵی کێوی", "Wild animals", "حيوانات برية"),
        Kind("snake", "animals", setOf("Snake", "Rattle"), 0.30f, false, false, "🐍", 0xFF1FBF93.toInt(), "مار", "Snake", "أفعى"),
        Kind("insect", "animals", setOf("Insect", "Cricket", "Mosquito", "Bee, wasp, etc.", "Buzz", "Fly, housefly"), 0.26f, false, false, "🐝", 0xFF1FBF93.toInt(), "مێش و مێروو", "Insects", "حشرات"),
        Kind("frog", "animals", setOf("Frog", "Croak"), 0.26f, false, false, "🐸", 0xFF1FBF93.toInt(), "بۆق", "Frog", "ضفدع"),
        Kind("thunder", "nature", setOf("Thunder", "Thunderstorm"), 0.22f, false, true, "⛈️", 0xFF4A9BE0.toInt(), "هەورەتریشقە", "Thunder", "رعد"),
        Kind("rain", "nature", setOf("Rain", "Raindrop", "Rain on surface"), 0.26f, false, false, "🌧️", 0xFF4A9BE0.toInt(), "باران", "Rain", "مطر"),
        Kind("wind", "nature", setOf("Wind", "Rustling leaves", "Wind noise (microphone)"), 0.30f, false, false, "🌬️", 0xFF4A9BE0.toInt(), "با و زریان", "Wind", "رياح"),
        Kind("flame", "nature", setOf("Fire", "Crackle"), 0.30f, false, true, "🔥", 0xFF4A9BE0.toInt(), "گڕی ئاگر", "Fire crackling", "طقطقة نار"),
        Kind("sea", "nature", setOf("Ocean", "Waves, surf"), 0.26f, false, false, "🌊", 0xFF4A9BE0.toInt(), "شەپۆلی دەریا", "Sea waves", "أمواج البحر"),
        Kind("stream", "nature", setOf("Stream", "Waterfall"), 0.30f, false, false, "💧", 0xFF4A9BE0.toInt(), "ڕووبار و تاڤگە", "River / waterfall", "نهر وشلال"),
        Kind("tap", "home", setOf("Water tap, faucet", "Sink (filling or washing)", "Bathtub (filling or washing)", "Pour", "Trickle, dribble"), 0.26f, false, true, "🚰", 0xFFE8903A.toInt(), "شیری ئاو کراوەتەوە", "Water running", "ماء جارٍ"),
        Kind("kettle", "home", setOf("Boiling", "Steam whistle", "Whistle", "Steam"), 0.26f, false, true, "♨️", 0xFFE8903A.toInt(), "کەتڵی و کوڵان", "Kettle / boiling", "غلاية وغليان"),
        Kind("microwave", "home", setOf("Microwave oven"), 0.26f, false, true, "🍽️", 0xFFE8903A.toInt(), "مایکرۆوەیڤ", "Microwave", "ميكروويف"),
        Kind("kitchen", "home", setOf("Dishes, pots, and pans", "Cutlery, silverware", "Chopping (food)", "Frying (food)"), 0.26f, false, false, "🍳", 0xFFE8903A.toInt(), "ئاشپەزخانە", "Kitchen", "المطبخ"),
        Kind("blender", "home", setOf("Blender"), 0.26f, false, false, "🥤", 0xFFE8903A.toInt(), "تێکەڵکەر", "Blender", "خلاط"),
        Kind("vacuum", "home", setOf("Vacuum cleaner"), 0.26f, false, false, "🧹", 0xFFE8903A.toInt(), "گسکی کارەبایی", "Vacuum cleaner", "مكنسة كهربائية"),
        Kind("hairdryer", "home", setOf("Hair dryer"), 0.26f, false, false, "💨", 0xFFE8903A.toInt(), "سێشوار", "Hair dryer", "مجفف شعر"),
        Kind("toilet", "home", setOf("Toilet flush"), 0.26f, false, false, "🚽", 0xFFE8903A.toInt(), "ئاوی تەوالێت", "Toilet flush", "سيفون المرحاض"),
        Kind("cupboard", "home", setOf("Cupboard open or close", "Drawer open or close"), 0.24f, false, false, "🗄️", 0xFFE8903A.toInt(), "دۆلاب و چەکمەجە", "Cupboard / drawer", "خزانة ودرج"),
        Kind("tools", "home", setOf("Hammer", "Drill", "Power tool", "Sawing", "Jackhammer"), 0.26f, false, false, "🔨", 0xFFE8903A.toInt(), "ئامرازی کار (چەکوش، دریل)", "Tools (hammer, drill)", "أدوات (مطرقة، مثقاب)"),
        Kind("sewing", "home", setOf("Sewing machine"), 0.26f, false, false, "🧵", 0xFFE8903A.toInt(), "مەکینەی دروومان", "Sewing machine", "ماكينة خياطة"),
        Kind("shaver", "home", setOf("Electric shaver, electric razor", "Electric toothbrush"), 0.26f, false, false, "🪒", 0xFFE8903A.toInt(), "مەکینەی ڕیش تاشین", "Shaver", "ماكينة حلاقة"),
        Kind("fan", "home", setOf("Mechanical fan", "Air conditioning"), 0.30f, false, false, "🌀", 0xFFE8903A.toInt(), "پانکە و سپلیت", "Fan / AC", "مروحة ومكيف"),
        Kind("music", "music", setOf("Music", "Song", "Pop music", "Background music"), 0.34f, false, false, "🎵", 0xFF9B6BFF.toInt(), "مۆسیقا", "Music", "موسيقى"),
        Kind("instrument", "music", setOf("Musical instrument", "Guitar", "Piano", "Drum", "Violin, fiddle", "Keyboard (musical)"), 0.32f, false, false, "🎸", 0xFF9B6BFF.toInt(), "ئامێری مۆسیقا", "Instruments", "آلات موسيقية"),
    )
    val byLabel: Map<String, Kind> = HashMap<String, Kind>().also { m -> for (k in kinds) for (l in k.labels) m.putIfAbsent(l, k) }
    val byId: Map<String, Kind> = kinds.associateBy { it.id }

    fun t(ku: String, en: String, ar: String) = when (Locale.getDefault().language) { "ar" -> ar; "en" -> en; else -> ku }
}
