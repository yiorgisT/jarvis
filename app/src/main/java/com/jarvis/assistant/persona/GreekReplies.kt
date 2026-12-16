package com.jarvis.assistant.persona

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Greek versions of what Jarvis says by itself (instant commands, task control, prompts). Fork addition.
 *
 * Model answers are already in Greek (see [ReplyLanguage.instruction]); the sentences built into the app are English.
 * Rather than edit every upstream file that builds one, the spoken sentence is translated here just before it is
 * spoken when the speech language is Greek. A sentence with no Greek version stays English and is then spoken with
 * the English voice, so nothing is ever read out with the wrong accent. Pure logic, unit-tested.
 */
object GreekReplies {
    private val EXACT: Map<String, String> = mapOf(
        "Yes?" to "Ναι;",
        com.jarvis.assistant.service.JarvisService.GOOGLE_GREEK_FAILED to
            "Η αναγνώριση ομιλίας του Android δεν αναγνωρίζει ελληνικά σε αυτό το κινητό. Κατέβασε την ελληνική αναγνώριση ομιλίας (Whisper) από τις Ρυθμίσεις.",
        "Unlock Jarvis, or install offline Greek recognition (Whisper) in Settings." to
            "Ξεκλείδωσε το κινητό ή κατέβασε την ελληνική αναγνώριση ομιλίας (Whisper) από τις Ρυθμίσεις.",
        "Sorry, I didn't catch that." to "Συγγνώμη, δεν σε άκουσα καλά.",
        "Okay" to "Εντάξει.",
        "Okay." to "Εντάξει.",
        "Cancelled." to "Ακυρώθηκε.",
        "There's nothing running." to "Δεν εκτελείται τίποτα.",
        "Nothing is running." to "Δεν εκτελείται τίποτα.",
        "Nothing is running right now." to "Δεν εκτελείται τίποτα αυτή τη στιγμή.",
        "That was already finished." to "Αυτό είχε ήδη τελειώσει.",
        "I stopped the rest, but part of it was already done and I can't undo that." to
            "Σταμάτησα τα υπόλοιπα, αλλά ένα μέρος είχε ήδη γίνει και δεν μπορώ να το αναιρέσω.",
        "Part of the earlier task was already done, and I can't undo that." to
            "Ένα μέρος της προηγούμενης εργασίας είχε ήδη γίνει και δεν μπορώ να το αναιρέσω.",
        "Okay, I'll keep working on it in the background." to "Εντάξει, θα συνεχίσω στο παρασκήνιο.",
        "That task is using the screen, so it can't run in the background. Say cancel to stop it." to
            "Αυτή η εργασία χρησιμοποιεί την οθόνη, οπότε δεν μπορεί να τρέξει στο παρασκήνιο. Πες «ακύρωσε» για να τη σταματήσεις.",
        "Please unlock your phone to continue." to "Ξεκλείδωσε το κινητό για να συνεχίσω.",
        "I'm still finishing the previous task. Please try again in a moment." to
            "Ολοκληρώνω ακόμα την προηγούμενη εργασία. Δοκίμασε ξανά σε λίγο.",
        "Something went wrong." to "Κάτι πήγε στραβά.",
        "Sorry, that didn't work." to "Συγγνώμη, δεν πέτυχε.",
        "Android didn't allow that." to "Το Android δεν το επέτρεψε.",
        "Task stopped." to "Η εργασία σταμάτησε.",
        "No AI model is set up yet." to "Δεν έχει ρυθμιστεί ακόμα κανένα μοντέλο τεχνητής νοημοσύνης.",
        // acknowledgements (Persona.ACKNOWLEDGEMENTS)
        "One moment." to "Μια στιγμή.",
        "Let me check." to "Για να δω.",
        "Working on it." to "Το δουλεύω.",
        "Give me a second." to "Ένα δευτερόλεπτο.",
        // instant commands
        "Muted." to "Σίγαση.",
        "Flashlight on." to "Ο φακός άναψε.",
        "Flashlight off." to "Ο φακός έσβησε.",
        "This phone has no flashlight I can use." to "Αυτό το κινητό δεν έχει φακό που μπορώ να χρησιμοποιήσω.",
        "Nothing is playing right now." to "Δεν παίζει τίποτα αυτή τη στιγμή.",
        "Paused." to "Σε παύση.",
        "Playing." to "Παίζει.",
        "Next track." to "Επόμενο κομμάτι.",
        "Previous track." to "Προηγούμενο κομμάτι.",
        "I sent pause, but music is still playing." to "Έστειλα παύση, αλλά η μουσική παίζει ακόμα.",
        "I sent play, but nothing started. Open your music app first." to
            "Έστειλα αναπαραγωγή, αλλά δεν ξεκίνησε τίποτα. Άνοιξε πρώτα την εφαρμογή μουσικής.",
        "Opening the camera." to "Ανοίγω την κάμερα.",
        "I couldn't open settings." to "Δεν μπόρεσα να ανοίξω τις ρυθμίσεις.",
        "Web search requires an online mode." to "Η αναζήτηση στο διαδίκτυο χρειάζεται λειτουργία με σύνδεση.",
        "YouTube search requires an online mode." to "Η αναζήτηση στο YouTube χρειάζεται λειτουργία με σύνδεση.",
        "I couldn't start the search." to "Δεν μπόρεσα να ξεκινήσω την αναζήτηση.",
        "Please turn on phone control in the Jarvis app first." to "Ενεργοποίησε πρώτα τον έλεγχο του κινητού στην εφαρμογή Jarvis.",
        "Okay, I won't open it." to "Εντάξει, δεν θα το ανοίξω.",
        "Okay, I won't call." to "Εντάξει, δεν θα καλέσω.",
        "I'm not sure which one you meant, so I haven't called anyone." to "Δεν είμαι σίγουρος ποιον εννοείς, οπότε δεν κάλεσα κανέναν.",
        "The dialer is open with that number. Tap call to place it." to "Άνοιξα την κλήση με αυτόν τον αριθμό. Πάτησε κλήση.",
        "I couldn't open the dialer." to "Δεν μπόρεσα να ανοίξω την εφαρμογή κλήσεων.",
        "I couldn't find a clock app to set the alarm." to "Δεν βρήκα εφαρμογή ρολογιού για το ξυπνητήρι.",
        "I couldn't find a clock app to start the timer." to "Δεν βρήκα εφαρμογή ρολογιού για το χρονόμετρο.",
        "I couldn't do that." to "Δεν μπόρεσα να το κάνω.",
        // memory
        "My memory isn't available right now." to "Η μνήμη μου δεν είναι διαθέσιμη αυτή τη στιγμή.",
        "Okay, I'll remember that." to "Εντάξει, θα το θυμάμαι.",
        "Okay, I'll keep that in mind." to "Εντάξει, θα το έχω υπόψη μου.",
        "I couldn't save that." to "Δεν μπόρεσα να το αποθηκεύσω.",
        "I don't have anything saved about that." to "Δεν έχω αποθηκεύσει τίποτα γι' αυτό.",
        "I haven't saved anything yet." to "Δεν έχω αποθηκεύσει τίποτα ακόμα.",
        // modes and language
        "Automatic mode. I'll pick the local or cloud model for each request." to
            "Αυτόματη λειτουργία. Θα διαλέγω το τοπικό ή το διαδικτυακό μοντέλο για κάθε αίτημα.",
        "Online mode. I'll prefer your cloud models." to "Λειτουργία με σύνδεση. Θα προτιμώ τα διαδικτυακά μοντέλα.",
        "Offline mode. Only the local model will answer." to "Λειτουργία χωρίς σύνδεση. Θα απαντά μόνο το τοπικό μοντέλο.",
        "Okay. English with offline recognition." to "Εντάξει. Αγγλικά, με αναγνώριση ομιλίας στο κινητό.",
    )

