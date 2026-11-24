package com.littyl.listenfor

internal data class RoomPrompt(
    val number: Int,
    val kind: String,
    val text: String,
    val seconds: Int,
    val count: Int = 0,
    val pace: String = "normal",
    val force: String = "normal",
    val presses: Int = 0,
)

internal val roomScript =
    listOf(
        RoomPrompt(1, "walk", "Leave the phone here. Walk to the front door now.", 25),
        RoomPrompt(2, "silence", "Stand still and stay quiet.", 15),
        RoomPrompt(3, "knock", "Knock like a visitor would.", 10),
        RoomPrompt(4, "knock", "Knock two times.", 8, 2),
        RoomPrompt(5, "knock", "Knock five times, quickly.", 8, 5, "fast"),
        RoomPrompt(6, "knock", "Knock softly, three times.", 8, 3, "normal", "soft"),
        RoomPrompt(7, "knock", "Knock three times, slowly, about one second apart.", 10, 3, "slow"),
        RoomPrompt(
            8,
            "knock",
            "Knock with your fist or palm, any way you like.",
            8,
            0,
            "normal",
            "any",
        ),
        RoomPrompt(9, "bell", "Ring the doorbell once.", 12, 0, "normal", "normal", 1),
        RoomPrompt(10, "bell", "Ring the doorbell twice.", 14, 0, "normal", "normal", 2),
        RoomPrompt(11, "confuser_far", "Walk around near the door for a few seconds.", 10),
        RoomPrompt(12, "confuser_far", "Open and close the door gently.", 10),
        RoomPrompt(13, "return", "Walk back to the phone now.", 60),
        RoomPrompt(14, "confuser_near", "Tap the table next to the phone twice.", 8),
        RoomPrompt(15, "confuser_near", "Put something down on the table, like a cup.", 8),
        RoomPrompt(16, "silence", "Sit still for 20 seconds.", 20),
    )

internal fun roomScript(knock: Boolean, bell: Boolean) =
    roomScript.filter { (it.kind != "knock" || knock) && (it.kind != "bell" || bell) }

internal fun RoomPrompt.responseSeconds(speaker: Boolean) =
    seconds + if (speaker && kind != "return") 4 else 0
