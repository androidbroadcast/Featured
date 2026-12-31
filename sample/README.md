# Checkout lab

[Offline startup recipe](../docs/cookbook/offline.md) shows how the checkout flag behaves after a restart, failed refresh or missing server key. The [account change recipe](../docs/cookbook/sessions.md) keeps application values and prevents late writes from restoring a revoked session.

> For an existing Android app, see the [RC setup](../docs/getting-started.md) and [standalone Android consumer](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog). The sample uses source dependencies. Its [feature modules](feature-checkout/build.gradle.kts) own the flags and their configuration.

One Compose checkout, three KMP feature modules and one set of [output profiles](build-logic/src/main/kotlin/sample/CheckoutPolicies.kt) for Android, iOS and Desktop. The sample uses the Featured runtime from this checkout and a local provider with two accounts. It needs no credentials or Maven publication.

<img src="checkout-lab.png" width="240" alt="Debug checkout with the Inspect feature flags button"> <img src="inspector.png" width="240" alt="Searchable list of flags grouped by feature"> <img src="flag-details.png" width="240" alt="Checkout limit showing the value, defaults, remote candidate and Kotlin declaration">

The inspector draws behind the system bars on [Android](inspector-android.png) and [iOS](inspector.png).
See [how the mobile hosts handle insets](../featured-inspector/README.md#edge-to-edge-on-mobile).

## Run

Use the repository Gradle Wrapper with JDK 17 and a configured Android SDK. The iOS app also requires Apple Silicon and Xcode.

| Platform | Debug | Release |
|---|---|---|
| Android | Run `:sample:android-app` in Android Studio or build with `./gradlew :sample:android-app:assembleDebug` | `./gradlew :sample:android-app:assembleRelease :sample:android-app:bundleRelease` runs R8. The APK is unsigned. |
| Desktop | `./gradlew :sample:desktop:run` or `:sample:desktop:runFeaturedDebug` | `./gradlew :sample:desktop:runRelease` runs the ProGuard output. Use `:sample:desktop:packageReleaseUberJarForCurrentOS` for the standalone JAR. |
| iOS | Open [iosApp.xcodeproj](../iosApp/iosApp.xcodeproj), select the `iosApp` scheme and an iPhone simulator | Select Release for the scheme's Run action. Xcode links the optimized framework from [the iOS launcher](ios-app/build.gradle.kts). |

## What changes between builds

[Checkout](feature-checkout/build.gradle.kts), [promotions](feature-promotions/build.gradle.kts) and [header](feature-ui/build.gradle.kts) declare their own groups. The [shared screen](shared/src/commonMain/kotlin/dev/androidbroadcast/featured/SampleApp.kt) depends on all three. Each launcher applies `dev.androidbroadcast.featured.application` and `checkout-lab.policies`. The latter is a sample convention plugin. It binds outputs and enables QA tools. Each feature defines its own base mode and optional release mode in `config`.

| Declaration | Debug | Release |
|---|---|---|
| `checkout.enabled`, `checkout.restricted`, `ui.compact` | Dynamic, editable | `force(false)`. The new checkout, restricted preview and compact header branches disappear. |
| `promo.banner` | Dynamic, editable | Dynamic. The provider can still turn free shipping on and off. |
| `checkout.limit`, `checkout.timeout`, `checkout.factor`, `checkout.title` | Editable Int, Long, Double and String | Ordinary runtime settings. Target defaults still apply. |

The [checkout decisions](feature-checkout/src/commonMain/kotlin/dev/androidbroadcast/featured/sample/checkout/Checkout.kt) and [header decision](feature-ui/src/commonMain/kotlin/dev/androidbroadcast/featured/sample/ui/Header.kt) use direct generated Boolean getters in library code. The [removal guarantee](../docs/specs/2.0/removal.md) applies to unreachable branches in optimized outputs. Key names, metadata and Swift exports may remain.

## Try it

1. Start as Alex with no overrides. The limit is 30 on Android, 40 on Desktop, 35 on the iOS simulator and 25 on iPhone. No request runs at startup. Select **Freeze current limit** and **Fetch**. The first snapshot and live value still agree.
2. Select **Activate**. Both builds show 42 and **Free shipping**. Debug switches to **New checkout**. Release keeps **Classic checkout** and **Standard access**. The snapshot keeps the original value and source.
3. Select **Refresh**. The limit returns to its target default and free shipping disappears. Only Debug switches to the compact header.
4. In Debug, open **Inspect feature flags**. The [shared screen](debug/kotlin/dev/androidbroadcast/featured/DebugSampleApp.kt) collects eight settings from three feature groups. Collapse **CheckoutFlags** and search for `size` or `getMaxItems`. Select **checkout.limit** to compare the target default with the base default of 20 and inspect the remote candidate.
5. In the card, choose **Edit override** and save 6. Close the card and the inspector. Switch to Sam. Both accounts see 6 even after a refresh or an app restart.
6. Reopen the inspector, choose **CheckoutFlags** under **All features** and turn on **Overrides only**. Select **checkout.limit** and choose **Reset override**. Sam returns to 70, or 71 after the first refresh. **Reset all** also clears overrides hidden by filters. The accounts keep separate remote state. Release has no inspector, override storage or testing dependency.

## Reproduce provider problems offline

Open **Inspect feature flags** → **Offline lab** in Debug. The SIMULATED banner identifies
a separate read-only session with a [local provider](debug/kotlin/dev/androidbroadcast/featured/OfflineLab.kt).
Open **Tools** → **Provider** to issue a command. Inspect `checkout.limit` after each step.

| Scenario | Before a command | Expected outcome |
|---|---|---|
| 42 → fail once → 70 | 42 from REMOTE | The first Refresh fails and leaves 42 active. A second explicit Refresh succeeds and shows 70 from REMOTE. |
| Missing | MISSING, build default | Refresh publishes 70. |
| Invalid | INVALID, build default | Refresh replaces the invalid candidate with 70. |
| Startup failure | ERROR, build default | Refresh recovers to 70. The original initialization failure stays visible. |
| Fetch then activate | Full invalidation, 42 from REMOTE | Fetch leaves 42 active. Activate publishes 70 and clears the notification. |

Use **Changes** to capture the state before and after each command. Reset simulation
reopens just that scenario. Exit simulation returns to the selected account and its
original overrides. Switch accounts and repeat to check isolation. Opening the panel
and reading the values never trigger a request or a retry.

Use `TestRemoteConfig` in unit tests for precise scheduling, cancellations and unsupported
commands. The sample provider suffices for interactive recovery exercises. It skips SDK
throttling, process death and real push delivery. Keep simulations in a QA source set
until an application needs a reusable provider across multiple screens.

## Verify the sample

Run these commands at the repository root. The artifact checker needs Android SDK Build Tools 37.0.0 (`sdkmanager "build-tools;37.0.0"`) under `ANDROID_HOME` or `ANDROID_SDK_ROOT`. It does not fall back to older `dexdump` formats. The Android UI tests use Robolectric. The Desktop UI tests exercise the local launcher and the distribution policy before shrinking.

```sh
./gradlew -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false \
  :sample:shared:jvmTest :sample:android-app:testDebugUnitTest :sample:android-app:testReleaseUnitTest \
  :sample:android-app:assembleDebug :sample:android-app:assembleRelease :sample:android-app:bundleRelease \
  :sample:desktop:jvmTest :sample:desktop:testDistribution :sample:desktop:packageReleaseUberJarForCurrentOS
python3 scripts/verify-sample-policies.py
```

Both Android unit test suites run on Robolectric SDK 34. On JDK 17 the test
process also needs the SDK 35 system resources. Gradle stages these two
instrumented JARs in the root `build/robolectric/` directory shared with the
[provider tests](../CONTRIBUTING.md#robolectric-sdks). They stay off the app
classpaths. When updating Robolectric, check the SDK versions and the
instrumentation suffix in its `DefaultSdkProvider` against the version catalog.

After the first successful build, repeat both suites offline. The `--rerun`
options force the test methods to execute again. Gradle can restore the SDK
directory from its dependency cache even after a clean.

```sh
./gradlew --offline -Pandroid.onlyEnableUnitTestForTheTestedBuildType=false \
  :sample:android-app:testDebugUnitTest --rerun :sample:android-app:testReleaseUnitTest --rerun
```

The [artifact check](../scripts/verify-sample-policies.py) verifies the eight keys and the selected policies, reads DEX instructions in the APKs and bundle, and inspects the final Desktop JAR with `javap`. It requires the classic UI and dynamic rollout to survive. On a test device, run [CheckoutUiTest](android-app/src/androidTest/kotlin/dev/androidbroadcast/featured/sample/CheckoutUiTest.kt) with AndroidJUnitRunner to check the separately injected test session.

Use a dedicated, unlocked emulator for the clipboard check. It replaces the system
clipboard with a placeholder and then the reviewed redacted report. Keep the display
awake for the entire run. The test checks the activity window has focus before opening
the inspector and after closing its dialogs. It allows up to five seconds for a readable
clip and checks its first and only item against the entire preview. A stale placeholder
or a different report fails immediately. The [CI device script](../.github/scripts/test-android-device.sh)
configures a disposable hosted emulator and runs the two suites sequentially.

```sh
./gradlew :sample:android-app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=dev.androidbroadcast.featured.sample.CheckoutUiTest#clipboardContainsOnlyTheReviewedFlagReport
```

For a single Android flag without application profiles, follow the [R8 recipe](../docs/specs/2.0/removal.md#проверяемый-рецепт-android-r8). It checks a guarded implementation in the final APK and AAB with IR on and off, and shows how to check your own artifacts.

On Linux or macOS run `python3 scripts/verify-sample-policies.py --apple-klibs` to compile the QA catalog and the debug and release policy KLIBs for both Apple targets. This checks the combined application and Inspector dependencies and compares the simulator reports before linking. The full Apple checks still require Xcode.

On macOS run `bash .github/scripts/test-sample-ios.sh` with an available iPhone simulator. It runs the [Combine tests](../iosApp/iosAppTests/FeatureFlagsCombineTests.swift) and [Debug and Release UI tests](../iosApp/iosAppUITests/CheckoutPolicyTests.swift), then checks the linked simulator and unsigned device apps, Swift headers and Kotlin/Native branch targets. Set `CHECKOUT_UI_ATTACHMENTS` to a fresh directory to keep the UI screenshots.

To check the optional IR plugin independently, run `bash scripts/verify-ir.sh`. The [test-only probe](shared/src/jvmTest/kotlin/CompilerProbe.kt) keeps both application-controlled reads intact and checks folding of an explicitly annotated test getter.