    private class Rule(val pattern: Regex, val build: (MatchResult) -> String)
    private fun rule(p: String, build: (MatchResult) -> String) = Rule(Regex(p), build)

    private val RULES = listOf(
        rule("""^Opened (.+)\.$""") { "Άνοιξα το ${it.groupValues[1]}." },
        rule("""^Opening (.+) settings\.$""") { "Ανοίγω τις ρυθμίσεις ${page(it.groupValues[1])}." },
        rule("""^Android doesn't let apps switch (.+) directly, so I opened its settings\.$""") {
            "Το Android δεν επιτρέπει στις εφαρμογές να αλλάζουν απευθείας ${page(it.groupValues[1])}, οπότε άνοιξα τις ρυθμίσεις."
        },
        rule("""^Volume is (\d+) percent\.$""") { "Η ένταση είναι στο ${it.groupValues[1]} τοις εκατό." },
        rule("""^Brightness is (\d+) percent\.$""") { "Η φωτεινότητα είναι στο ${it.groupValues[1]} τοις εκατό." },
        rule("""^Battery is at (\d+) percent( and charging)?\.$""") {
            "Η μπαταρία είναι στο ${it.groupValues[1]} τοις εκατό" + (if (it.groupValues[2].isNotEmpty()) " και φορτίζει." else ".")
        },
        rule("""^Searching (Google|YouTube) for (.+)\.$""") { "Ψάχνω στο ${it.groupValues[1]} για ${it.groupValues[2]}." },
        rule("""^I couldn't turn the flashlight (on|off)\.$""") { if (it.groupValues[1] == "on") "Δεν μπόρεσα να ανάψω τον φακό." else "Δεν μπόρεσα να σβήσω τον φακό." },
        rule("""^I couldn't open (.+)\.$""") { "Δεν μπόρεσα να ανοίξω το ${it.groupValues[1]}." },
        rule("""^I asked Android to open (.+), but I couldn't confirm it came to the front\.$""") {
            "Ζήτησα από το Android να ανοίξει το ${it.groupValues[1]}, αλλά δεν μπόρεσα να επιβεβαιώσω ότι εμφανίστηκε."
        },
        rule("""^(.+) isn't installed on this phone\.$""") { "Το ${it.groupValues[1]} δεν είναι εγκατεστημένο σε αυτό το κινητό." },
        rule("""^Which one: (.+)\? Please say the full name\.$""") { "Ποιο από τα ${or(it.groupValues[1])}; Πες το πλήρες όνομα." },
        rule("""^Which one: (.+)\?$""") { "Ποιον από τους ${or(it.groupValues[1])};" },
        rule("""^Did you mean (.+)\?$""") { "Εννοείς το ${it.groupValues[1]};" },
        rule("""^Call (.+) at (.+)\?$""") { "Να καλέσω ${contactType(it.groupValues[1])} στο ${it.groupValues[2]};" },
        rule("""^Calling (.+)\.$""") { "Καλώ ${it.groupValues[1]}." },
        rule("""^I couldn't find anyone called (.+) in your contacts\.$""") { "Δεν βρήκα κανέναν με το όνομα ${it.groupValues[1]} στις επαφές σου." },
        rule("""^(.+) has no phone number saved\.$""") { "Η επαφή ${it.groupValues[1]} δεν έχει αποθηκευμένο αριθμό." },
        rule("""^I need permission to read your contacts before I can call (.+)\. I've opened the permission screen\.$""") {
            "Χρειάζομαι άδεια για τις επαφές σου για να καλέσω ${it.groupValues[1]}. Άνοιξα τη σελίδα αδειών."
        },
        rule("""^I've asked Android to call (.+)\. I can't confirm that it connected\.$""") { "Ζήτησα από το Android να καλέσει ${it.groupValues[1]}. Δεν μπορώ να επιβεβαιώσω ότι συνδέθηκε." },
        rule("""^I asked Android to call (.+), but the call didn't start\.$""") { "Ζήτησα από το Android να καλέσει ${it.groupValues[1]}, αλλά η κλήση δεν ξεκίνησε." },
        rule("""^I opened the dialer with (.+)'s number\. Tap call to place it\.$""") { "Άνοιξα την κλήση με τον αριθμό της επαφής ${it.groupValues[1]}. Πάτησε κλήση." },
        rule("""^I've asked your clock app to set an alarm for (\d{1,2}):(\d{2}) (AM|PM)\.$""") {
            val h = it.groupValues[1].toInt() % 12 + if (it.groupValues[3] == "PM") 12 else 0
            "Ζήτησα από το ρολόι ξυπνητήρι για τις %d:%s.".format(h, it.groupValues[2])
        },
        rule("""^I've asked your clock app to start a (\d+) (hour|minute|second) timer\.$""") {
            val n = it.groupValues[1].toInt()
            val unit = when (it.groupValues[2]) {
                "hour" -> if (n == 1) "ώρας" else "ωρών"
                "minute" -> if (n == 1) "λεπτού" else "λεπτών"
                else -> if (n == 1) "δευτερολέπτου" else "δευτερολέπτων"
            }
            "Ζήτησα από το ρολόι χρονόμετρο $n $unit."
        },
        rule("""^Playing (.+)\.$""") { "Παίζει: ${it.groupValues[1]}." },
        rule("""^Okay, I forgot (\d+) things?\.$""") { "Εντάξει, ξέχασα ${it.groupValues[1]} ${if (it.groupValues[1] == "1") "πράγμα" else "πράγματα"}." },
        rule("""^I remember (\d+) things?\. The latest: (.+)\. Open Memories in Jarvis to see or change them\.$""") {
            "Θυμάμαι ${it.groupValues[1]}. Τα πιο πρόσφατα: ${it.groupValues[2]}. Άνοιξε τις Αναμνήσεις στο Jarvis για να τα δεις ή να τα αλλάξεις."
        },
        rule("""^Got it\. When you say "(.+)", I'll open (.+)\.$""") { "Εντάξει. Όταν λες «${it.groupValues[1]}», θα ανοίγω το ${it.groupValues[2]}." },
        rule("""^Got it\. When I hear "(.+)", I'll understand "(.+)"\.$""") { "Εντάξει. Όταν ακούω «${it.groupValues[1]}», θα καταλαβαίνω «${it.groupValues[2]}»." },
        rule("""^I already understand "(.+)" as (.+)\.$""") { "Ήδη καταλαβαίνω το «${it.groupValues[1]}» ως ${it.groupValues[2]}." },
        rule("""^I couldn't find an app called (.+), so I didn't save that\.$""") { "Δεν βρήκα εφαρμογή με το όνομα ${it.groupValues[1]}, οπότε δεν το αποθήκευσα." },
        rule("""^I'll remember that "(.+)" means (.+)\.$""") { "Θα θυμάμαι ότι το «${it.groupValues[1]}» σημαίνει ${it.groupValues[2]}." },
        rule("""^I'm working on "(.+)" (now|in the background)\.$""") {
            "Δουλεύω το «${it.groupValues[1]}»" + if (it.groupValues[2] == "now") " τώρα." else " στο παρασκήνιο."
        },
        rule("""^Finished: (.+)$""") { "Τελείωσε: ${localize(it.groupValues[1])}" },
        rule("""^Good (morning|afternoon|evening|night), sir\.$""") { greeting(it.groupValues[1]) + "." },
        rule("""^Hello sir, good (morning|afternoon|evening|night)\. What's the task for today\?$""") {
            greeting(it.groupValues[1]) + ". Τι θα κάνουμε σήμερα;"
        },
    )

