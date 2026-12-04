package com.jondude.esp32projectmaker.teach

import com.jondude.esp32projectmaker.agent.CodeLanguage
import com.jondude.esp32projectmaker.data.FletcherProject

/**
 * Shipped teach-mode lesson: a guided tour of the Fletcher Advanced Build project (body bench), ending with a
 * live run of the "presence-watch" code. Read-only: nothing is placed or wired; steps advance on Next.
 */
object MeetFletcher {

    const val BOARD_ID = "esp32s3-devkitc-1"

    val lesson: Lesson = Lesson(
        id = "meet-fletcher",
        title = "Meet Fletcher",
        summary = "Tour the Fletcher robot arm's body bench — driver, servos, power rule and sensors — then run its presence-watch code and drive it from the World tab.",
        requiredBoardId = BOARD_ID,
        requiredProjectId = FletcherProject.ID,
        steps = listOf(
            LessonStep.Say(
                id = "welcome",
                title = "Welcome to Fletcher",
                text = "Fletcher is a 5-axis sensor arm built from two boards: an ESP32-S3 body that moves the arm and reads its sensors, and a XIAO ESP32-S3 Sense 'eye' with a camera. First, open the Fletcher project from the project list and make sure the Body tab is selected — this tour happens on the body bench."
            ),
            LessonStep.HighlightPart(
                id = "pca",
                title = "The servo driver",
                partId = "pca9685",
                text = "This PCA9685 is the arm's muscle controller. One I2C chip (two wires, GPIO8 and GPIO9) runs all five servos, so the board needs no PWM pin per joint."
            ),
            LessonStep.HighlightPart(
                id = "big-servos",
                title = "The three big servos",
                partId = "servo-mg996r",
                text = "The base, shoulder and elbow use big MG996R metal-gear servos — they carry the whole arm. The highlight shows the first of the three (the lesson always picks the first instance of a part); the others sit right below it. The two smaller MG90S servos drive wrist and roll."
            ),
            LessonStep.HighlightPart(
                id = "psu",
                title = "The servo power rule",
                partId = "psu-5v5a",
                text = "Servos eat from this 5 V 5 A supply through the PCA9685's V+ rail — never from the ESP32 board. A stalled MG996R pulls about 2.5 A, far more than the board can give. The ground is shared at the driver so signals have a common reference."
            ),
            LessonStep.HighlightPart(
                id = "presence",
                title = "Presence sensor",
                partId = "ld2410c",
                text = "The LD2410C mmWave radar lives in the base. It tells Fletcher whether a person is there and roughly how far, over a UART on GPIO17/18."
            ),
            LessonStep.HighlightPart(
                id = "tof",
                title = "Depth eyes",
                partId = "vl53l5cx",
                text = "The VL53L5CX in the head is an 8×8 grid of distances (time-of-flight). Fletcher uses the centre zones to know how close you are."
            ),
            LessonStep.HighlightPart(
                id = "gesture",
                title = "Gesture sensor",
                partId = "apds9960",
                text = "The APDS-9960 spots a hand swipe — left or right — so you can steer Fletcher's gaze without touching anything."
            ),
            LessonStep.HighlightPart(
                id = "mic",
                title = "The microphone",
                partId = "inmp441",
                text = "The INMP441 is the stage-2 voice microphone (I2S on GPIO14/15/16). It's wired already; the presence-watch code doesn't use it yet."
            ),
            LessonStep.Say(
                id = "eye-board",
                title = "The other board",
                text = "Later, switch to the Eye tab: the camera board is independent. It has its own USB-C power and talks to the body over Wi-Fi/MQTT — that's the WIRELESS link you can see in Checks."
            ),
            LessonStep.Run(
                id = "run-micropython",
                title = "Run the body code",
                instruction = "Press Run in the Code tab (MicroPython) to start Fletcher's presence-watch program.",
                language = CodeLanguage.MICROPYTHON
            ),
            LessonStep.Say(
                id = "drive",
                title = "Now drive him",
                text = "Open the World tab and switch Presence on — Fletcher wakes and lifts his head. Slide Distance under 60 cm and he looks at you while the eye ring turns warm. Set Gesture to left or right and he glances that way. Stop the code when you're done."
            ),
            LessonStep.Say(
                id = "wrap-up",
                title = "Sim first, then the real arm",
                text = "Everything you just saw is the same code the app can flash to the real arm (Phase 6 export). Sim first, then the solderless build from the work order."
            )
        )
    )
}
