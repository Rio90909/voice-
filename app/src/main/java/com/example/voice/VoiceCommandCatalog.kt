package com.example.voice

data class CommandCategory(
    val title: String,
    val subtitle: String,
    val commands: List<Pair<String, String>> // Pair(Spoken Command, What it does)
)

/**
 * Complete, categorized directory of every VoicePilot voice command (English, Urdu, and Voice Access)
 * displayed in the Control Hub so users can browse, search, or tap any command directly.
 */
object VoiceCommandCatalog {

    val categories: List<CommandCategory> = listOf(
        CommandCategory(
            title = "Tap Anything on Screen & Grid",
            subtitle = "Say any word written on screen, or use Voice Access Grid & Numbers",
            commands = listOf(
                "show grid" to "Overlay zoomable 1–9 screen grid",
                "zoom 5" to "Subdivide grid cell 5 for precision tapping",
                "reset grid" to "Zoom grid back out to full screen",
                "hide grid" to "Remove grid overlay",
                "show numbers" to "Put numbers on every button on screen",
                "hide numbers" to "Remove button numbers",
                "tap 3" to "Tap numbered button or grid square 3",
                "long press 3" to "Press and hold button or grid square 3",
                "open <any text on screen>" to "Opens an app or taps matching text on screen",
                "read screen" to "Read all visible text aloud",
                "stop reading" to "Stop speaking immediately",
                "what is on my screen" to "Briefly summarize visible screen buttons"
            )
        ),
        CommandCategory(
            title = "Open Any App & Phone Settings",
            subtitle = "Launch any installed app/game or jump straight to any Android setting",
            commands = listOf(
                "open YouTube" to "Open YouTube (works for any installed app)",
                "open Chrome" to "Open Chrome browser",
                "open WhatsApp" to "Open WhatsApp",
                "open Settings" to "Open Android Settings",
                "open Wi-Fi" to "Open Wi-Fi Settings",
                "open Bluetooth" to "Open Bluetooth Settings",
                "open Display" to "Open Display & Brightness Settings",
                "open Sound" to "Open Sound & Volume Settings",
                "open Battery" to "Open Battery Settings",
                "open Storage" to "Open Storage Settings",
                "open Apps" to "Open Installed Apps Settings",
                "open Location" to "Open GPS / Location Settings",
                "open Security" to "Open Security Settings",
                "open Airplane Mode" to "Open Airplane Mode Settings"
            )
        ),
        CommandCategory(
            title = "Close, Navigate & System Actions",
            subtitle = "Full phone control without touching the screen",
            commands = listOf(
                "close" to "Close current app and go Home",
                "close all" to "Open Recents / close apps",
                "go back" to "Press Android Back",
                "go home" to "Go to Android Home screen",
                "recent apps" to "Open app switcher",
                "open notifications" to "Pull down notification shade",
                "quick settings" to "Open Quick Settings panel",
                "take screenshot" to "Capture screen immediately",
                "power menu" to "Open Android power / restart menu",
                "lock phone" to "Lock phone screen immediately"
            )
        ),
        CommandCategory(
            title = "Scroll & Swipe",
            subtitle = "Move smoothly in any direction",
            commands = listOf(
                "scroll down" to "Scroll down current page or feed",
                "scroll up" to "Scroll up current page or feed",
                "go to top" to "Jump back to the top",
                "swipe left" to "Swipe left across screen",
                "swipe right" to "Swipe right across screen"
            )
        ),
        CommandCategory(
            title = "Brightness, Volume, Flashlight & Media",
            subtitle = "Control hardware, audio, and phone modes by voice",
            commands = listOf(
                "increase everything" to "Raise brightness, media, and ring volume",
                "decrease everything" to "Lower brightness, media, and ring volume",
                "max everything" to "Set brightness and volume to maximum",
                "brightness up" to "Increase screen brightness",
                "brightness down" to "Decrease screen brightness",
                "brightness 50%" to "Set brightness to exact percentage",
                "volume up" to "Raise media volume",
                "volume down" to "Lower media volume",
                "mute" to "Mute media volume",
                "flashlight on" to "Turn phone flashlight on",
                "flashlight off" to "Turn phone flashlight off",
                "play music" to "Play or pause active media",
                "next song" to "Skip to next track",
                "previous song" to "Go back to previous track",
                "vibrate mode" to "Switch ringer to Vibrate",
                "silent mode" to "Switch ringer to Silent",
                "normal mode" to "Switch ringer to Normal"
            )
        ),
        CommandCategory(
            title = "Urdu & Multilingual Commands",
            subtitle = "Speak naturally in Urdu, English, Hindi, Arabic, or Auto-detect",
            commands = listOf(
                "neeche jao" to "Scroll down",
                "upar jao" to "Scroll up",
                "aage jao" to "Go forward",
                "peeche jao" to "Go back",
                "ghar jao" to "Go to Home screen",
                "band kar do" to "Close current screen",
                "phone ko lock kar do" to "Lock the phone",
                "roshni barhao" to "Increase brightness",
                "roshni kam karo" to "Decrease brightness",
                "awaz barhao" to "Increase volume",
                "awaz kam karo" to "Decrease volume",
                "sab barhao" to "Increase brightness & volume together",
                "sab kam karo" to "Decrease brightness & volume together",
                "YouTube kholo" to "Open YouTube (or any app + kholo)",
                "grid dikhao" to "Show 1–9 screen grid",
                "screenshot lo" to "Take a screenshot",
                "torch jalao" to "Turn flashlight on",
                "torch band karo" to "Turn flashlight off",
                "agla gana" to "Next song",
                "switch to Urdu" to "Switch voice listening to Urdu",
                "any language" to "Auto-detect English, Urdu, and more"
            )
        ),
        CommandCategory(
            title = "WhatsApp, Search & Reminders",
            subtitle = "Hands-free messaging (with read-back confirmation), web search, and alarms",
            commands = listOf(
                "send WhatsApp to Ali saying On my way" to "Read back and confirm WhatsApp message",
                "schedule WhatsApp to Ali in 10 minutes saying Hello" to "Schedule WhatsApp message",
                "search Chrome for weather" to "Search the web in Chrome",
                "search Facebook for news" to "Search inside Facebook",
                "remind me to take medicine at 8 pm" to "Save reminder and open alarm"
            )
        ),
        CommandCategory(
            title = "Calls, Photos & Agent Tasks",
            subtitle = "Hands-free calls and photos, and jobs the AI does in the background",
            commands = listOf(
                "answer the call" to "Answer a ringing call by voice",
                "end the call" to "Hang up the active call",
                "take a photo" to "Open the camera, then say tap to take the photo",
                "open website chess.com" to "Open any website by name, hands-free",
                "type hello in the search box" to "Type into the focused box in Chrome or any app",
                "find me a watch on Facebook groups" to "Start an agent task — it reports back when done",
                "open AI chat" to "Open the AI chat section",
                "open translator" to "Open the Translator section"
            )
        ),
        CommandCategory(
            title = "English Voice Keyboard & Editing",
            subtitle = "100% offline grammar fix, Sentence Modes, and global editing",
            commands = listOf(
                "select all" to "Select all text in active input box",
                "copy" to "Copy selected text",
                "paste" to "Paste from clipboard",
                "delete last word" to "Remove last dictated word (in keyboard)",
                "delete last sentence" to "Remove last sentence (in keyboard)",
                "undo" to "Undo last grammar auto-fix (in keyboard)",
                "clear all" to "Clear text box (in keyboard)",
                "talk back off" to "Stay quiet while executing commands",
                "talk back on" to "Speak short confirmations aloud",
                "doctor" to "Run instant VoicePilot health check"
            )
        )
    )

    val totalCommandCount: Int
        get() = categories.sumOf { it.commands.size }
}
