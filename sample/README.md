# Checkout lab

This sample uses real generated flags, a local demonstration provider, a shared Compose screen and two independent user sessions. It works without Firebase credentials. The [separate Maven Local examples](../integration) exercise actual publications. This source build substitutes its own projects for the compiler and QA libraries.

<img src="checkout-lab.png" width="290" alt="Android debug screen for Alex with limit 30, update controls and persistent QA overrides">

## Run

| Target | Command or entry point |
|---|---|
| Android | `./gradlew :sample:android-app:assembleDebug`, then run `:sample:android-app` in Android Studio |
| Android instrumentation | Run [CheckoutUiTest](android-app/src/androidTest/kotlin/dev/androidbroadcast/featured/sample/CheckoutUiTest.kt) with AndroidJUnitRunner on a test device |
| Desktop | `./gradlew :sample:desktop:run` |
| Desktop UI test | `./gradlew :sample:desktop:jvmTest` |
| iOS | Open [iosApp.xcodeproj](../iosApp/iosApp.xcodeproj) on Apple Silicon. Select the iosApp scheme and an iPhone simulator |
| Swift tests | `bash .github/scripts/test-sample-ios.sh` from the repository root with Xcode and an available simulator |

The sample uses Android minSdk 24 and compileSdk 37. The alpha libraries target minSdk 23. The debug APK is `sample/android-app/build/outputs/apk/debug/android-app-debug.apk`. The release build uses R8 and excludes the override dependency.

## Reproduce the behavior

1. Open a clean installation as Alex. Read the initial limit. Android shows 30, Desktop 40 and iOS Simulator 35. The declared device iOS value is 25. No request runs at startup.
2. Select **Freeze current limit**, then **Fetch**. The first snapshot and live value still agree. **Activate** publishes the new checkout, limit 42 and free shipping. The frozen limit and its original source stay unchanged.
3. **Refresh** loads and activates the next response. The limit key disappears and the target default returns. **Activate** again reports no changes.
4. Switch to Sam. The initial remote limit is 70. Refresh once to get 71. Switch to Alex to see the other account's current data. Each screen starts with its own values and hides the previous account's snapshot.
5. On Android debug only, select **Set limit to 6**. Both users now see the override. Force-stop the app in Android settings and reopen it. The first value is 6. Switch to Sam, refresh once, then **Reset limit**. Sam sees 71. Alex sees 30 on a fresh process. Force-stop again and verify 30 on restart. Recreating the Activity alone checks a different lifecycle.

## Source map

- [Checkout flags](feature-checkout/build.gradle.kts), [promotions](feature-promotions/build.gradle.kts) and [header](feature-ui/build.gradle.kts) own their keys and build rules.
- [Shared UI](shared/src/commonMain/kotlin/dev/androidbroadcast/featured/SampleApp.kt) owns demo sessions and renders a supplied test session when present.
- [Debug](android-app/src/debug/kotlin/dev/androidbroadcast/featured/sample/Debug.kt) installs a process-wide coordinator over an app-private file. [Release](android-app/src/release/kotlin/dev/androidbroadcast/featured/sample/Release.kt) renders the same UI without QA controls.
- [Desktop UI test](desktop/src/jvmTest/kotlin/dev/androidbroadcast/featured/CheckoutDesktopTest.kt) clicks through the two accounts. [Swift example](../iosApp/iosApp/FeatureFlags.swift) and [Combine tests](../iosApp/iosAppTests/FeatureFlagsCombineTests.swift) cover the Apple bridge.
- [Compiler probe](shared/src/jvmMain/kotlin/CompilerProbe.kt) compares a fixed flag with a dynamic one. Run `bash scripts/verify-ir.sh` at the repository root.
