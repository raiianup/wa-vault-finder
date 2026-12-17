package com.wavault.finder

import org.junit.Assert.*
import org.junit.Test

class CommandParserTest {

    @Test
    fun testEnglishDocCommand() {
        val input = "Open physics pdf from Rahul chat"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse English doc command", task)
        assertEquals("rahul", task?.contactName?.lowercase())
        assertEquals("physics", task?.keyword?.lowercase())
        assertEquals(TargetType.DOCS, task?.targetType)
    }

    @Test
    fun testEnglishLinkCommand() {
        val input = "Find aktu link in CS group"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse English link command", task)
        assertEquals("cs group", task?.contactName?.lowercase())
        assertEquals("aktu", task?.keyword?.lowercase())
        assertEquals(TargetType.LINKS, task?.targetType)
    }

    @Test
    fun testHinglishDocCommand() {
        val input = "Rahul ke chat se physics pdf open karo"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse Hinglish doc command", task)
        assertEquals("rahul", task?.contactName?.lowercase())
        assertEquals("physics", task?.keyword?.lowercase())
        assertEquals(TargetType.DOCS, task?.targetType)
    }

    @Test
    fun testHinglishLinkCommand() {
        val input = "CS group ki chat se aktu link kholo"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse Hinglish link command", task)
        assertEquals("cs group", task?.contactName?.lowercase())
        assertEquals("aktu", task?.keyword?.lowercase())
        assertEquals(TargetType.LINKS, task?.targetType)
    }

    @Test
    fun testMixedHinglishEnglish() {
        val input = "Open quantum unit 2 notes from Physics Group chat"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse mixed Hinglish/English command", task)
        assertEquals("physics group", task?.contactName?.lowercase())
        assertTrue("Should contain quantum unit", task?.keyword?.lowercase()?.contains("quantum unit") == true)
        assertEquals(TargetType.DOCS, task?.targetType)
    }

    @Test
    fun testDocKeywordsVariants() {
        val inputs = listOf(
            "open document from Rahul chat",
            "find file in Rahul chat",
            "show notes from Rahul chat",
            "kholo ppt from Rahul chat",
            "get xlsx from Rahul chat"
        )

        for (input in inputs) {
            val task = CommandParser.parse(input)
            assertNotNull("Should parse: $input", task)
            assertEquals(TargetType.DOCS, task?.targetType)
        }
    }

    @Test
    fun testLinkKeywordsVariants() {
        val inputs = listOf(
            "open link from Rahul chat",
            "find url in Rahul chat",
            "show website from Rahul chat",
            "kholo webpage in Rahul chat"
        )

        for (input in inputs) {
            val task = CommandParser.parse(input)
            assertNotNull("Should parse: $input", task)
            assertEquals(TargetType.LINKS, task?.targetType)
        }
    }

    @Test
    fun testInvalidInputEmpty() {
        val task = CommandParser.parse("")
        assertNull("Empty input should return null", task)
    }

    @Test
    fun testInvalidInputNoTrigger() {
        val input = "Rahul chat physics pdf"
        val task = CommandParser.parse(input)
        assertNull("Input without trigger should return null", task)
    }

    @Test
    fun testInvalidInputNoContact() {
        val input = "open physics pdf"
        val task = CommandParser.parse(input)
        assertNull("Input without contact should return null", task)
    }

    @Test
    fun testInvalidInputNoKeyword() {
        val input = "open from Rahul chat"
        val task = CommandParser.parse(input)
        assertNull("Input without keyword should return null", task)
    }

    @Test
    fun testParseWithFallback() {
        val task = CommandParser.parseWithFallback("Rahul", "quantum physics", TargetType.DOCS)

        assertEquals("rahul", task.contactName.lowercase())
        assertEquals("quantum physics", task.keyword.lowercase())
        assertEquals(TargetType.DOCS, task.targetType)
    }

    @Test
    fun testContactNameWithMultipleWords() {
        val input = "Open pdf from Computer Science Group chat"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse multi-word contact name", task)
        assertEquals("computer science group", task?.contactName?.lowercase())
    }

    @Test
    fun testKeywordWithMultipleWords() {
        val input = "Rahul ke chat se quantum mechanics unit 2 notes open karo"
        val task = CommandParser.parse(input)

        assertNotNull("Should parse multi-word keyword", task)
        assertTrue("Should contain all keyword words", task?.keyword?.lowercase()?.contains("quantum") == true)
        assertTrue("Should contain all keyword words", task?.keyword?.lowercase()?.contains("mechanics") == true)
        assertTrue("Should contain all keyword words", task?.keyword?.lowercase()?.contains("unit") == true)
    }

    @Test
    fun testCaseInsensitive() {
        val inputs = listOf(
            "OPEN PDF FROM RAHUL CHAT",
            "open pdf from rahul chat",
            "Open Pdf From Rahul Chat"
        )

        for (input in inputs) {
            val task = CommandParser.parse(input)
            assertNotNull("Should be case insensitive: $input", task)
            assertEquals("rahul", task?.contactName?.lowercase())
        }
    }

    @Test
    fun testHinglishVariants() {
        val inputs = listOf(
            "Rahul ki chat se pdf kholo",
            "Rahul ke group se document open karo",
            "Rahul se file dhundho",
            "Rahul ka chat mein notes khoj"
        )

        for (input in inputs) {
            val task = CommandParser.parse(input)
            assertNotNull("Should parse Hinglish variant: $input", task)
            assertEquals("rahul", task?.contactName?.lowercase())
            assertEquals(TargetType.DOCS, task?.targetType)
        }
    }
}