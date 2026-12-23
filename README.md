# SendCue — Native Android App (Kotlin + Jetpack Compose)

This folder is a standalone Android Studio project that schedules exact-time WhatsApp and WhatsApp Business messages to selected groups, supports document attachments via `FileProvider`, handles recurring rules (once, daily, weekly, every 2 weeks, monthly, custom intervals, and custom dates), and uses an `AccessibilityService` to select target groups and optionally tap Send automatically.

## How to Build the APK

1. Open **Android Studio** (Ladybug or newer).
2. Choose **Open** and select this `android-app` folder.
3. Let Gradle sync finish (downloads Compose BOM and AndroidX dependencies).
4. Connect your Android phone via USB (with USB Debugging enabled) or start an emulator.
5. Click **Run** or choose **Build → Build Bundle(s) / APK(s) → Build APK(s)** to generate `app-debug.apk`.

## Required Device Permissions

Open the **Setup** tab inside the app after installing:

1. **Exact Alarms** — allows scheduled sends to wake at the exact stipulated minute.
2. **Accessibility Service** — allows SendCue to match your exact WhatsApp group chat display names and optionally tap Send.
3. **Battery Optimization** — set SendCue to Unrestricted so Android does not defer alarms in Doze mode.

## Important Notes

- Group names in the **Groups** tab must match the exact title shown in WhatsApp.
- Test with **Auto-tap Send** turned off first to verify WhatsApp opens with the right message and document attachments.
- WhatsApp updates may occasionally change the Send button view ID (`com.whatsapp:id/send`).
