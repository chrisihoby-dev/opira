package org.opira.mobile.components

/**
 * Tells the edits of a text field, which come back to it from the ViewModel, from a value the ViewModel set itself.
 *
 * Someone who types fast is one character ahead of the value that comes back. Written into the field, that older value
 * would erase the newest character, so the field takes only the values it did not send.
 */
internal class OwnEdits {
    private val onTheirWay = mutableListOf<String>()

    /** True while an edit has not come back yet: the value the field knows is then out of date. */
    val areOnTheirWay: Boolean get() = onTheirWay.isNotEmpty()

    fun send(text: String) {
        onTheirWay += text
    }

    /**
     * True when [value] is an edit of the field that comes back. The edits before it are forgotten with it: a state flow
     * skips the values it had no time to deliver.
     */
    fun takeBack(value: String): Boolean {
        val position = onTheirWay.lastIndexOf(value)
        // A value the field did not send replaces everything that was on its way.
        val answered = if (position < 0) onTheirWay.size else position + 1
        onTheirWay.subList(0, answered).clear()
        return position >= 0
    }
}
