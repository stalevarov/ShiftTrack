# ShiftTrack

**Your work. Your body. Your data.**

Personal work analytics for shift workers. ShiftTrack combines activity tracking, production records and personal wellbeing in a local-first Android app, developed from practical industrial experience.

**Public preview · RC8.5 · Android · Kotlin · Jetpack Compose**

## Interface

Real application screenshots, with selected identifying details masked. Personal notes and wellbeing records are intentionally excluded from this gallery.

| Shift timer | Activity breakdown | Workload heatmap |
|:---:|:---:|:---:|
| <img src="docs/screenshots/shift.png" width="230"> | <img src="docs/screenshots/overview.png" width="230"> | <img src="docs/screenshots/workload.png" width="230"> |
| **Motion analytics** | **Battery monitoring** | **PDF reports** |
| <img src="docs/screenshots/motion.png" width="230"> | <img src="docs/screenshots/battery.png" width="230"> | <img src="docs/screenshots/reports.png" width="230"> |
| **Settings** | **Motion tracking** | **Backup and restore** |
| <img src="docs/screenshots/settings.png" width="230"> | <img src="docs/screenshots/sensors.png" width="230"> | <img src="docs/screenshots/backup.png" width="230"> |
| **Data export** | **Diagnostics** | **About** |
| <img src="docs/screenshots/export.png" width="230"> | <img src="docs/screenshots/diagnostics.png" width="230"> | <img src="docs/screenshots/about.png" width="230"> |

## Features

- Shift timers, weekly schedules, breaks and activity history.
- Production records, quantities, area and estimated mass; manual and JSON entry.
- Motion intensity, steps, estimated distance and rotation analytics.
- Interactive body map, discomfort and fatigue records, shift ratings and notes.
- Activity correlations, trends and device battery monitoring.
- Configurable PDF reports, CSV/JSON exports and local backups.

## Build from source

Use Android Studio with the Android SDK and JDK 17 or a compatible newer JDK.

```bash
git clone https://github.com/stalevarov/ShiftTrack.git
cd ShiftTrack
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Roadmap

- Validate stability and backup/restore on more Android devices.
- Introduce configurable work profiles, activities and production units.
- Explore pay tracking and shareable shift summaries.
- Improve onboarding, accessibility and report presentation.

## Privacy and limitations

Work records are stored locally. Do not share employer documents or personal records without appropriate authorization. Sensor-derived metrics are estimates, not medical diagnoses or occupational safety assessments. The public preview is not a validated production release.

## Developer

**SECONDHAND TOOLS**  
Designed & developed in Ireland.

Copyright 2026 Secondhand Tools. All rights reserved.
