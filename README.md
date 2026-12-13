# Battery Monitor

A standalone Android battery monitor built with Kotlin and the Android platform APIs.

## Current features
- Live battery percentage and charging state
- Battery temperature, voltage and health status
- Current, estimated power and charge-counter readings when exposed by the device
- Live current history chart
- Energy counter when exposed by the device
- AMOLED-style dark dashboard

## Data integrity
The app reads values from Android's `BatteryManager` and the sticky `ACTION_BATTERY_CHANGED` broadcast. Unsupported readings are shown as unavailable; the app does not invent hardware values. The charge counter is the system-reported remaining charge, not a measured full battery capacity or a battery-health percentage.

## Build
Requires JDK 17, Android SDK Platform 35 and Gradle 8.9.

```bash
gradle assembleDebug
```

The GitHub Actions workflow builds a debug APK and publishes it as a workflow artifact.


## Current features
- Live battery telemetry and 24-hour local history.
- Configurable low-charge and high-temperature notifications while the app is open.
- Manual design/measured capacity inputs for a clearly labeled estimated health ratio.

- Premium AMOLED startup screen with custom neon battery mark.
