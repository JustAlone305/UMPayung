# UM Payung

Native Android campus hazard companion written in Java. Open this directory in Android Studio and run the `app` configuration. The existing campus road graph ships with the APK and can be viewed offline.

## Build and test

Use the Android SDK for API 35 and the JDK selected by the Gradle wrapper. From this directory, run `gradlew.bat :app:assembleDebug :app:testDebugUnitTest` on Windows or `./gradlew :app:assembleDebug :app:testDebugUnitTest` on macOS and Linux. The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Firebase setup

Use a development Firebase project for integration testing. Confirm that `app/google-services.json` selects your intended project and that its Android app uses `com.um.payung`.

- Enable Firebase Authentication with Email/Password. Only verified UM addresses can use protected Firestore documents.
- Enable Firestore. Review and deploy `firestore.rules` to the development project. Reports and their compressed photos are committed together in a Firestore batch. The client SDK can persist queued writes while offline.
- Enable Firebase AI Logic for the Android app and configure Firebase App Check. The existing debug build uses the debug provider. Register the local debug token in the development project when App Check is enforced.
- Deploy the Cloud Functions in `functions/` to enable duplicate consolidation, weather sync, and saved route notifications. Use a Firebase project with Cloud Functions and Cloud Scheduler enabled, install the Node.js dependencies, and deploy with `firebase deploy --only firestore:rules,functions --project YOUR_DEV_PROJECT`.
- Grant `dispatcher: true` as a Firebase Auth custom claim through an authorized server-side Admin SDK workflow. Fetch a fresh ID token by signing out and back in. The incident queue appears in Profile for dispatchers.
- In `functions/.env.um-payung`, set `APIMS_FEED_URL` to an approved HTTPS DOE/APIMS station feed adapter. The adapter supplies a JSON object with `api` (integer), `station` (display name), and `observedAt` (ISO 8601 timestamp with offset). The app shows the reading as unavailable when no source is configured, the provider fails, or the reading is stale.
- Enable notifications in Profile for MET Malaysia and APIMS notices. Select two points on the campus map and save a route to subscribe that device to interruption and clearance notices for the route.

The campus map draws the bundled campus road graph and uses verified incidents to calculate detours. Review the graph coverage and the 30-metre road matching radius with campus stakeholders before operational use. The deployment steps and upstream data integrations need an end-to-end check in the target Firebase project.

## Local end-to-end test

With a running Android Virtual Device, start Firebase's local services from the repository root:

    npm --prefix functions ci
    npx firebase-tools@14 emulators:start --project demo-um-payung --only auth,firestore,functions

In another terminal, build and run the Android test. Ensure adb is on PATH and only the target Android emulator is connected.

    gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
    adb install -r app/build/outputs/apk/debug/app-debug.apk
    adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    adb shell am instrument -w -e firebaseEmulator true -e firebaseFunctions true -e class com.um.payung.HazardLifecycleInstrumentedTest com.um.payung.test/androidx.test.runner.AndroidJUnitRunner

If the Gradle Unified Test Platform dependencies are available, the same test can also be run with:

    gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.firebaseEmulator=true -Pandroid.testInstrumentationRunnerArguments.firebaseFunctions=true -Pandroid.testInstrumentationRunnerArguments.class=com.um.payung.HazardLifecycleInstrumentedTest

The integration test uses the dedicated demo project and synthetic UM-domain test accounts. It verifies email confirmation, access rules, report and JPEG persistence, duplicate consolidation, dispatcher status changes, and the route before verification, during the incident, and after clearance. It uses a small deterministic campus graph to make the expected result repeatable. Start a fresh emulator suite before running it so previous test incidents cannot affect the route. Omit the firebaseFunctions argument to run the lifecycle test with Auth and Firestore only.

The integrated test exercises Android Firebase clients and the same report, dispatcher and map routing components as the app. It does not cover device GPS acquisition, external email delivery, or live scheduled push notifications.

## Offline campus basemap

The Campus Map loads `app/src/main/assets/um_campus_basemap.json` for buildings, roads, water, green areas, and college pins. The bundled road graph still calculates routes. The Colleges menu includes KK1–KK13. KK13 is outside the main campus in Petaling Jaya.

The basemap and college locations are derived from [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under the [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/). College names were checked against [UM Student Affairs](https://hep.um.edu.my/residential-college-teams). Pins show the college sites and are approximate.
