package io.github.leonardroepcke.maps

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.leonardroepcke.maps.ui.settled
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFieldTest {
    @Test
    fun keepsTheCursorWhileTyping() {
        val typed = TextFieldValue("reichenau", TextRange(3))
        assertEquals(typed, settled(typed, "reichenau"))
    }

    @Test
    fun takesAQueryFromOutside() {
        assertEquals(TextFieldValue("Minster", TextRange(7)), settled(TextFieldValue("old"), "Minster"))
    }
}
