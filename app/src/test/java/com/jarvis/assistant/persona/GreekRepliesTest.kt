package com.jarvis.assistant.persona

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** Fork: Jarvis's own built-in sentences are spoken in Greek in Greek mode. */
class GreekRepliesTest {
    private val tenPast9 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 16, 9, 10, 0) }.time
    private fun g(s: String) = GreekReplies.localize(s) { tenPast9 }

    @Test fun fixedSentences() {
        assertEquals("Ναι;", g("Yes?"))
        assertEquals("Ακυρώθηκε.", g("Cancelled."))
        assertEquals("Δεν εκτελείται τίποτα.", g("There's nothing running."))
    }

    @Test fun sentencesWithValues() {
        assertEquals("Άνοιξα το Instagram.", g("Opened Instagram."))
        assertEquals("Η φωτεινότητα είναι στο 40 τοις εκατό.", g("Brightness is 40 percent."))
        assertEquals("Η μπαταρία είναι στο 80 τοις εκατό και φορτίζει.", g("Battery is at 80 percent and charging."))
        assertEquals("Η ώρα είναι 9:10.", g("It's 9:10 AM."))
    }

    @Test fun greekAndUnknownTextIsLeftAlone() {
        assertEquals("Η Αθήνα είναι η πρωτεύουσα.", g("Η Αθήνα είναι η πρωτεύουσα."))
        assertEquals("The capital is Canberra.", g("The capital is Canberra."))
    }
}
