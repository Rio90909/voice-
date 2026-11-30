package com.example

import com.example.voice.EnglishGrammarFixer
import com.example.voice.LevelAction
import com.example.voice.ScrollDirection
import com.example.voice.VoiceCommand
import com.example.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePilotCoreUnitTest {

    @Test
    fun grammarFixer_repairsContractionsCapitalizationAndPunctuation() {
        val result = EnglishGrammarFixer.fix("im gonna go to a apple store he dont know")
        assertEquals("I'm going to go to an apple store he doesn't know.", result.fixed)
        assertTrue(result.appliedFixes.isNotEmpty())
    }

    @Test
    fun grammarFixer_detectsQuestionsAndSpokenPunctuation() {
        val q = EnglishGrammarFixer.fix("can you call me on monday")
        assertEquals("Can you call me on Monday?", q.fixed)

        val p = EnglishGrammarFixer.fix("hello comma i should of called period")
        assertEquals("Hello, I should have called.", p.fixed)
    }

    @Test
    fun commandParser_parsesCoreVoiceCommands() {
        assertEquals(VoiceCommand.OpenApp("messages"), VoiceCommandParser.parse("open Messages"))
        assertEquals(VoiceCommand.TapTarget("messages"), VoiceCommandParser.parse("tap Messages"))
        assertEquals(VoiceCommand.Scroll(ScrollDirection.DOWN), VoiceCommandParser.parse("scroll down"))
        assertEquals(VoiceCommand.Brightness(LevelAction.UP), VoiceCommandParser.parse("turn brightness up"))
        assertEquals(VoiceCommand.Volume(LevelAction.DOWN), VoiceCommandParser.parse("volume down"))
        assertEquals(VoiceCommand.ReadScreen(bookOnly = true), VoiceCommandParser.parse("read the book"))
        assertEquals(VoiceCommand.ReadScreen(bookOnly = false), VoiceCommandParser.parse("read screen"))
        assertEquals(VoiceCommand.StopReading, VoiceCommandParser.parse("stop reading"))
        assertEquals(VoiceCommand.SearchChrome("weather today"), VoiceCommandParser.parse("search Chrome for weather today"))
        assertEquals(VoiceCommand.SearchFacebook("local news"), VoiceCommandParser.parse("search Facebook for local news"))

        val wa = VoiceCommandParser.parse("send a WhatsApp message to John saying im on my way")
        assertTrue(wa is VoiceCommand.SendWhatsApp)
        val waCmd = wa as VoiceCommand.SendWhatsApp
        assertEquals("John", waCmd.recipient)
        assertEquals("I'm on my way.", waCmd.message)

        val rem = VoiceCommandParser.parse("set reminder take medicine at 8 pm")
        assertTrue(rem is VoiceCommand.SetReminder)
        val remCmd = rem as VoiceCommand.SetReminder
        assertEquals("Take medicine", remCmd.title)
        assertEquals(20, remCmd.hour24)
        assertEquals(0, remCmd.minute)
    }
}
