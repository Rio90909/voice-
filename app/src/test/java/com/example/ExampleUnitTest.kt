package com.example

import com.example.security.ActionRisk
import com.example.security.SafetyLevel
import com.example.security.SafetyRunner
import com.example.voice.EnglishGrammarFixer
import com.example.voice.LevelAction
import com.example.voice.MediaAction
import com.example.voice.OfflineKeyboardDictionary
import com.example.voice.OfflineTone
import com.example.voice.OfflineToneShifter
import com.example.voice.RingerTarget
import com.example.voice.ScrollDirection
import com.example.voice.SentenceMode
import com.example.voice.VoiceCommand
import com.example.voice.VoiceCommandCatalog
import com.example.voice.VoiceCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun commandParser_parsesUrduAndVoiceAccessCommands() {
        assertEquals(VoiceCommand.Scroll(ScrollDirection.DOWN), VoiceCommandParser.parse("neeche jao"))
        assertEquals(VoiceCommand.Scroll(ScrollDirection.UP), VoiceCommandParser.parse("upar jao"))
        assertEquals(VoiceCommand.GoForward, VoiceCommandParser.parse("aage jao"))
        assertEquals(VoiceCommand.GoBack, VoiceCommandParser.parse("peeche jao"))
        assertEquals(VoiceCommand.CloseCurrent, VoiceCommandParser.parse("band kar do"))
        assertEquals(VoiceCommand.LockPhone, VoiceCommandParser.parse("phone ko lock kar do"))

        assertEquals(VoiceCommand.ShowNumbers, VoiceCommandParser.parse("show numbers"))
        assertEquals(VoiceCommand.ShowGrid, VoiceCommandParser.parse("show grid"))
        assertEquals(VoiceCommand.TapNumber(7), VoiceCommandParser.parse("7"))
        assertEquals(VoiceCommand.Scroll(ScrollDirection.DOWN), VoiceCommandParser.parse("go down"))
        assertEquals(VoiceCommand.Scroll(ScrollDirection.UP), VoiceCommandParser.parse("go up"))
        assertEquals(VoiceCommand.GoToChapter(3), VoiceCommandParser.parse("go to chapter 3"))
        assertEquals(VoiceCommand.RunDoctor, VoiceCommandParser.parse("doctor"))
        assertEquals(VoiceCommand.ConfirmAnswer(true), VoiceCommandParser.parse("yes"))
        assertEquals(VoiceCommand.ConfirmAnswer(false), VoiceCommandParser.parse("no"))
    }

    @Test
    fun commandParser_parsesCoreVoiceCommandsAndScheduledWhatsApp() {
        assertEquals(VoiceCommand.OpenApp("messages"), VoiceCommandParser.parse("open Messages"))
        assertEquals(VoiceCommand.TapTarget("messages"), VoiceCommandParser.parse("tap Messages"))
        assertEquals(VoiceCommand.Brightness(LevelAction.UP), VoiceCommandParser.parse("turn brightness up"))
        assertEquals(VoiceCommand.Volume(LevelAction.DOWN), VoiceCommandParser.parse("volume down"))
        assertEquals(VoiceCommand.ReadScreen(bookOnly = true), VoiceCommandParser.parse("read the book"))
        assertEquals(VoiceCommand.SearchChrome("weather today"), VoiceCommandParser.parse("search Chrome for weather today"))
        assertEquals(VoiceCommand.SearchFacebook("local news"), VoiceCommandParser.parse("search Facebook for local news"))

        val sched = VoiceCommandParser.parse("schedule whatsapp to Ali in 15 minutes saying im arriving soon")
        assertTrue(sched is VoiceCommand.ScheduleWhatsApp)
        val schedCmd = sched as VoiceCommand.ScheduleWhatsApp
        assertEquals("Ali", schedCmd.recipient)
        assertEquals(15, schedCmd.delayMinutes)
        assertEquals("I'm arriving soon.", schedCmd.message)
    }

    @Test
    fun safetyRunner_enforcesHardlineBankingPasswordsOtpAndMoneyGate() {
        val bankBlock = SafetyRunner.evaluateCommand("tap pay", "com.hbl.mobilebanking", SafetyLevel.LOW)
        assertFalse(bankBlock.allowed)
        assertEquals(ActionRisk.HARDLINE_BLOCKED, bankBlock.risk)

        val pwBlock = SafetyRunner.evaluateCommand("type my password", "com.android.chrome", SafetyLevel.LOW)
        assertFalse(pwBlock.allowed)
        assertEquals(ActionRisk.HARDLINE_BLOCKED, pwBlock.risk)

        val redacted = SafetyRunner.redactSensitiveForSpeech("Your OTP code is 482910 for login")
        assertFalse(redacted.contains("482910"))
        assertTrue(redacted.contains("[private code hidden]"))

        SafetyRunner.disarmMoneyGate()
        val moneyPaused = SafetyRunner.evaluateCommand("send money to Ali", "com.example", SafetyLevel.MEDIUM)
        assertFalse(moneyPaused.allowed)
        assertTrue(moneyPaused.requiresConfirmation)
        assertEquals(ActionRisk.MONEY_GATE, moneyPaused.risk)

        SafetyRunner.armMoneyGateFromYes()
        assertTrue(SafetyRunner.isMoneyGateCurrentlyArmed())
        // Any normal action disarms the money gate
        SafetyRunner.evaluateCommand("go down", "com.example", SafetyLevel.MEDIUM)
        assertFalse(SafetyRunner.isMoneyGateCurrentlyArmed())
    }

    @Test
    fun offlineToneShifterAndIncognitoDictionary_workOnDevice() {
        val pro = OfflineToneShifter.shift("hey thanks can you check asap", OfflineTone.PROFESSIONAL)
        assertTrue(pro.contains("Hello"))
        assertTrue(pro.contains("Thank you"))
        assertTrue(pro.contains("Could you please"))

        OfflineKeyboardDictionary.learnWord("xylophonetestword", incognitoMode = true)
        val suggestions = OfflineKeyboardDictionary.suggest("xylophonetest", "")
        assertTrue(suggestions.none { it.word == "xylophonetestword" })
    }

    @Test
    fun commandParser_parsesVoiceAccessGridEverythingAndMultilingualUrdu() {
        // Zoomable grid, spoken Urdu/English numbers, and long press
        assertEquals(VoiceCommand.ShowGrid, VoiceCommandParser.parse("grid dikhao"))
        assertEquals(VoiceCommand.ZoomGrid(5), VoiceCommandParser.parse("zoom 5"))
        assertEquals(VoiceCommand.ZoomGrid(5), VoiceCommandParser.parse("zoom paanch"))
        assertEquals(VoiceCommand.ResetGrid, VoiceCommandParser.parse("reset grid"))
        assertEquals(VoiceCommand.TapNumber(3), VoiceCommandParser.parse("teen"))
        assertEquals(VoiceCommand.LongPressNumber(4), VoiceCommandParser.parse("long press 4"))
        assertEquals(VoiceCommand.LongPressTarget("chrome"), VoiceCommandParser.parse("hold Chrome"))

        // Global Voice Access actions
        assertEquals(VoiceCommand.GoHome, VoiceCommandParser.parse("go home"))
        assertEquals(VoiceCommand.GoHome, VoiceCommandParser.parse("ghar jao"))
        assertEquals(VoiceCommand.OpenRecents, VoiceCommandParser.parse("recent apps"))
        assertEquals(VoiceCommand.OpenNotifications, VoiceCommandParser.parse("open notifications"))
        assertEquals(VoiceCommand.OpenQuickSettings, VoiceCommandParser.parse("quick settings"))
        assertEquals(VoiceCommand.TakeScreenshot, VoiceCommandParser.parse("take screenshot"))
        assertEquals(VoiceCommand.TakeScreenshot, VoiceCommandParser.parse("screenshot lo"))
        assertEquals(VoiceCommand.SwipeHorizontal(left = true), VoiceCommandParser.parse("swipe left"))
        assertEquals(VoiceCommand.SwipeHorizontal(left = false), VoiceCommandParser.parse("dayen"))

        // Increase/decrease everything + Urdu brightness/volume/open app
        assertEquals(VoiceCommand.AdjustEverything(increase = true, maxOrMin = false), VoiceCommandParser.parse("increase everything"))
        assertEquals(VoiceCommand.AdjustEverything(increase = true, maxOrMin = true), VoiceCommandParser.parse("max everything"))
        assertEquals(VoiceCommand.AdjustEverything(increase = false, maxOrMin = false), VoiceCommandParser.parse("decrease everything"))
        assertEquals(VoiceCommand.AdjustEverything(increase = true, maxOrMin = false), VoiceCommandParser.parse("sab barhao"))
        assertEquals(VoiceCommand.AdjustEverything(increase = false, maxOrMin = false), VoiceCommandParser.parse("sab kam karo"))
        assertEquals(VoiceCommand.Brightness(LevelAction.UP), VoiceCommandParser.parse("roshni barhao"))
        assertEquals(VoiceCommand.Brightness(LevelAction.DOWN), VoiceCommandParser.parse("roshni kam karo"))
        assertEquals(VoiceCommand.Volume(LevelAction.UP), VoiceCommandParser.parse("awaz barhao"))
        assertEquals(VoiceCommand.Volume(LevelAction.DOWN), VoiceCommandParser.parse("awaz kam karo"))
        assertEquals(VoiceCommand.OpenApp("youtube"), VoiceCommandParser.parse("YouTube kholo"))
        assertEquals(VoiceCommand.OpenApp("chrome"), VoiceCommandParser.parse("Chrome open karo"))

        // Language switching by voice
        assertEquals(VoiceCommand.SetSpeechLanguage("ur-PK", "اردو Urdu"), VoiceCommandParser.parse("switch to Urdu"))
        assertEquals(VoiceCommand.SetSpeechLanguage("auto", "Any (Auto)"), VoiceCommandParser.parse("any language"))
    }

    @Test
    fun offlineGrammarSentenceModesAndDeepPhoneControls_workReliably() {
        // Offline filler removal, shorthand repair, tense agreement, and question detection
        val natural = EnglishGrammarFixer.fix("um can u pls check if he didnt went", sentenceMode = SentenceMode.NATURAL)
        assertEquals("Can you please check if he didn't go?", natural.fixed)

        // Offline Professional & Short Sentence Modes (zero API required)
        val pro = EnglishGrammarFixer.fix("hey thx can you send it asap", sentenceMode = SentenceMode.PROFESSIONAL)
        assertTrue(pro.fixed.contains("Hello"))
        assertTrue(pro.fixed.contains("Thank you"))
        assertTrue(pro.fixed.contains("at your earliest convenience"))

        val shortClean = EnglishGrammarFixer.fix("i just wanted to say that basically im ready", sentenceMode = SentenceMode.SHORT_DIRECT)
        assertFalse(shortClean.fixed.lowercase().contains("basically"))
        assertTrue(shortClean.fixed.contains("I'm ready"))

        // Deep phone controls (EN + Urdu)
        assertEquals(VoiceCommand.SetFlashlight(true), VoiceCommandParser.parse("flashlight on"))
        assertEquals(VoiceCommand.SetFlashlight(false), VoiceCommandParser.parse("torch band karo"))
        assertEquals(VoiceCommand.MediaControl(MediaAction.PLAY_PAUSE), VoiceCommandParser.parse("pause music"))
        assertEquals(VoiceCommand.MediaControl(MediaAction.NEXT), VoiceCommandParser.parse("agla gana"))
        assertEquals(VoiceCommand.MediaControl(MediaAction.PREVIOUS), VoiceCommandParser.parse("previous song"))
        assertEquals(VoiceCommand.SetRingerMode(RingerTarget.VIBRATE), VoiceCommandParser.parse("vibrate mode"))
        assertEquals(VoiceCommand.SetRingerMode(RingerTarget.SILENT), VoiceCommandParser.parse("silent mode"))
        assertEquals(VoiceCommand.TextEditAction("select_all"), VoiceCommandParser.parse("select all"))
        assertEquals(VoiceCommand.TextEditAction("copy"), VoiceCommandParser.parse("copy text"))
        assertEquals(VoiceCommand.TextEditAction("paste"), VoiceCommandParser.parse("paste"))
    }

    @Test
    fun systemSettingsClosePowerAndCommandCatalog_workReliably() {
        assertEquals(VoiceCommand.OpenSystemSetting("main", "Settings"), VoiceCommandParser.parse("open settings"))
        assertEquals(VoiceCommand.OpenSystemSetting("main", "Settings"), VoiceCommandParser.parse("settings kholo"))
        assertEquals(VoiceCommand.OpenSystemSetting("wifi", "Wi-Fi Settings"), VoiceCommandParser.parse("open wifi"))
        assertEquals(VoiceCommand.OpenSystemSetting("bluetooth", "Bluetooth Settings"), VoiceCommandParser.parse("open bluetooth"))
        assertEquals(VoiceCommand.OpenSystemSetting("battery", "Battery Settings"), VoiceCommandParser.parse("open battery"))
        assertEquals(VoiceCommand.OpenSystemSetting("display", "Display Settings"), VoiceCommandParser.parse("open display"))
        assertEquals(VoiceCommand.OpenSystemSetting("sound", "Sound Settings"), VoiceCommandParser.parse("open sound"))
        assertEquals(VoiceCommand.OpenSystemSetting("apps", "App Settings"), VoiceCommandParser.parse("open apps"))

        assertEquals(VoiceCommand.CloseCurrent, VoiceCommandParser.parse("close"))
        assertEquals(VoiceCommand.CloseAllApps, VoiceCommandParser.parse("close all"))
        assertEquals(VoiceCommand.CloseAllApps, VoiceCommandParser.parse("close everything"))
        assertEquals(VoiceCommand.CloseAllApps, VoiceCommandParser.parse("sab band kar do"))
        assertEquals(VoiceCommand.OpenPowerMenu, VoiceCommandParser.parse("power menu"))

        assertEquals(8, VoiceCommandCatalog.categories.size)
        assertTrue(VoiceCommandCatalog.totalCommandCount >= 60)
    }
}
