# Onboarding storyboard

First run, replayable from **Settings → Getting started**. One idea per screen, a segmented progress bar, and "Skip for now" wherever skipping is safe. Leaving the app resumes at the same step. Back (with a predictive preview) goes to the previous step.

| # | Screen | Headline | Body and controls | Skip / reminder |
|---|---|---|---|---|
| 0 | Welcome | Hear your door while you wear headphones. | "Your phone's own mic listens. Put it down where you watch." · "Your sound never changes. Music and films keep their full quality." · "Nothing leaves your phone. No account. No internet." → **Get started** | Skip setup (everything shows as reminders) |
| 1 | How it works | How it works | Animated: knock → phone beside the sofa → tick in the headphones. "Someone knocks or rings." · "Your phone hears it from where you sit." · "Your headphones tick. A sure knock pauses the film." → **Next** | — |
| 2 | Microphone | Let your phone listen. | "To hear a knock, the microphone has to be on while you watch." · "Heard only on this phone. The app has no internet access." · "You start and stop it. It never switches on by itself." → **Allow microphone** (Open settings after two refusals) | Skip → "Microphone is off" |
| 3 | Notifications | Know when someone's at the door. | "A notification shows what was heard, even over your film." · "Say when it's wrong." · "A quiet note while listening stays until you tap Stop." → **Allow notifications** | Skip → "Notifications are off" |
| 4 | Headphones | Wear your headphones. | "Ticks and chimes play wherever your film plays…" Live "Connected: *name*" or "No headphones yet. Connect them any time." · "The headphone mic stays off." → **Play a test tick**, **Next** | Never blocks |
| 5 | Your spot | Where do you watch? | "Leave the phone there while you listen. It learns your door from that spot." Sofa · Bed · Desk · Somewhere else → **Next** | Default Sofa |
| 6 | Teach your door | Teach it your door. | "Every door sounds different. Teaching yours gives far fewer misses." **Guided door check** (Best, about 5 min) · **Quick teach** (about 1 min) · **Use built-in knock for now** | → "It doesn't know your door yet" |
| 7 | Alert style | How should it tell you? | *Maybe a knock:* A quiet tick (Hear the tick). *Sure it's your door:* Pause and chime / Lower the volume and chime / Vibrate only (each plays a preview). *Hard to miss:* Strong alerts → **Next** | Defaults kept |
| 7b | Full screen (only with Strong, Android 14+) | Show it over the lock screen. | "Android asks for this separately. Without it, a strong alert is only a notification." Live status → **Open settings** | Skip → "Full-screen alerts are off" |
| 8 | Background | Keep listening, screen off. | "Phones close background apps to save battery. This stops yours closing Listen For mid-film." Numbered steps for the phone's maker (Samsung, Xiaomi, OnePlus, Oppo, Realme, Vivo, Huawei, Pixel, other). Status updates on return → **Open settings** | Skip → "Your phone may stop listening" |
| 9 | Try it | Try it now. | "Put the phone down. Knock twice on a door or wall nearby, without touching the phone." Rings follow the room level; "I can hear you. Knock twice, a bit firmer."; after 20 s, a nudge to teach. Success: burst, success haptic, "Heard your knock." | Skip |
| 10 | Done | You're all set. | Checklist (Microphone, Notifications, Your door sound, Background) with "Later" on what's left. "While the mic is on, a 'Listening' notification stays. Tap Stop there any time." → **Start listening** / Not now | — |

## Changes from the suggested flow

- "Your spot" and "Alert style" come before the battery step, so the permissions that need leaving the app come last.
- Full screen is its own step, shown only when Strong alerts are on.
- Try it tells apart "nothing heard" from "heard something that wasn't a knock", because the built-in knock detector is deliberately careful.

## Pictures

`light-NN-name.png` and `dark-NN-name.png` in this folder are emulator screenshots of the real screens (Pixel 8, Android 17), made by `../storyboard.sh`. Each one starts from cleared app data with only the step saved, so they also show setup resuming where it was left.

- `10b` and `10c` are Try it live: listening, then a recorded knock injected into the emulator's microphone and detected by the built-in knock detector. This proves the flow, not real-room range.
- `12-home-reminders` is Home after skipping setup: the "needs attention" card, with the headline no longer claiming to be ready.
