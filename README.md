# FitFocus (PushUpLock)

FitFocus is an innovative Android application designed to boost productivity and physical fitness simultaneously. It uses advanced computer vision to block access to distracting apps until the user performs a set number of push-ups.

## Features

*   **App Blocking:** Prevents access to selected applications using an Accessibility Service.
*   **Pose Detection:** Utilizes MediaPipe and CameraX for real-time, on-device pose estimation to detect push-ups.
*   **Anti-Cheat System:** Custom vector geometry algorithm ensures users perform full repetitions (down and up) to count.
*   **Overlay UI:** displays a lock screen overlay on block apps.

## Tech Stack

*   **Language:** Kotlin
*   **Computer Vision:** MediaPipe Pose Detection
*   **Camera:** CameraX
*   **Android Components:** AccessibilityService, System Alert Window, Room Database (if applicable), Coroutines.

## Setup

1.  Clone the repository.
2.  Open in Android Studio.
3.  Build and Run on a physical device (Camera required).
4.  Grant "Display over other apps" and "Accessibility" permissions when prompted.
