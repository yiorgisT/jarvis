package com.jarvis.assistant.router

/**
 * Greek (el-GR) voice commands. Fork addition (yiorgisT/jarvis).
 *
 * The command parsers in this package match English (and Hinglish) phrasings. Instead of duplicating every parser,
 * a Greek sentence is rewritten here into the English *command frame* the parsers already understand, while the
 * payload (an app name, a search query, a contact, text to type) is kept as the user said it:
 *
 *     "Άνοιξε το Instagram."              -> "open instagram"
 *     "Άνοιξε το Bluetooth."              -> "turn on bluetooth"
 *     "Ψάξε για καιρό στην Αθήνα"         -> "search for καιρό στην αθήνα"
 *     "Δείξε μου τις ειδοποιήσεις μου."  -> "show notifications"
 *
 * The original Greek text is what the language model receives; only the instant (no-model) path uses the rewrite.
 * Matching works on [fold]ed text (lower case, no accents, final sigma as σ), and the main verbs are matched with a
 * small edit-distance tolerance, because both Google's recognizer and Whisper often misplace accents or a letter
 * ("Ανοίξει το", "Ανήξε το"). Pure logic, no Android classes, unit-tested.
 */
object GreekCommands {

    // ---- Text helpers ----

    /** True if [text] contains Greek letters. */
    fun hasGreek(text: String) = text.any { it in 'Ͱ'..'Ͽ' || it in 'ἀ'..'῿' }

    /** Lower case with Greek accents and diaeresis removed and ς written as σ. Keeps the length of [text], character for character. */
    fun fold(text: String): String = buildString(text.length) { for (c in text) append(foldChar(c.lowercaseChar())) }

    private fun foldChar(c: Char): Char = when (c) {
        'ά' -> 'α'; 'έ' -> 'ε'; 'ή' -> 'η'; 'ί', 'ϊ', 'ΐ' -> 'ι'; 'ό' -> 'ο'; 'ύ', 'ϋ', 'ΰ' -> 'υ'; 'ώ' -> 'ω'; 'ς' -> 'σ'
        ';' -> '?' // the Greek question mark (U+037E)
        else -> if (c in 'ἀ'..'῿') polytonic(c) else c
    }

    /** Polytonic letters (rare in recognizer output) folded to their base letter. */
    private fun polytonic(c: Char): Char {
        val base = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull() ?: return c
        return foldChar(base.lowercaseChar())
    }

