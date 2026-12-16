package com.jarvis.assistant.router

import com.jarvis.assistant.agent.SensitiveActions
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.contacts.ContactEntry
import com.jarvis.assistant.contacts.ContactMatcher
import com.jarvis.assistant.contacts.PhoneNumber
import com.jarvis.assistant.persona.ReplyLanguage
import com.jarvis.assistant.tasks.TaskControl
import com.jarvis.assistant.voice.VoiceInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Fork: Greek commands, as Google's el-GR recognizer and Whisper write them, reach the same actions as English. */
class GreekCommandsTest {
    private fun p(s: String) = FastCommandRouter.parse(s)

    // ---- The seven commands the Greek mode must handle ----

    @Test fun requiredCommands() {
        assertEquals(FastCommand.OpenApp("instagram"), p("Άνοιξε το Instagram."))
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("Τι ώρα είναι;"))
        // Android does not let apps switch Bluetooth: the router asks for the toggle and the executor opens its page.
        assertEquals(FastCommand.OpenSettings("bluetooth", toggleRequested = true), p("Άνοιξε το Bluetooth."))
        assertEquals(FastCommand.Brightness(BrightnessChange.DOWN), p("Χαμήλωσε τη φωτεινότητα."))
        assertEquals(FastCommand.Press("notifications"), p("Δείξε μου τις ειδοποιήσεις μου."))
        assertTrue(VoiceInput.isStopCommand("Σταμάτα."))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("Σταμάτα."))
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("Ακύρωσε την ενέργεια."))
    }

    @Test fun capitalsAccentsAndFinalSigmaDoNotMatter() {
        assertEquals(FastCommand.OpenApp("instagram"), p("ΑΝΟΙΞΕ ΤΟ INSTAGRAM"))
        assertEquals(FastCommand.OpenApp("instagram"), p("ανοιξε το instagram"))
        assertEquals(FastCommand.OpenApp("settings"), p("Άνοιξε τις ρυθμίσεις"))
        assertEquals(FastCommand.Press("notifications"), p("δειξε μου τις ειδοποιησεις"))
    }

    // Transcripts Whisper actually produced from synthetic Greek speech (scripts/greek-asr): spelled as they sound.
    @Test fun whisperSpellingsStillWork() {
        assertEquals(FastCommand.OpenApp("instagram"), p("Ανήξε το Instagram."))
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("Τι όρα είναι;"))
        assertEquals(FastCommand.Brightness(BrightnessChange.DOWN), p("Χαμήλωσε τη φωτινότητα"))
        assertTrue(VoiceInput.isStopCommand("στραμάτα"))
        assertTrue(GreekCommands.sound("φωτεινοτητα") == GreekCommands.sound("φωτινοτιτα"))
        assertTrue(GreekCommands.sound("ωρα") == GreekCommands.sound("ορα"))
        assertFalse(GreekCommands.sound("ουρα") == GreekCommands.sound("ιρα")) // ου is u, not i
    }

    @Test fun greekAppNamesAndWakeWord() {
        assertEquals(FastCommand.OpenApp("instagram"), p("άνοιξε το ινσταγκραμ"))
        assertEquals(FastCommand.OpenApp("viber"), p("Άνοιξε το Viber"))
        assertEquals(FastCommand.OpenApp("instagram"), p("Γεια σου Τζάρβις άνοιξε το Instagram"))
        assertEquals(FastCommand.OpenApp("instagram"), p("Τζάρβις, άνοιξε το Instagram"))
        assertTrue(GreekCommands.isWakeWord("Τζάρβις"))
        assertEquals("άνοιξε το Instagram", GreekCommands.stripLead("Ναι; Τζάρβις, άνοιξε το Instagram"))
        // Whisper base on "Hey Jarvis" said into the real microphone loop (GreekServiceRealEngineTest).
        assertEquals("Ανοίξε το YouTube!", GreekCommands.stripLead("Παίδι αρβάς! Ανοίξε το YouTube!"))
        assertEquals("άνοιξε τα μηνύματα", GreekCommands.stripLead("Ζάρβις άνοιξε τα μηνύματα"))
        assertEquals("άνοιξε το σέρβις", GreekCommands.stripLead("άνοιξε το σέρβις"))
        assertEquals(FastCommand.OpenApp("youtube"), p("Ανοίκσε το YouTube"))
    }

    @Test fun phoneControls() {
        assertEquals(FastCommand.OpenSettings("wifi", toggleRequested = true), p("Κλείσε το wifi"))
        assertEquals(FastCommand.Flashlight(true), p("Άνοιξε τον φακό"))
        assertEquals(FastCommand.Flashlight(false), p("Σβήσε τον φακό"))
        assertEquals(FastCommand.SetAlarm(7, 0), p("Βάλε ξυπνητήρι για τις 7 το πρωί"))
        assertEquals(FastCommand.SetTimer(300), p("Βάλε χρονόμετρο για πέντε λεπτά"))
        assertEquals(FastCommand.Volume(VolumeChange.UP), p("Δυνάμωσε την ένταση"))
        assertEquals(FastCommand.Press("back"), p("Πήγαινε πίσω"))
        assertEquals(FastCommand.Screenshot, p("Τράβηξε στιγμιότυπο οθόνης"))
        // The router decomposes accents (NFD); the contact matcher compares names composed and without accents.
        val call = p("Πάρε τηλέφωνο τη Μαρία") as FastCommand.CallContact
        assertEquals("μαρία", java.text.Normalizer.normalize(call.name, java.text.Normalizer.Form.NFC))
        assertEquals(FastCommand.Ask(QueryKind.BATTERY), p("Τι μπαταρία έχω;"))
        assertEquals(FastCommand.Brightness(BrightnessChange.SET, 50), p("Φωτεινότητα στο 50 τοις εκατό"))
        assertEquals(FastCommand.SetLanguage("el"), p("Μίλα ελληνικά"))
        assertEquals(FastCommand.SetLanguage("el"), p("speak in Greek"))
    }

    @Test fun mixedGreekEnglishKeepsThePayload() {
        // Two steps: the first is rewritten, the search words stay as said.
        assertEquals("open youtube and search for μουσική", GreekCommands.toCanonical("Άνοιξε το YouTube και ψάξε για μουσική"))
        // "και" inside a search is not a new step.
        assertEquals("search for tom και jerry", GreekCommands.toCanonical("ψάξε για Tom και Jerry"))
        // English stays English.
        assertEquals("open YouTube", GreekCommands.toCanonical("open YouTube"))
    }

    @Test fun unknownGreekGoesToTheModelUnchanged() {
        val q = "Ποια είναι η πρωτεύουσα της Αυστραλίας;"
        assertEquals(q, GreekCommands.toCanonical(q))
        assertNull(p(q))
        assertTrue(TaskRouting.isConversation(q))
        assertFalse(TaskRouting.isConversation("Στείλε μήνυμα στη Μαρία στο WhatsApp"))
    }

    @Test fun taskControls() {
        assertEquals(TaskControl.Cancel(null), TaskControl.parse("άκυρο"))
        assertEquals(TaskControl.Status, TaskControl.parse("Τι κάνεις τώρα;"))
        assertTrue(TaskControl.parse("Συνέχισε στο παρασκήνιο") is TaskControl.Background)
        assertNull(TaskControl.parse("Άνοιξε το Instagram"))
    }

    @Test fun stopAndBargeInWords() {
        for (s in listOf("Σταμάτα", "στοπ", "Άκυρο", "Άσ' το", "Φτάνει", "σταμάτα τώρα")) assertTrue(s, VoiceInput.isStopCommand(s))
        for (s in listOf("Σταμάτα τη μουσική", "Άνοιξε το Instagram", "Τι ώρα είναι")) assertFalse(s, VoiceInput.isStopCommand(s))
        assertTrue(VoiceInput.isStopCommand("stop")) // English still works in Greek mode
    }

    @Test fun confirmations() {
        for (s in listOf("Ναι", "ναι, στείλ' το", "Εντάξει", "Προχώρα", "yes")) assertTrue(s, SensitiveActions.isYes(s))
        for (s in listOf("Όχι", "όχι ακόμα", "Μην το στείλεις", "Ναι, όχι, σταμάτα", "ίσως")) assertFalse(s, SensitiveActions.isYes(s))
    }

    @Test fun sensitiveGreekButtonsNeedConfirmation() {
        for (s in listOf("Αποστολή", "Κλήση", "Πληρωμή", "Διαγραφή", "Δημοσίευση", "Κοινοποίηση", "Υποβολή")) {
            assertTrue(s, SensitiveActions.needsConfirmation(s) || GreekCommands.isSensitiveLabel(s))
        }
        for (s in listOf("Αναζήτηση", "Πίσω", "Ρυθμίσεις", "Προφίλ")) assertFalse(s, GreekCommands.isSensitiveLabel(s))
    }

    @Test fun memory() {
        assertEquals(MemoryIntent.Remember("η Μαρία είναι η αδερφή μου", false), MemoryIntentParser.parse("Θυμήσου ότι η Μαρία είναι η αδερφή μου"))
        assertEquals(MemoryIntent.ListAll, MemoryIntentParser.parse("Τι θυμάσαι για μένα;"))
        assertTrue(MemoryIntentParser.parse("Ξέχασε τη σημείωση για το πάρκινγκ") is MemoryIntent.Forget)
        // Deleting things on the phone is not a memory request.
        assertNull(MemoryIntentParser.parse("Σβήσε τον φακό"))
        assertNull(MemoryIntentParser.parse("Διέγραψε το μήνυμα"))
    }

    @Test fun greekNumbers() {
        assertEquals(listOf("25", "λεπτα"), GreekCommands.digits(listOf("εικοσι", "πεντε", "λεπτα")))
        assertEquals(FastCommand.SetTimer(25 * 60), p("Βάλε χρονόμετρο για είκοσι πέντε λεπτά"))
    }

    @Test fun whisperHallucinationsAreDropped() {
        assertTrue(GreekCommands.isHallucination("Υπότιτλοι AUTHORWAVE"))
        assertTrue(GreekCommands.isHallucination("Ευχαριστώ για την παρακολούθηση!"))
        assertTrue(GreekCommands.isHallucination("και και και και και και και"))
        assertFalse(GreekCommands.isHallucination("Άνοιξε το Instagram"))
    }

    @Test fun greekReplyLanguage() {
        assertEquals("el-GR", ReplyLanguage.recognizerTag("el"))
        assertEquals("el-GR", ReplyLanguage.speechTag("Η ώρα είναι 10:30."))
        assertEquals("en-US", ReplyLanguage.speechTag("It's 10:30.", Locale.US))
        assertTrue(ReplyLanguage.instruction("el").contains("Modern Greek"))
        // English and Hindi modes are unchanged.
        assertEquals("hi-IN", ReplyLanguage.recognizerTag("hi"))
        assertTrue(ReplyLanguage.instruction("en").startsWith("Always answer in English"))
    }

    @Test fun greekAppAndContactNames() {
        val apps = listOf(AppEntry("Instagram", "com.instagram.android"), AppEntry("Viber", "com.viber.voip"), AppEntry("Ρυθμίσεις", "com.android.settings"))
        assertEquals("com.instagram.android", AppMatcher.match("ινσταγκραμ", apps).app?.packageName)
        assertEquals(FastCommand.OpenApp("viber"), p("Άνοιξε το βάιμπερ"))
        assertEquals("com.android.settings", AppMatcher.match("ρυθμίσεις", apps).app?.packageName)
        // What the router hands over: decomposed accents.
        assertEquals("com.android.settings", AppMatcher.match(java.text.Normalizer.normalize("Ρυθμίσεις", java.text.Normalizer.Form.NFD), apps).app?.packageName)
        val maria = ContactEntry(1, "Μαρία Παπαδοπούλου", listOf(PhoneNumber("6900000000", "mobile")))
        val nikos = ContactEntry(2, "Νίκος", listOf(PhoneNumber("6900000001", "mobile")))
        assertEquals(listOf(maria), ContactMatcher.find("μαρια", listOf(maria, nikos)).matches)
        assertEquals(nikos, ContactMatcher.pick("τον δεύτερο", listOf(maria, nikos)))
    }

    @Test fun englishIsUnchanged() {
        assertEquals(FastCommand.OpenApp("instagram"), p("open Instagram"))
        assertEquals(FastCommand.Ask(QueryKind.TIME), p("what time is it"))
        assertEquals(FastCommand.SetMode(AiMode.OFFLINE), p("offline mode"))
        assertEquals(FastCommand.Brightness(BrightnessChange.DOWN), p("lower the brightness"))
        assertEquals(FastCommand.Brightness(BrightnessChange.SET, 30), p("set brightness to 30 percent"))
    }

    @Test fun brightnessSteps() {
        assertEquals(50, BrightnessCommand.percentOf(BrightnessCommand.next(200, BrightnessChange.SET, 50)))
        assertTrue(BrightnessCommand.next(128, BrightnessChange.DOWN, null) < 128)
        assertTrue(BrightnessCommand.next(128, BrightnessChange.UP, null) > 128)
        assertTrue(BrightnessCommand.next(1, BrightnessChange.DOWN, null) >= 1)
        assertEquals(255, BrightnessCommand.next(250, BrightnessChange.UP, null))
    }
}
