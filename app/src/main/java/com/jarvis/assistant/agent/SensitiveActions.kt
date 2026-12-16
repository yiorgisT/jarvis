package com.jarvis.assistant.agent

import com.jarvis.assistant.router.GreekCommands

/** Known navigation labels and explicit spoken affirmations for app-generated confirmation prompts. */
object SensitiveActions {
    const val MANUAL = "Please review and complete that action on your phone."
    private val navigationLabels = setOf("search", "back", "home", "menu", "close", "next page", "previous page",
        "खोजें", "वापस", "मेन्यू")

    fun canNavigate(label: String, editable: Boolean): Boolean =
        (editable && !needsConfirmation(label)) || label.trim().lowercase() in navigationLabels ||
            GreekCommands.words(label).joinToString(" ") in GreekCommands.NAVIGATION_LABELS

    private val SENSITIVE = Regex(
        """^\s*(send|call|dial|post|tweet|publish|share|reply|pay|transfer|place order|buy now|confirm payment|delete|submit)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val affirmative = setOf("yes", "yeah", "yep", "yup", "sure", "ok", "okay", "confirm", "confirmed",
        "go ahead", "yes go ahead", "yeah go ahead", "do it", "send it", "ok send it", "haan", "han", "ha",
        "theek hai", "thik hai", "kar do", "bhej do", "हाँ", "हां", "ठीक है", "कर दो", "भेज दो", "हां कर दो")

    /** True for a search box (by its id, hint or label), where Enter only searches. */
    fun isSearchField(node: android.view.accessibility.AccessibilityNodeInfo): Boolean {
        val hint = if (android.os.Build.VERSION.SDK_INT >= 26) node.hintText?.toString().orEmpty() else ""
        val words = listOf(node.viewIdResourceName.orEmpty(), hint, node.contentDescription?.toString().orEmpty())
        return words.any { looksLikeSearch(it) }
    }

    /** "search_edit_text", "Search YouTube", "खोजें": the field searches. */
    fun looksLikeSearch(text: String): Boolean = SEARCH.containsMatchIn(text)
    private val SEARCH = Regex("""search|query|find|खोज|αναζήτ|αναζητ|Αναζήτ|ΑΝΑΖΗΤ""", RegexOption.IGNORE_CASE)

    /** True if tapping a control with this label sends, places or deletes something. */
    fun needsConfirmation(label: String): Boolean =
        label.isNotBlank() && (SENSITIVE.containsMatchIn(label) || GreekCommands.isSensitiveLabel(label)) // fork: Greek phone UIs

    /** True only for a clear yes. Anything unclear, or containing a no, counts as "not confirmed". */
    fun isYes(answer: String?): Boolean {
        if (answer != null && GreekCommands.hasGreek(answer)) return GreekCommands.isYes(answer) // fork: "ναι", "προχώρα"
        return answer?.trim()?.trimEnd('.', '!', '?')?.lowercase()?.replace(Regex("\\s+"), " ") in affirmative
    }
}