    /** Folded words: letters, digits and apostrophes only (punctuation becomes a space). */
    fun words(text: String): List<String> =
        fold(java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFC)).replace('’', '\'').split(Regex("[^\\p{L}\\p{N}']+")).map { it.trim('\'') }.filter { it.isNotEmpty() }

    private const val DIGRAPH_SOURCE = "ου|μπ|ντ|γκ|γγ|τζ|τσ|αι|ει|οι|αυ|ευ"

    /**
     * A rough Latin spelling of a Greek word ("τζάρβις" -> "jarvis", "βάιμπερ" -> "vaimper"), for comparing spoken
     * app names with Latin app labels. Not a standard transliteration.
     */
    fun transliterate(text: String): String {
        val f = fold(text)
        val out = StringBuilder()
        var i = 0
        val pairs = mapOf(
            "ου" to "ou", "μπ" to "b", "ντ" to "d", "γκ" to "g", "γγ" to "g", "τζ" to "j", "τσ" to "ts",
            "αι" to "e", "ει" to "i", "οι" to "i", "αυ" to "av", "ευ" to "ev",
        )
        val single = mapOf(
            'α' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "i", 'θ' to "th", 'ι' to "i",
            'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'π' to "p", 'ρ' to "r", 'σ' to "s",
            'τ' to "t", 'υ' to "i", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o",
        )
        while (i < f.length) {
            val two = if (i + 1 < f.length) f.substring(i, i + 2) else ""
            val p = pairs[two]
            if (p != null) { out.append(p); i += 2; continue }
            out.append(single[f[i]] ?: f[i].toString())
            i++
        }
        return out.toString()
    }

    internal fun editDistance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    /** [word] is [target] or a near miss of it (one letter for words of 5+ letters, two for 9+). */
    private fun near(word: String, target: String): Boolean {
        if (word == target) return true
        if (target.length < 5 || word.isEmpty() || word[0] != target[0]) return false
        if (sound(word) == sound(target)) return true
        val max = if (target.length >= 9) 2 else 1
        return kotlin.math.abs(word.length - target.length) <= max && editDistance(word, target) <= max
    }

    private fun nearAny(word: String, targets: Collection<String>) = targets.any { near(word, it) }

    // ---- Vocabulary (all folded) ----

    private val ARTICLES = setOf("ο", "η", "το", "οι", "τα", "τον", "την", "τη", "του", "τησ", "των", "τουσ", "τισ", "τι", "ενα", "μια", "μια", "εναν")
    private val INTO = setOf("στο", "στη", "στην", "στον", "στα", "στουσ", "στισ", "σε", "στ'", "στ")
    private val CALL_NAMES = setOf("τζαρβισ", "jarvis", "τζαρβι", "τζαρβη", "τζαρβησ", "τζαβισ")
    private val GREETINGS = setOf("χει", "εϊ", "ει", "hey", "γεια", "οκ", "ok", "οκει", "okay", "λοιπον")

    private val OPEN = setOf("ανοιξε", "ανοιξτε", "ανοιγε", "ανοιξεισ", "εκκινησε", "ξεκινα", "ξεκινησε", "τρεξε", "μπεσ", "μπεσ'")
    private val CLOSE = setOf("κλεισε", "κλειστε", "απενεργοποιησε", "σβησε", "σβηστε")
    private val ENABLE = setOf("ενεργοποιησε", "αναψε", "αναψτε")
    private val SHOW = setOf("δειξε", "δειξτε", "εμφανισε", "δωσε")
    private val SEARCH = setOf("ψαξε", "ψαξτε", "αναζητησε", "γκουγκλαρε", "γουγλαρε")
    private val LOWER = setOf("χαμηλωσε", "μειωσε", "κατεβασε", "κατεβαστε", "χαμηλωστε")
    private val RAISE = setOf("δυναμωσε", "ανεβασε", "αυξησε", "ανεβαστε", "δυναμωστε")
    private val CALL = setOf("καλεσε", "τηλεφωνησε", "παρε", "καλεστε")
    private val TYPE = setOf("γραψε", "πληκτρολογησε", "γραψτε")
    private val PLAY = setOf("παιξε", "παιξτε", "βαλε")
    private val GO = setOf("πηγαινε", "παμε", "γυρνα", "γυρισε", "πηγαινετε")
    private val TAKE = setOf("τραβηξε", "βγαλε", "κανε", "παρε")
    private val SET = setOf("βαλε", "ρυθμισε", "ορισε", "φτιαξε", "κανε")
    private val TAP = setOf("πατα", "πατησε", "αγγιξε", "επελεξε", "διαλεξε", "κανε κλικ")

    /** Things that are switched on and off; "άνοιξε το Bluetooth" means "turn it on", not "open an app". */
    private val TOGGLES = linkedMapOf(
        "bluetooth" to "bluetooth", "μπλουτουθ" to "bluetooth", "μπλουτουσ" to "bluetooth", "μπλουτουφ" to "bluetooth",
        "wifi" to "wifi", "wi fi" to "wifi", "γουαιφαι" to "wifi", "ουαιφαι" to "wifi", "γουι φι" to "wifi", "ασυρματο" to "wifi",
        "δεδομενα" to "mobile data", "κινητα δεδομενα" to "mobile data", "data" to "mobile data",
        "τοποθεσια" to "location", "gps" to "location", "τζιπιεσ" to "location",
        "hotspot" to "hotspot", "χοτσποτ" to "hotspot", "σημειο προσβασησ" to "hotspot",
        "λειτουργια πτησησ" to "airplane mode", "λειτουργια αεροπλανου" to "airplane mode", "πτηση" to "airplane mode",
        "φακο" to "flashlight", "φακοσ" to "flashlight", "φακακι" to "flashlight", "φλασ" to "flashlight", "flash" to "flashlight",
    )

    /** Greek and Greek-spelled app names -> the English names the app matcher knows. */
    private val APPS = linkedMapOf(
        "ρυθμισεισ" to "settings", "ρυθμιση" to "settings", "καμερα" to "camera", "φωτογραφικη μηχανη" to "camera",
        "ρολοι" to "clock", "ξυπνητηρι" to "clock", "ημερολογιο" to "calendar", "επαφεσ" to "contacts", "μηνυματα" to "messages",
        "τηλεφωνο" to "phone", "συλλογη" to "gallery", "φωτογραφιεσ" to "photos", "αριθμομηχανη" to "calculator",
        "κομπιουτερακι" to "calculator", "χαρτεσ" to "maps", "χαρτη" to "maps", "χαρτησ" to "maps", "αρχεια" to "files",
        "περιηγητη" to "chrome", "browser" to "chrome", "μπραουζερ" to "chrome", "καταστημα" to "play store",
        "ινσταγκραμ" to "instagram", "ινσταγραμ" to "instagram", "ινστα" to "instagram", "ινσταγκρα" to "instagram",
        "γιουτιουμπ" to "youtube", "γιουτουμπ" to "youtube", "γιουτουπ" to "youtube", "ιουτιουμπ" to "youtube",
        "φεισμπουκ" to "facebook", "φεισ μπουκ" to "facebook", "φεισμπουκ" to "facebook", "μεσεντζερ" to "messenger",
        "βαιμπερ" to "viber", "βαιμπερ" to "viber", "βαϊμπερ" to "viber", "γουατσαπ" to "whatsapp", "ουατσαπ" to "whatsapp",
        "γουοτσαπ" to "whatsapp", "βατσαπ" to "whatsapp", "τικ τοκ" to "tiktok", "τικτοκ" to "tiktok", "σποτιφαι" to "spotify",
        "τζιμειλ" to "gmail", "τζημειλ" to "gmail", "τζι μειλ" to "gmail", "κρωμ" to "chrome", "κρομ" to "chrome",
        "νετφλιξ" to "netflix", "τελεγκραμ" to "telegram", "σναπτσατ" to "snapchat", "σνατσατ" to "snapchat",
        "γκουγκλ μαπσ" to "maps", "γκουγκλ" to "google", "γουγλ" to "google", "μαπσ" to "maps", "τουιτερ" to "twitter",
        "λινκντιν" to "linkedin", "ζουμ" to "zoom", "ντραιβ" to "drive", "πλει στορ" to "play store", "πλεϊ στορ" to "play store",
        "πλει σταρ" to "play store", "ταξιμπιτ" to "taxibeat", "efood" to "efood", "ιφουντ" to "efood", "ιφουντ" to "efood",
        "ουμπερ" to "uber", "ρεβολουτ" to "revolut", "σκαιπ" to "skype", "τιμσ" to "teams", "αουτλουκ" to "outlook",
    )

    private val NUMBERS = mapOf(
        "ενα" to 1, "μια" to 1, "μιαν" to 1, "ενοσ" to 1, "δυο" to 2, "τρια" to 3, "τρεισ" to 3, "τεσσερα" to 4, "τεσσερισ" to 4,
        "πεντε" to 5, "εξι" to 6, "επτα" to 7, "εφτα" to 7, "οκτω" to 8, "οχτω" to 8, "εννεα" to 9, "εννια" to 9, "δεκα" to 10,
        "εντεκα" to 11, "δωδεκα" to 12, "δεκατρια" to 13, "δεκατεσσερα" to 14, "δεκαπεντε" to 15, "δεκαεξι" to 16,
        "δεκαεπτα" to 17, "δεκαεφτα" to 17, "δεκαοκτω" to 18, "δεκαοχτω" to 18, "δεκαεννεα" to 19, "δεκαεννια" to 19,
        "εικοσι" to 20, "τριαντα" to 30, "σαραντα" to 40, "πενηντα" to 50, "εξηντα" to 60, "εβδομηντα" to 70,
        "ογδοντα" to 80, "ενενηντα" to 90, "εκατο" to 100,
    )

    /** Replaces number words with digits: "είκοσι πέντε λεπτά" -> "25 λεπτα". Works on folded words. */
    internal fun digits(ws: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < ws.size) {
            val n = NUMBERS[ws[i]]
            if (n == null) { out += ws[i]; i++; continue }
            var total = n
            var j = i + 1
            // "είκοσι πέντε", "είκοσι και πέντε"
            if (n % 10 == 0 && n >= 20 && n < 100) {
                val k = if (j < ws.size && ws[j] == "και") j + 1 else j
                val unit = ws.getOrNull(k)?.let { NUMBERS[it] }
                if (unit != null && unit < 10) { total += unit; j = k + 1 }
            }
            out += total.toString()
            i = j
        }
        return out
    }

    // ---- Stop, yes and no ----

    private val STOP = setOf(
        "σταματα", "σταματα το", "σταματα τωρα", "σταματησε", "σταματηστε", "σταμα", "στοπ", "αρκετα", "φτανει", "σωπα",
        "σκασε", "ησυχια", "ακυρο", "ακυρωσε", "ακυρωσε το", "ασ' το", "ασ'το", "ασ το", "αστο", "αφησε το", "αφησ' το",
        "αφησε", "ξεχασε το", "ξεχασ' το", "παρατα το", "παρατα", "τιποτα", "τιποτα δεν πειραζει", "δεν πειραζει",
        "περιμενε", "μισο", "μισο λεπτο", "οχι σταματα", "οκ σταματα", "ενταξει σταματα", "σταματα να μιλασ", "βουλωσ' το",
        "παψε", "παυση", "κοψε το", "στοπ τωρα",
    )

    /** "Σταμάτα", "άκυρο", "άσ' το": the user wants Jarvis to stop. */
    fun isStop(text: String): Boolean = isStopWords(words(text)) || isStopWords(words(respell(text)))

    private fun isStopWords(ws: List<String>): Boolean {
        val t = ws.dropWhile { it in CALL_NAMES || it in GREETINGS }.joinToString(" ")
        if (t.isEmpty()) return false
        return t in STOP_PHRASES || t.split(' ').let { it.size <= 2 && near(it[0], "σταματα") && (it.size == 1 || it[1] in setOf("το", "τωρα")) }
    }

    private val YES = setOf(
        "ναι", "ναι ναι", "ναι προχωρα", "ναι στειλε το", "ναι στειλ' το", "ναι καλεσε", "ναι παρε", "ναι καν' το", "ναι κανε το", "ναι σιγουρα",
        "ναι παρακαλω", "ναι ενταξει", "ενταξει", "οκ", "οκει", "ok", "okay", "προχωρα", "προχωρα το", "συνεχισε", "στειλε το",
        "στειλ' το", "καν' το", "κανε το", "σιγουρα", "βεβαιωσ", "βεβαιοτατα", "φυσικα", "επιβεβαιωνω", "επιβεβαιωση",
        "μαλιστα", "ακριβωσ", "σωστα", "ναι σωστα", "ναι αυτο", "παρ' τον", "παρ' την", "παρε τον", "παρε την", "καλεσε τον",
        "καλεσε την", "αυτο", "αυτο ακριβωσ", "ναι αυτο ακριβωσ",
    )

    // Compared as [words] writes them ("στείλ' το" -> "στειλ το").
    private val YES_WORDS by lazy { YES.map { words(it).joinToString(" ") }.toSet() }
    private val STOP_PHRASES by lazy { STOP.map { words(it).joinToString(" ") }.toSet() }

    /** True only for a clear Greek yes. Anything containing a no ("όχι", "μην") is not a yes. */
    fun isYes(answer: String?): Boolean {
        val ws = words(answer ?: return false)
        if (ws.isEmpty() || ws.any { it in setOf("οχι", "μη", "μην", "δεν", "ακυρο", "ακυρωσε", "σταματα") }) return false
        return ws.joinToString(" ") in YES_WORDS
    }

    /** Spoken ordinals in an answer ("το πρώτο", "τη δεύτερη"), as an index. */
    val ORDINALS: Map<String, Int> = mapOf(
        "πρωτο" to 0, "πρωτη" to 0, "πρωτοσ" to 0, "πρωτον" to 0, "δευτερο" to 1, "δευτερη" to 1, "δευτεροσ" to 1, "δευτερον" to 1,
        "τριτο" to 2, "τριτη" to 2, "τριτοσ" to 2, "τριτον" to 2,
    )

    // ---- Confirmation gate: labels of controls that send, call, pay or delete ----

    private val SENSITIVE_STEMS = listOf(
        "αποστολ", "αποστειλ", "στειλε", "κληση", "καλεσε", "τηλεφωνησε", "πληρωμ", "πληρωσ", "πληρωσε", "μεταφορα χρηματων",
        "εμβασμα", "αγορα", "αγορασε", "παραγγελ", "ολοκληρωση παραγγελιασ", "διαγραφ", "διαγραψε", "δημοσιευσ", "δημοσιευση",
        "κοινοποιησ", "κοινοποιηση", "απαντηση", "απαντησε", "υποβολ", "υποβαλ", "επιβεβαιωση πληρωμησ", "μοιρασου",
    )

    /** True if a control with this (Greek) label sends, calls, pays, posts or deletes something. */
    fun isSensitiveLabel(label: String): Boolean {
        val f = words(label).joinToString(" ")
        return f.isNotEmpty() && SENSITIVE_STEMS.any { f.startsWith(it) }
    }

    /** Greek labels that only navigate (always safe to tap). */
    val NAVIGATION_LABELS = setOf("αναζητηση", "πισω", "αρχικη", "μενου", "κλεισιμο", "επομενη σελιδα", "προηγουμενη σελιδα")

    // ---- Wake word and recognizer artefacts ----

    /** "Τζάρβις", "Jarvis", "Χέι Τζάρβις" at the start of what was heard. */
    fun isWakeWord(word: String): Boolean {
        val f = fold(word).filter { it.isLetter() }
        if (f.isEmpty()) return false
        val latin = if (hasGreek(f)) transliterate(f) else f
        // Whisper writes the English name as Greek: "Τζάρβις", "Ζάρβις", or without its first sound, "αρβάς".
        return latin.length >= 4 && editDistance(latin, "jarvis") <= 1 || f in CALL_NAMES ||
            "arv" in latin && latin.length in 4..8 && editDistance(latin, "jarvis") <= 2
    }

    /** Drops the wake word, a greeting before it and Jarvis's own "Ναι;"/"Yes?" prompt from the start of [text]. */
    fun stripLead(text: String): String {
        var ws = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val wake = ws.take(3).indexOfFirst { isWakeWord(it) }
        if (wake >= 0) ws = ws.drop(wake + 1)
        while (ws.isNotEmpty() && fold(ws.first()).filter { it.isLetter() } in setOf("ναι", "yes", "ναιναι")) ws = ws.drop(1)
        return ws.joinToString(" ").trimStart(',', '.', '!', '?', ';', ' ', '·')
    }

    /** Sentences Whisper is known to produce from silence or noise (subtitle credits and the like). */
    private val HALLUCINATIONS = listOf(
        "υποτιτλοι", "υποτιτλισμοσ", "μεταφραση", "ευχαριστω για την παρακολουθηση", "ευχαριστουμε για την παρακολουθηση",
        "ευχαριστω που παρακολουθησατε", "κανετε εγγραφη", "εγγραφειτε", "subtitles", "thank you for watching",
        "authorwave", "amara org", "μουσικη", "music",
    )

    /** True if a Whisper transcript is one of its typical inventions rather than speech. */
    fun isHallucination(text: String): Boolean {
        val f = words(text).joinToString(" ")
        if (f.isEmpty()) return true
        if (HALLUCINATIONS.any { f.startsWith(it) || f == it }) return true
        // The same short word over and over ("παι, παι, παι ...") is a decoding loop.
        val ws = f.split(' ')
        return ws.size >= 6 && ws.toSet().size <= 2
    }

    // ---- Command frames ----


    /**
     * Rewrites a Greek command into the English frame the parsers understand, keeping the payload. Text without
     * Greek letters (or a Greek sentence that is not a recognisable command) is returned with only the Greek steps
     * rewritten; unrecognised Greek stays as it was, so the model still sees the user's own words.
     */
    fun toCanonical(raw: String): String {
        if (!hasGreek(raw)) return raw
        // Steps joined by "και", "μετά", "κι" are rewritten one by one ("άνοιξε το YouTube και παίξε ...").
        val parts = splitSteps(raw)
        return parts.joinToString(" and ") { rewriteStep(it) }
    }

    // Matched on folded text (same length as the original). No \b: on the JVM it only knows ASCII letters.
    private val STEP_SPLIT = Regex("""\s*,?\s*(?<!\p{L})(?:και μετα|κι επειτα|και επειτα|και|κι|μετα|επειτα|υστερα)\s+""")
    private val STEP_VERBS by lazy { OPEN + CLOSE + ENABLE + SHOW + SEARCH + LOWER + RAISE + CALL + TYPE + PLAY + GO + TAKE + SET + setOf("στειλε") }

    /** Splits only where the next part starts with a command verb ("ψάξε για Tom και Jerry" stays whole). */
    private fun splitSteps(raw: String): List<String> {
        val pieces = mutableListOf<String>()
        var last = 0
        for (m in STEP_SPLIT.findAll(fold(raw))) {
            val rest = raw.substring(m.range.last + 1)
            val first = words(rest).firstOrNull() ?: continue
            if (nearAny(first, STEP_VERBS) && m.range.first > last) {
                pieces += raw.substring(last, m.range.first)
                last = m.range.last + 1
            }
        }
        pieces += raw.substring(last)
        return pieces.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** One step: the folded words and, for each, the original word (same index), so payloads keep accents and case. */
    private class Step(val folded: List<String>, val original: List<String>) {
        fun text(from: Int, to: Int = folded.size) = original.subList(from, to).joinToString(" ")
        fun f(from: Int, to: Int = folded.size) = folded.subList(from, to).joinToString(" ")
        val size get() = folded.size
    }

    private fun stepOf(raw: String): Step {
        val original = raw.replace('’', '\'').split(Regex("[^\\p{L}\\p{N}'+:%]+")).map { it.trim('\'') }.filter { it.isNotEmpty() }
        val f = original.map { fold(it) }
        // Leading "Τζάρβις", "χέι", "σε παρακαλώ" are dropped, as are trailing "παρακαλώ", "τώρα".
        var start = 0
        while (start < f.size && (f[start] in GREETINGS || isWakeWord(original[start]) || f[start] in setOf("παρακαλω", "μπορεισ", "μπορειτε", "θελω", "θελω να") ||
                (start > 0 && f[start - 1] == "γεια" && f[start] in setOf("σου", "σασ")))) start++
        // "μπορείς να ανοίξεις ..." -> "ανοίξεις ..."
        if (start < f.size && f[start] == "να") start++
        var end = f.size
        while (end > start && f[end - 1] in setOf("παρακαλω", "τωρα", "αμεσωσ", "αμεσα", "γρηγορα")) end--
        return Step(f.subList(start, end), original.subList(start, end))
    }

    private fun rewriteStep(raw: String): String {
        rewrite(raw)?.let { return it }
        // Whisper often spells a word as it sounds ("Τι όρα είναι", "Ανήξε το Instagram"): try the usual spelling.
        val fixed = respell(raw)
        return if (fixed != raw) rewrite(fixed) ?: raw else raw
    }

    private fun rewrite(raw: String): String? {
        val s = stepOf(raw)
        if (s.size == 0) return null
        return phrase(s) ?: frame(s)
    }

    // ---- Spelling as a recognizer writes it ----

    /**
     * How a folded Greek word sounds: letters and pairs pronounced alike in Modern Greek are written the same
     * (ω/ο; η, υ, ει, οι, υι as ι; αι as ε; double consonants as one). "φωτινότητα" and "φωτεινότητα" sound alike.
     */
    internal fun sound(folded: String): String {
        // Whisper sometimes spells ξ and ψ as two letters ("ανοίκσε").
        var w = folded.replace("κσ", "ξ").replace("πσ", "ψ").replace("ου", "\u0001").replace("αυ", "αβ").replace("ευ", "εβ")
            .replace("ει", "ι").replace("οι", "ι").replace("υι", "ι").replace("αι", "ε")
            .replace('η', 'ι').replace('υ', 'ι').replace('ω', 'ο')
        w = buildString { for (c in w) if (isEmpty() || c != last() || c in "αεικο") append(c) }
        return w.replace("\u0001", "ου")
    }

    /** The words this parser knows, by sound, for [respell]. */
    private val KNOWN_BY_SOUND: Map<String, String> by lazy {
        val known = linkedSetOf<String>()
        val greek = Regex("[α-ω]{3,}")
        val vocab = OPEN + CLOSE + ENABLE + SHOW + SEARCH + LOWER + RAISE + CALL + TYPE + PLAY + GO + TAKE + SET + TAP +
            ARTICLES + INTO + STOP + YES + TOGGLES.keys + APPS.keys + NUMBERS.keys + CONTINUES + CANCEL_VERBS +
            CANCEL_OBJECTS + PAGE_WORDS.keys + PHONE_WORDS + QUESTION_OPENERS + setOf("φωτεινοτητα", "ενταση")
        vocab.forEach { phrase -> greek.findAll(phrase).forEach { known += it.value } }
        listOf(
            TIME, DATE, BATTERY, STATUS, BACKGROUND, LANG_EL, LANG_EN, MODE, MUTE, UNMUTE, NEXT, PREV, PAUSE_MUSIC,
            PLAY_MUSIC, BACK, HOME, RECENTS, QUICK, NOTIFICATIONS, SCREENSHOT, LOCK, SCROLL, CAMERA, DOWNLOAD_MODEL,
        ).forEach { r -> greek.findAll(r.pattern).forEach { known += it.value } }
        val bySound = HashMap<String, String>()
        for (w in known) bySound.putIfAbsent(sound(w), w)
        bySound
    }
    private val KNOWN_WORDS: Set<String> by lazy { KNOWN_BY_SOUND.values.toSet() }

    /** Replaces each Greek word this parser doesn't know with a known word that sounds the same. */
    internal fun respell(raw: String): String = raw.trim().split(Regex("\\s+")).joinToString(" ") { w ->
        val f = fold(w).filter { it.isLetter() }
        if (f.length < 3 || !hasGreek(f) || f in KNOWN_WORDS) w else KNOWN_BY_SOUND[sound(f)] ?: w
    }

    // Whole-sentence phrases (folded, punctuation removed).
    private val TIME = Regex("""^(?:τι ωρα (?:ειναι|εχουμε|πηγε)(?: τωρα)?|ποια ειναι η ωρα|πεσ μου (?:την|τη) ωρα|η ωρα|ωρα|τι ωρα ειναι παρακαλω)$""")
    private val DATE = Regex("""^(?:τι (?:ημερομηνια|μερα|ημερα) (?:ειναι|εχουμε)(?: σημερα)?|ποια (?:ειναι η )?(?:ημερομηνια|μερα)(?: ειναι)?(?: σημερα)?|τι μερα ειναι σημερα|πεσ μου (?:την|τη) ημερομηνια|ημερομηνια)$""")
    private val BATTERY = Regex("""^(?:ποση (?:μπαταρια|μπαταρεια) (?:εχω|εχει|μου μενει|εχει μεινει|εχουμε)(?: ακομα)?|τι (?:ποσοστο )?μπαταρια εχω|ποσο (?:ποσοστο )?μπαταρια εχω|επιπεδο μπαταριασ|μπαταρια|ποσοστο μπαταριασ|ποσο εχει η μπαταρια)$""")
    private val STATUS = Regex("""^(?:τι κανεισ(?: τωρα)?|τι δουλευεισ(?: τωρα)?|με τι ασχολεισαι(?: τωρα)?|τι τρεχει(?: τωρα)?|ποια εργασια τρεχει|τι εργασια τρεχει|καταστασ[ηε] εργασιασ)$""")
    private val BACKGROUND = Regex("""^(?:(?:συνεχισε|τρεξε|κανε|βαλε|στειλε|αφησε|κρατα)(?: το| την| τη| αυτο)?(?: εργασια)? (?:στο|σε) (?:παρασκηνιο|background)|παρασκηνιο)$""")
    private val LANG_EL = Regex("""^(?:(?:μιλα|μιλησε|μιλατε|απαντα|απαντησε|ακου|καταλαβαινε|γυρνα|αλλαξε)(?: μου)?(?: σε| στα)? ελληνικα|ελληνικη λειτουργια|λειτουργια ελληνικων|ελληνικα παρακαλω)$""")
    private val LANG_EN = Regex("""^(?:(?:μιλα|μιλησε|μιλατε|απαντα|απαντησε|ακου|καταλαβαινε|γυρνα|αλλαξε)(?: μου)?(?: σε| στα)? αγγλικα|αγγλικη λειτουργια|λειτουργια αγγλικων)$""")
    private val MODE = Regex("""^(?:(?:βαλε|γυρνα|αλλαξε|περασε)(?: σε| στη| στην)? )?(?:λειτουργια )?(εκτοσ συνδεσησ|offline|χωρισ ιντερνετ|online|με ιντερνετ|αυτοματη|auto)(?: λειτουργια)?$""")
    private val MUTE = Regex("""^(?:σιγαση|βαλε (?:το κινητο |το τηλεφωνο )?(?:στο |σε )?(?:αθορυβο|σιγαση|σιωπηλο)|κανε σιγαση|αθορυβο|σιωπηλο)$""")
    private val UNMUTE = Regex("""^(?:καταργηση σιγασησ|βγαλε (?:την |τη )?σιγαση|αναιρεση σιγασησ|βγαλε το αθορυβο)$""")
    private val NEXT = Regex("""^(?:(?:βαλε |παιξε |παμε )?(?:το )?επομενο(?: τραγουδι| κομματι)?|παραλειψη|προσπερασε(?: το)?(?: τραγουδι)?)$""")
    private val PREV = Regex("""^(?:(?:βαλε |παιξε |παμε )?(?:το )?προηγουμενο(?: τραγουδι| κομματι)?)$""")
    private val PAUSE_MUSIC = Regex("""^(?:παυση|σταματα|σταματησε|κοψε)(?: τη| την)? (?:μουσικη|τραγουδι|αναπαραγωγη)$|^παυση μουσικησ$""")
    private val PLAY_MUSIC = Regex("""^(?:παιξε|βαλε|συνεχισε|ξεκινα)(?: τη| την| λιγη| το)? (?:μουσικη|τραγουδι|αναπαραγωγη)$""")
    private val BACK = Regex("""^(?:(?:πηγαινε|γυρνα|γυρισε|παμε) )?πισω$""")
    private val HOME = Regex("""^(?:(?:πηγαινε|γυρνα|γυρισε|παμε|δειξε μου|δειξε) )?(?:(?:σ)?την |(?:σ)?τη )?αρχικη(?: οθονη| σελιδα)?$""")
    private val RECENTS = Regex("""^(?:(?:δειξε|ανοιξε)(?: μου)? )?(?:τισ )?(?:προσφατεσ|ανοιχτεσ) (?:εφαρμογεσ|εργασιεσ)$""")
    private val QUICK = Regex("""^(?:(?:δειξε|ανοιξε|κατεβασε)(?: μου)? )?(?:τισ )?γρηγορεσ ρυθμισεισ$""")
    private val NOTIFICATIONS = Regex("""^(?:(?:δειξε|ανοιξε|κατεβασε|ελεγξε|διαβασε)(?: μου)? )?(?:(?:τισ|την|τη) )?(?:ειδοποιησεισ|ειδοποιηση|ενημερωσεισ)(?: μου)?$""")
    private val SCREENSHOT = Regex("""^(?:(?:τραβηξε|βγαλε|κανε|παρε)(?: ενα| μια)? )?(?:στιγμιοτυπο(?: οθονησ)?|screenshot|σκριν σοτ|σκρινσοτ|φωτογραφια (?:τησ )?οθονησ)$""")
    private val LOCK = Regex("""^κλειδωσε(?: (?:την |τη )?οθονη| το (?:κινητο|τηλεφωνο))?$""")
    private val SCROLL = Regex("""^(?:κυλησε|σκρολαρε|σκρολαρισε|συρε|πηγαινε|κατεβα|ανεβα)(?: λιγο)?(?: προσ τα)? (πανω|κατω|αριστερα|δεξια)$|^(πανω|κατω)$""")
    private val CAMERA = Regex("""^(?:ανοιξε|ξεκινα)(?: την| τη)? (?:καμερα|φωτογραφικη μηχανη)$""")
    private val DOWNLOAD_MODEL = Regex("""^(?:κατεβασε|εγκαταστησε)(?: το)? (?:τοπικο|offline) (?:μοντελο)$""")

    private fun phrase(s: Step): String? {
        val f = s.f(0)
        return when {
            TIME.matches(f) -> "what time is it"
            DATE.matches(f) -> "what is the date today"
            BATTERY.matches(f) -> "what is the battery level"
            STATUS.matches(f) -> "what are you doing"
            BACKGROUND.matches(f) -> "put it in the background"
            LANG_EL.matches(f) -> "speak in greek"
            LANG_EN.matches(f) -> "speak in english"
            MUTE.matches(f) -> "mute"
            UNMUTE.matches(f) -> "unmute"
            NEXT.matches(f) -> "next song"
            PREV.matches(f) -> "previous song"
            PAUSE_MUSIC.matches(f) -> "pause music"
            PLAY_MUSIC.matches(f) -> "play music"
            BACK.matches(f) -> "go back"
            HOME.matches(f) -> "go home"
            RECENTS.matches(f) -> "show recent apps"
            QUICK.matches(f) -> "open quick settings"
            NOTIFICATIONS.matches(f) -> "show notifications"
            SCREENSHOT.matches(f) -> "take a screenshot"
            LOCK.matches(f) -> "lock the phone"
            CAMERA.matches(f) -> "open camera"
            DOWNLOAD_MODEL.matches(f) -> "download the offline model"
            else -> MODE.matchEntire(f)?.let { m ->
                val explicit = s.size > 1
                if (!explicit) null else when (m.groupValues[1]) {
                    "εκτοσ συνδεσησ", "offline", "χωρισ ιντερνετ" -> "offline mode"
                    "online", "με ιντερνετ" -> "online mode"
                    else -> "auto mode"
                }
            } ?: SCROLL.matchEntire(f)?.let { m ->
                val dir = m.groupValues.drop(1).first { it.isNotEmpty() }
                "scroll " + when (dir) { "πανω" -> "up"; "αριστερα" -> "left"; "δεξια" -> "right"; else -> "down" }
            } ?: if (isStop(f)) "stop" else null
        }
    }

    /** Index of the first word after articles / "μου" / "στο" starting at [i]. */
    private fun skipFillers(s: Step, i0: Int, alsoInto: Boolean = false): Int {
        var i = i0
        while (i < s.size && (s.folded[i] in ARTICLES || s.folded[i] == "μου" || (alsoInto && s.folded[i] in INTO))) i++
        return i
    }

    private fun toggleAt(s: Step, i: Int): Pair<String, Int>? {
        for (len in 3 downTo 1) {
            if (i + len > s.size) continue
            val key = s.f(i, i + len)
            TOGGLES[key]?.let { return it to i + len }
        }
        return null
    }

    private fun frame(s: Step): String? {
        val v = s.folded[0]
        val two = if (s.size > 1) v + " " + s.folded[1] else v
        // Cancel / stop the task, optionally followed by a new command: "ακύρωσε αυτό και άνοιξε το YouTube".
        cancel(s)?.let { return it }
        // Memory phrases are handled by [memoryIntent] on the original text.
        return when {
            nearAny(v, OPEN) -> openFrame(s, 1)
            v == "πηγαινε" || v == "παμε" -> {
                val i = skipFillers(s, 1, alsoInto = true)
                if (i < s.size) "open ${appName(s, i)}" else null
            }
            nearAny(v, ENABLE) -> toggleFrame(s, 1, on = true)
            nearAny(v, CLOSE) -> toggleFrame(s, 1, on = false) ?: closeApp(s)
            nearAny(v, SHOW) -> showFrame(s)
            nearAny(v, SEARCH) || (v == "βρεσ" && s.size > 2) -> searchFrame(s)
            nearAny(v, LOWER) -> levelFrame(s, up = false)
            nearAny(v, RAISE) -> levelFrame(s, up = true)
            two == "παρε τηλεφωνο" || two == "παρε τηλ" -> callFrame(s, 2)
            v == "παρε" && s.size >= 2 && s.folded[1] in setOf("τον", "την", "τη", "τουσ") -> callFrame(s, 1)
            nearAny(v, CALL) && v != "παρε" -> callFrame(s, 1)
            nearAny(v, TYPE) && s.size >= 2 -> "type ${s.text(1)}"
            v == "στειλε" || v == "στειλτε" -> sendFrame(s)
            v in SET || v == "κανε" -> setFrame(s)
            nearAny(v, PLAY) -> playFrame(s)
            v in TAP || two == "κανε κλικ" -> tapFrame(s)
            v == "ξυπνα" || two == "ξυπνησε με" -> alarmText(s, 1)
            v == "ενταση" || v == "φωτεινοτητα" -> levelFrame(s, up = null)
            else -> null
        }
    }

    private val CANCEL_VERBS = setOf("ακυρωσε", "ακυρο", "σταματα", "σταματησε", "ασ'", "ασ", "αστο", "ασ'το", "παρατα", "ξεχασε", "αφησε")
    private val CANCEL_OBJECTS = setOf("το", "αυτο", "την", "τη", "ενεργεια", "εργασια", "εντολη", "αιτημα", "αυτη", "αυτην", "λοιπον", "τωρα")

    private fun cancel(s: Step): String? {
        if (!nearAny(s.folded[0], CANCEL_VERBS) && s.folded[0] !in CANCEL_VERBS) return null
        var i = 1
        while (i < s.size && s.folded[i] in CANCEL_OBJECTS) i++
        if (i == s.size) return "cancel action"
        return null // anything else after "σταμάτα" ("σταμάτα τη μουσική") is not a task cancel
    }

    private fun openFrame(s: Step, from: Int): String? {
        // "άνοιξέ μου" / "άνοιξε μου"
        var i = skipFillers(s, from)
        if (i >= s.size) return null
        toggleAt(s, i)?.let { (thing, end) ->
            if (end == s.size || s.f(end).let { it == "μου" || it.isEmpty() }) {
                return if (thing == "flashlight") "turn on the flashlight" else "turn on $thing"
            }
        }
        val f = s.f(i)
        if (f.startsWith("ρυθμισεισ ") || f.startsWith("τισ ρυθμισεισ ")) {
            // "άνοιξε τις ρυθμίσεις του Bluetooth" -> bluetooth settings
            val rest = s.folded.drop(i + 1).filter { it !in ARTICLES && it != "για" }
            val page = rest.joinToString(" ").let { r -> TOGGLES[r] ?: PAGE_WORDS[r] }
            if (page != null) return "open $page settings"
        }
        // "άνοιξε το YouTube και παίξε ..." is split before this; "άνοιξε στο YouTube το X" -> play
        return "open ${appName(s, i)}"
    }

    private val PAGE_WORDS = mapOf(
        "οθονησ" to "display", "οθονη" to "display", "ηχου" to "sound", "ηχοσ" to "sound", "μπαταριασ" to "battery",
        "μπαταρια" to "battery", "εφαρμογων" to "apps", "εφαρμογεσ" to "apps", "αποθηκευσησ" to "storage",
        "προσβασιμοτητασ" to "accessibility", "γλωσσασ" to "language", "γλωσσα" to "language", "ειδοποιησεων" to "notification",
        "ημερομηνιασ" to "date", "φωτεινοτητασ" to "brightness", "wifi" to "wifi", "δικτυου" to "wifi", "δεδομενων" to "mobile data",
    )

    /** The app named from word [i] on: a known Greek name in English, otherwise the words as said (lower case). */
    private fun appName(s: Step, i: Int): String {
        var end = s.size
        if (end > i + 1 && s.folded[end - 1] in setOf("εφαρμογη", "app", "μου")) end--
        val key = s.f(i, end)
        APPS[key]?.let { return it }
        val noApp = s.folded.subList(i, end).filter { it != "εφαρμογη" && it != "την" && it != "το" }.joinToString(" ")
        APPS[noApp]?.let { return it }
        // One near miss of a Greek-spelled name ("ινσταγκραμμ").
        APPS.entries.firstOrNull { (k, _) -> k.length >= 5 && near(noApp, k) }?.let { return it.value }
        return s.text(i, end).lowercase()
    }

    private fun toggleFrame(s: Step, from: Int, on: Boolean): String? {
        val i = skipFillers(s, from)
        val (thing, end) = toggleAt(s, i) ?: return null
        if (end != s.size) return null
        val word = if (on) "on" else "off"
        return if (thing == "flashlight") "turn $word the flashlight" else "turn $word $thing"
    }

    private fun closeApp(s: Step): String? = null // closing an app is phone control (the model), not an instant command

    private fun showFrame(s: Step): String? {
        var i = skipFillers(s, 1)
        if (i >= s.size) return null
        val f = s.f(i)
        if (NOTIFICATIONS.matches(f)) return "show notifications"
        if (RECENTS.matches(f)) return "show recent apps"
        if (QUICK.matches(f)) return "open quick settings"
        if (HOME.matches(f)) return "go home"
        if (f == "την ωρα" || f == "ωρα") return "what time is it"
        if (f.startsWith("πωσ ")) return null // "δείξε μου πώς ..." is a guide request for the model
        // "δείξε μου τις φωτογραφίες" -> open photos
        val app = appName(s, i)
        return if (app in APPS.values) "open $app" else null
    }

    private fun searchFrame(s: Step): String? {
        var i = 1
        if (i < s.size && s.folded[i] in setOf("για", "το", "την", "τη", "τον", "τα")) i++
        if (i >= s.size) return null
        var end = s.size
        var site = ""
        // "... στο YouTube" / "... στο Google"
        if (end - i >= 3 && s.folded[end - 2] in INTO) {
            val last = s.folded[end - 1]
            val known = when (last) { "youtube", "γιουτιουμπ", "γιουτουμπ" -> "youtube"; "google", "γκουγκλ", "γουγλ" -> "google"; else -> "" }
            if (known.isNotEmpty()) { site = known; end -= 2 }
        }
        val q = s.text(i, end).lowercase()
        return if (site.isEmpty()) "search for $q" else "search for $q on $site"
    }

    private fun levelFrame(s: Step, up: Boolean?): String? {
        val ws = digits(s.folded.drop(if (up == null) 0 else 1)).filter { it !in ARTICLES && it != "λιγο" && it != "λιγακι" && it != "κι" && it != "αλλο" }
        if (ws.isEmpty()) return if (up == null) null else if (up) "volume up" else "volume down"
        val thing = ws[0]
        val number = ws.firstOrNull { it.all(Char::isDigit) }
        val brightness = thing.startsWith("φωτεινοτητ") || thing == "οθονη" || thing == "brightness"
        val volume = thing.startsWith("εντασ") || thing.startsWith("ηχο") || thing == "φωνη" || thing == "volume" || thing == "μουσικη"
        if (!brightness && !volume) return null
        val noun = if (brightness) "brightness" else "volume"
        return when {
            number != null -> "set $noun to $number percent"
            up == null -> null
            ws.any { it in setOf("τερμα", "στο μεγιστο", "μεγιστο", "φουλ") } -> if (up) "$noun max" else "$noun min"
            up -> "$noun up"
            else -> "$noun down"
        }
    }

    private fun callFrame(s: Step, from: Int): String? {
        var i = from
        while (i < s.size && (s.folded[i] in ARTICLES || s.folded[i] in setOf("στον", "στη", "στην", "στο", "σε", "τηλεφωνο", "τηλ"))) i++
        if (i >= s.size) return null
        val rest = digits(s.folded.subList(i, s.size))
        if (rest.all { it.all { c -> c.isDigit() || c == '+' } }) return "call ${rest.joinToString(" ")}"
        // A name: Greek names are said in the accusative ("τον Γιώργο"); the contact matcher accepts the stem.
        return "call ${s.text(i).lowercase()}"
    }

    private fun sendFrame(s: Step): String? {
        // "στείλε μήνυμα στον Γιώργο ..." always needs phone control: the frame only marks it as a "send" step.
        return "send ${s.text(1)}"
    }

    private fun setFrame(s: Step): String? {
        val ws = digits(s.folded.drop(1)).filter { it !in ARTICLES }
        if (ws.isEmpty()) return null
        val first = ws[0]
        return when {
            first.startsWith("χρονομετρ") || first.startsWith("αντιστροφη") || first == "timer" || first == "χρονοδιακοπτη" -> timerText(ws)
            first.startsWith("ξυπνητηρ") || first.startsWith("αφυπνιση") || first == "alarm" || first == "συναγερμο" -> alarmText(s, 1)
            first.startsWith("ενταση") || first.startsWith("φωτεινοτητ") -> levelFrame(Step(s.folded.drop(1), s.original.drop(1)), up = null)
            first == "μουσικη" || first == "τραγουδι" -> "play music"
            else -> playFrame(s)
        }
    }

    private fun timerText(ws: List<String>): String? {
        var seconds = 0
        var i = 0
        while (i < ws.size) {
            val n = ws[i].toIntOrNull()
            val unit = ws.getOrNull(i + 1).orEmpty()
            when {
                ws[i] == "μιση" && unit.startsWith("ωρα") -> { seconds += 1800; i += 2; continue }
                ws[i] == "τεταρτο" -> { seconds += 900; i++; continue }
                n != null && unit.startsWith("λεπτ") -> seconds += n * 60
                n != null && unit.startsWith("δευτερολεπτ") -> seconds += n
                n != null && unit.startsWith("ωρ") -> seconds += n * 3600
                n != null && unit == "και" && ws.getOrNull(i + 2) == "μιση" -> seconds += n * 3600 + 1800
            }
            i++
        }
        if (seconds <= 0) return null
        return if (seconds % 60 == 0) "set a timer for ${seconds / 60} minutes" else "set a timer for $seconds seconds"
    }

    /** "στις 7 το πρωί", "στις 7:30 μ.μ." -> "set an alarm for 7:30 am". */
    private fun alarmText(s: Step, from: Int): String? {
        val ws = digits(s.folded.drop(from))
        val idx = ws.indexOfFirst { it.matches(Regex("""\d{1,2}(?::\d{2})?""")) }
        if (idx < 0) return null
        var time = ws[idx]
        val next = ws.getOrNull(idx + 1)
        // "στις 7 και μισή", "στις 7 και τέταρτο", "στις 7 και 20"
        if (next == "και" && !time.contains(':')) {
            when (val m = ws.getOrNull(idx + 2)) {
                "μιση" -> time += ":30"
                "τεταρτο" -> time += ":15"
                else -> m?.toIntOrNull()?.takeIf { it in 1..59 }?.let { time += ":%02d".format(it) }
            }
        }
        val rest = ws.drop(idx + 1).joinToString(" ")
        val suffix = when {
            Regex("""(?<!\p{L})(?:πμ|π μ|πρωι|ξημερωμα)""").containsMatchIn(rest) -> " am"
            Regex("""(?<!\p{L})(?:μμ|μ μ|απογευμα|μεσημερι)""").containsMatchIn(rest) -> " pm"
            else -> ""
        }
        val night = Regex("""(?<!\p{L})(?:βραδυ|νυχτα)""").containsMatchIn(rest)
        return "set an alarm for $time$suffix" + if (night && suffix.isEmpty()) " night" else ""
    }

    private fun playFrame(s: Step): String? {
        var i = 1
        if (i < s.size && s.folded[i] in ARTICLES) i++
        if (i >= s.size) return null
        val f = s.f(i)
        if (f == "μουσικη" || f == "λιγη μουσικη" || f == "τραγουδι") return "play music"
        // "παίξε X στο YouTube"
        if (s.size - i >= 3 && s.folded[s.size - 2] in INTO && s.folded.last() in setOf("youtube", "γιουτιουμπ", "γιουτουμπ")) {
            return "play ${s.text(i, s.size - 2).lowercase()} on youtube"
        }
        return null // other "play X" requests go to phone control
    }

    private fun tapFrame(s: Step): String? {
        val start = if (s.folded[0] == "κανε") 2 else 1
        var i = start
        while (i < s.size && (s.folded[i] in ARTICLES || s.folded[i] in setOf("στο", "στη", "στην", "πανω", "κουμπι"))) i++
        if (i >= s.size) return null
        return "tap ${s.text(i).lowercase()}"
    }

    // ---- Routing helpers ----

    private val QUESTION_OPENERS = setOf(
        "τι", "ποιοσ", "ποια", "ποιο", "ποιοι", "ποιεσ", "γιατι", "πωσ", "ποτε", "που", "ποσο", "ποση", "ποσοι", "ποσεσ", "ποσα",
        "ειναι", "εισαι", "μπορεισ", "θα", "εχεισ", "ξερεισ", "εξηγησε", "πεσ", "περιεγραψε", "μεταφρασε", "υπολογισε",
        "συνοψισε", "γραψε μου", "γεια", "καλημερα", "καλησπερα", "καληνυχτα", "ευχαριστω", "ευχαριστουμε", "τι κανεισ",
    )
    private val PHONE_WORDS = setOf(
        "οθονη", "οθονησ", "ειδοποιηση", "ειδοποιησεισ", "μηνυμα", "μηνυματα", "εφαρμογη", "εφαρμογεσ", "ρυθμισεισ", "ρυθμιση",
        "κληση", "κλησεισ", "επαφη", "επαφεσ", "email", "mail", "μειλ", "φωτογραφια", "φωτογραφιεσ", "καμερα", "ξυπνητηρι",
        "υπενθυμιση", "ημερολογιο", "ανοιξε", "παιξε", "στειλε", "βιντεο", "τραγουδι", "τραγουδια", "μουσικη", "ενταση",
        "φωτεινοτητα", "φακο", "φακοσ", "μπαταρια", "καιροσ", "καιρο", "ειδησεισ", "τιμη", "κινητο", "τηλεφωνο", "κατεβασε",
        "εγκαταστησε", "πατα", "γραψε", "αρχεια", "αποθηκευση", "wifi", "bluetooth", "viber", "whatsapp", "instagram",
        "youtube", "facebook", "messenger", "spotify", "gmail", "maps", "χαρτησ", "χαρτη", "κινηση", "δρομολογιο",
    )

    /** For Greek text: true when it is a question or small talk that needs nothing done on the phone. */
    fun isConversation(text: String): Boolean {
        val ws = words(text).dropWhile { it in GREETINGS || isWakeWord(it) }
        if (ws.isEmpty()) return false
        if (ws.any { w -> w in PHONE_WORDS || PHONE_WORDS.any { p -> p.length >= 5 && w.startsWith(p.dropLast(1)) } }) return false
        return ws.first() in QUESTION_OPENERS || ws.take(2).joinToString(" ") in QUESTION_OPENERS
    }

    /** Words after which a Greek sentence is not finished ("άνοιξε το YouTube και"). */
    val CONTINUES = setOf("και", "κι", "μετα", "επειτα", "για", "με", "σε", "στο", "στη", "στην", "στον", "το", "τη", "την", "τον", "ο", "η", "οι", "του", "τησ", "που", "οτι", "να")

    /** Greek words that mean "be quiet" when said over Jarvis. */
    val STOP_WORDS = setOf("σταματα", "σταματησε", "στοπ", "αρκετα", "φτανει", "σωπα", "ακυρο", "περιμενε")

    // ---- Memory ----

    private val REMEMBER = Regex("""^(?:σε παρακαλω |παρακαλω )?(?:θυμησου|να θυμασαι|κρατα στο μυαλο σου|σημειωσε|μην ξεχασεισ)(?: οτι| πωσ)?[,:]?\s+(.+)$""")
    // "Σβήσε"/"διέγραψε" alone would also catch "σβήσε τον φακό" or "διέγραψε το μήνυμα": they count only with a memory noun.
    private val FORGET = Regex("""^(?:σε παρακαλω |παρακαλω )?(?:ξεχασε(?: την| τη| το| τα)?(?: αναμνηση| αναμνησεισ| σημειωση| σημειωσεισ)?|(?:διεγραψε|σβησε)(?: την| τη| τισ| τα)? (?:αναμνηση|αναμνησεισ|σημειωση|σημειωσεισ))(?: για| οτι| πωσ| σχετικα με)?\s+(.+)$""")
    private val LIST = Regex("""^(?:τι θυμασαι(?: για μενα)?|τι ξερεισ για μενα|δειξε μου (?:τισ )?(?:αναμνησεισ|σημειωσεισ)(?: σου| μου)?|ποιεσ (?:ειναι οι )?αναμνησεισ σου|τι εχεισ σημειωσει)$""")
    private val TEACH_APP = Regex("""^(?:οταν|αν) (?:λεω|πω|σου λεω|σου πω)\s+(.+?),?\s+(?:να )?(?:ανοιγεισ|ανοιξε|ανοιγε|να ανοιγει)\s+(?:το |την |τη |τον )?(.+?)(?: εφαρμογη)?$""")
    private val TEACH_PHRASE = Regex("""^(?:οταν|αν) (?:λεω|πω)\s+(.+?),?\s+(?:εννοω|θελω να πω)\s+(.+)$""")
    private val STYLE = Regex("""(?<!\p{L})(?:συντομ|συνοπτικ|αναλυτικ|συντομεσ απαντησεισ|ελληνικα|αγγλικα|απλα|επισημ|ανεπισημ)""")
    private val STYLE_CUE = Regex("""(?<!\p{L})(?:προτιμω|θελω|μου αρεσ|απαντα|απαντησεισ|μιλα|μιλασ)""")

    /** "Θυμήσου ότι ...", "ξέχασε ...", "τι θυμάσαι;", "όταν λέω Χ άνοιξε Υ". Matched on folded text, captured from the original. */
    fun memoryIntent(raw: String): MemoryIntent? {
        if (!hasGreek(raw)) return null
        val trimmed = stripLead(raw.trim()).trimEnd('.', '!', ';', '?', ' ')
        if (trimmed.isEmpty()) return null
        val f = fold(trimmed)
        fun orig(range: IntRange) = trimmed.substring(range.first, range.last + 1).trim().trim('"', '«', '»', '\'', ',', '.')
        TEACH_PHRASE.matchEntire(f)?.let { m ->
            val phrase = orig(m.groups[1]!!.range).lowercase(); val meaning = orig(m.groups[2]!!.range).lowercase()
            if (phrase.split(' ').size <= 4 && meaning.split(' ').size <= 6) return MemoryIntent.TeachPhrase(phrase, meaning)
        }
        TEACH_APP.matchEntire(f)?.let { m ->
            val phrase = orig(m.groups[1]!!.range).lowercase()
            val targetRaw = orig(m.groups[2]!!.range)
            val target = APPS[fold(targetRaw)] ?: targetRaw.lowercase()
            if (phrase.split(' ').size <= 4 && target.split(' ').size <= 4) return MemoryIntent.TeachApp(phrase, target)
        }
        if (LIST.matches(f)) return MemoryIntent.ListAll
        FORGET.matchEntire(f)?.let { m ->
            val what = orig(m.groups[1]!!.range)
            return if (what.length < 3 || fold(what) in setOf("το", "αυτο", "ολα", "τα παντα", "οτιδηποτε")) null else MemoryIntent.Forget(what)
        }
        REMEMBER.matchEntire(f)?.let { m ->
            val text = orig(m.groups[1]!!.range).replace(Regex("\\s+"), " ")
            if (text.length < 3) return null
            val ft = fold(text)
            return MemoryIntent.Remember(text.take(200), STYLE.containsMatchIn(ft) && STYLE_CUE.containsMatchIn(ft))
        }
        return null
    }

    // ---- Task control ("ακύρωσε", "στο παρασκήνιο", "τι κάνεις") ----

    /** The English sentence [TaskControl] understands, or null if [raw] is not about the running task. */
    fun taskControlForm(raw: String): String? {
        if (!hasGreek(raw)) return null
        val parts = splitSteps(raw)
        val first = stepOf(parts.first())
        if (first.size == 0) return null
        val head = cancel(first)?.let { "cancel" }
            ?: if (BACKGROUND.matches(first.f(0))) "put it in the background" else null
                ?: if (STATUS.matches(first.f(0))) return "what are you doing" else null
                    ?: return null
        val then = parts.drop(1).joinToString(" και ").trim()
        return if (then.isEmpty()) head else "$head, then $then"
    }

    /** "speak greek", "greek mode" (English) also switch to Greek. */
    fun englishAsksForGreek(t: String): Boolean =
        Regex("""^(?:(?:speak|listen|talk|understand|reply)(?: to me)?(?: in)? greek|greek(?: mode)?(?: please)?|switch to greek)$""").matches(t)
}