    private fun greeting(part: String) = when (part) {
        "morning" -> "Καλημέρα"
        "afternoon" -> "Καλό απόγευμα"
        "evening" -> "Καλησπέρα"
        else -> "Καληνύχτα"
    }

    private fun or(list: String) = list.replace(" or ", " ή ").replace(" and ", " και ")

    private fun contactType(s: String) = s.replace(", mobile", ", κινητό").replace(", home", ", σπίτι").replace(", work", ", εργασία")

    private val PAGES = mapOf(
        "Wifi" to "Wi-Fi", "Bluetooth" to "Bluetooth", "Battery" to "μπαταρίας", "Display" to "οθόνης", "Sound" to "ήχου",
        "Location" to "τοποθεσίας", "Airplane" to "λειτουργίας πτήσης", "Hotspot" to "σημείου πρόσβασης", "Data" to "δεδομένων",
        "Apps" to "εφαρμογών", "Storage" to "αποθήκευσης", "Accessibility" to "προσβασιμότητας", "Developer" to "προγραμματιστή",
        "Date" to "ημερομηνίας", "Language" to "γλώσσας", "Notification" to "ειδοποιήσεων",
    )

    private fun page(name: String) = PAGES[name] ?: name

    /**
     * The Greek version of [text] (one or more English sentences built into Jarvis), or [text] itself when it is already
     * Greek or has no Greek version. [now] gives the time for "It's 3:45 PM" and "Today is Monday".
     */
    fun localize(text: String, now: () -> Date = { Date() }): String {
        val t = text.trim()
        if (t.isEmpty() || com.jarvis.assistant.router.GreekCommands.hasGreek(t) && !t.contains("Finished:")) return text
        EXACT[t]?.let { return it }
        if (t.startsWith("It's ") && t.endsWith(".") && t.length <= 16 && t.any(Char::isDigit)) {
            return "Η ώρα είναι ${SimpleDateFormat("H:mm", GREEK).format(now())}."
        }
        if (t.startsWith("Today is ")) return "Σήμερα είναι ${SimpleDateFormat("EEEE d MMMM", GREEK).format(now())}."
        for (r in RULES) r.pattern.matchEntire(t)?.let { return r.build(it) }
        // Several sentences (a greeting before the answer): translate each one that has a Greek version.
        val sentences = SENTENCE.split(t).filter { it.isNotBlank() }
        if (sentences.size > 1) {
            val parts = sentences.map { s -> localize(s.trim(), now) }
            if (parts.zip(sentences).any { (a, b) -> a != b.trim() }) return parts.joinToString(" ")
        }
        return text
    }

    private val SENTENCE = Regex("""(?<=[.!?])\s+(?=[A-Z"])""")
    private val GREEK: Locale = Locale.forLanguageTag("el-GR")
}
