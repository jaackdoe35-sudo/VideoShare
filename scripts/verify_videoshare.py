#!/usr/bin/env python3
"""Static configuration checks for VideoShare's WhatsApp app-sharing player."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


def require(condition: bool, message: str) -> None:
    if not condition:
        raise SystemExit(f"FAIL: {message}")
    print(f"PASS: {message}")


def main() -> int:
    manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
    permissions = {
        node.attrib.get(ANDROID + "name")
        for node in manifest.findall("uses-permission")
    }
    application = manifest.find("application")
    require(application is not None, "Manifest contains an application element")

    activities = application.findall("activity")
    activity_names = {node.attrib.get(ANDROID + "name") for node in activities}
    require(activity_names == {".MainActivity"},
            "Only the dedicated player Activity is installed in the app")
    main_activity = activities[0]
    require(main_activity.attrib.get(ANDROID + "exported") == "true",
            "Player Activity is externally launchable by Android's app picker")
    require(main_activity.attrib.get(ANDROID + "screenOrientation") == "portrait",
            "Player Activity is locked to portrait orientation")
    app_gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    require("targetSdk = 36" in app_gradle,
            "Application targets Android 16 / API 36")
    orientation_test = (ROOT / "app/src/androidTest/java/com/videoshare/app/MainActivityLaunchTest.kt").read_text(encoding="utf-8")
    require("SCREEN_ORIENTATION_PORTRAIT" in orientation_test,
            "Portrait-only orientation has an executable instrumentation assertion")
    require(
        "android.intent.action.MAIN" in {
            action.attrib.get(ANDROID + "name")
            for item in main_activity.findall("intent-filter")
            for action in item.findall("action")
        },
        "MainActivity is the launcher Activity",
    )
    require("android.permission.INTERNET" not in permissions,
            "The local-video player does not request network access")
    require(application.attrib.get(ANDROID + "icon") == "@mipmap/ic_launcher",
            "Application uses the custom launcher icon")
    require(application.attrib.get(ANDROID + "roundIcon") == "@mipmap/ic_launcher_round",
            "Application uses the custom round launcher icon")
    require((ROOT / "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").is_file(),
            "Adaptive launcher icon resource exists")
    require((ROOT / "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml").is_file(),
            "Adaptive round launcher icon resource exists")
    require((ROOT / "app/src/main/res/drawable/ic_launcher_foreground.xml").is_file(),
            "Custom launcher foreground vector exists")
    require((ROOT / "app/src/main/res/values/colors.xml").is_file(),
            "Custom launcher background color exists")

    service = next(
        (node for node in application.findall("service")
         if node.attrib.get(ANDROID + "name") == ".PlaybackService"),
        None,
    )
    require(service is not None, "PlaybackService is declared")
    require(service.attrib.get(ANDROID + "exported") == "true",
            "MediaSessionService is externally bindable for media controls")
    require(service.attrib.get(ANDROID + "foregroundServiceType") == "mediaPlayback",
            "PlaybackService declares mediaPlayback foreground-service type")
    actions = {
        action.attrib.get(ANDROID + "name")
        for item in service.findall("intent-filter")
        for action in item.findall("action")
    }
    require("androidx.media3.session.MediaSessionService" in actions,
            "PlaybackService registers the MediaSessionService action")
    require("android.permission.FOREGROUND_SERVICE" in permissions,
            "FOREGROUND_SERVICE permission is declared")
    require("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" in permissions,
            "FOREGROUND_SERVICE_MEDIA_PLAYBACK permission is declared")

    root_gradle = (ROOT / "build.gradle.kts").read_text(encoding="utf-8")
    gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    activity = (ROOT / "app/src/main/java/com/videoshare/app/MainActivity.kt").read_text(encoding="utf-8")
    require("OnBackInvokedDispatcher" in activity and
            "registerOnBackInvokedCallback" in activity and
            "unregisterOnBackInvokedCallback" in activity,
            "Android 13+ system Back and predictive Back are handled with callback lifecycle cleanup")
    require("WindowInsetsController" in activity and
            "WindowInsets.Type.systemBars()" in activity and
            "setDecorFitsSystemWindows(false)" in activity,
            "Android 11+ immersive player uses WindowInsets APIs and edge-to-edge layout")
    require("choosePanel.setOnApplyWindowInsetsListener" in activity and
            "choosePanel.requestApplyInsets()" in activity,
            "Chooser content reapplies system-bar insets when returning from fullscreen player")
    service_source = (ROOT / "app/src/main/java/com/videoshare/app/PlaybackService.kt").read_text(encoding="utf-8")
    policy = (ROOT / "app/src/main/java/com/videoshare/app/HandoffPolicy.kt").read_text(encoding="utf-8")
    tests = (ROOT / "app/src/test/java/com/videoshare/app/HandoffPolicyTest.kt").read_text(encoding="utf-8")
    session_tests = (ROOT / "app/src/test/java/com/videoshare/app/SessionAccessPolicyTest.kt").read_text(encoding="utf-8")

    # The picker instrumentation test must use the same Java provider that
    # is registered in the androidTest manifest. This catches stale class
    # references before they reach the Android test compiler.
    test_manifest = ET.parse(ROOT / "app/src/androidTest/AndroidManifest.xml").getroot()
    test_providers = test_manifest.find("application").findall("provider")
    require(len(test_providers) == 1,
            "Instrumentation APK declares exactly one test DocumentsProvider")
    provider = test_providers[0]
    provider_class = provider.attrib.get(ANDROID + "name")
    provider_authority = provider.attrib.get(ANDROID + "authorities")
    require(provider_class == "com.videoshare.app.TestDocumentsProviderRuntime",
            "Instrumentation manifest registers the Java DocumentsProvider")
    provider_source = (ROOT / "app/src/androidTest/java/com/videoshare/app/TestDocumentsProviderRuntime.java").read_text(encoding="utf-8")
    picker_helper = (ROOT / "app/src/androidTest/java/com/videoshare/app/TestDocumentsPicker.kt").read_text(encoding="utf-8")
    process_test = (ROOT / "app/src/androidTest/java/com/videoshare/app/PlaybackProcessDeathRecoveryTest.kt").read_text(encoding="utf-8")
    workflow_test = (ROOT / "app/src/androidTest/java/com/videoshare/app/PlaybackWorkflowTest.kt").read_text(encoding="utf-8")
    require(provider_authority == "com.videoshare.app.test.documents" and
            'AUTHORITY = "com.videoshare.app.test.documents"' in provider_source,
            "Test provider authority matches the registered manifest authority")
    require("TestDocumentsProviderRuntime.FIXTURE_NAME" in picker_helper and
            "TestDocumentsProviderRuntime.AUTHORITY" in process_test and
            "TestDocumentsProviderRuntime.AUTHORITY" in workflow_test,
            "Picker and playback tests reference the registered Java provider")
    require("TestDocumentsProvider." not in picker_helper + process_test + workflow_test,
            "No instrumentation test references the removed Kotlin provider")
    require(not (ROOT / "app/src/androidTest/java/com/videoshare/app/TestDocumentsProvider.kt").exists(),
            "Unused duplicate Kotlin DocumentsProvider is absent")
    fixture_asset = ROOT / "app/src/androidTest/assets/handoff_fixture.mp4.b64"
    require(fixture_asset.is_file() and fixture_asset.stat().st_size > 0,
            "Provider-backed MP4 fixture is bundled in the instrumentation APK")
    require("VideoShare Test Provider" in provider_source and
            "FIXTURE_NAME" in provider_source and "openDocument(" in provider_source,
            "Test DocumentsProvider exposes its root, fixture and read stream")

    require('id("org.jetbrains.kotlin.android") version "2.4.21"' in root_gradle,
            "Kotlin Gradle plugin is pinned to 2.4.21")
    require(all(version in gradle for version in (
                "androidx.media3:media3-exoplayer:1.11.1",
                "androidx.media3:media3-ui:1.11.1",
                "androidx.media3:media3-session:1.11.1")),
            "All Media3 modules are aligned on stable version 1.11.1")
    require('testImplementation("junit:junit:4.13.2")' in gradle,
            "JUnit unit-test dependency is declared")
    require("MediaController" in activity and "SessionToken" in activity,
            "Activity connects to the playback MediaSession")
    require("MediaController.Listener" in activity and "onDisconnected(" in activity,
            "Activity clears and handles disconnected media controllers")
    require("controller = null" in activity and "scheduleControllerRetry(" in activity,
            "Disconnected sessions trigger a bounded reconnection path")
    require("retryAfterControllerConnection" in activity and "retryCurrentVideo()" in activity,
            "Retry resumes after a successful service reconnection")
    require("schedulePlaybackIfArmed()" in activity and "handoffResumeElapsedMs" in activity,
            "Foreground return schedules the pending playback handoff")
    require("KEY_PENDING_START" in activity and
            "KEY_PENDING_START_ELAPSED_MS" in activity and
            "KEY_PENDING_START_BOOT_COUNT" in activity and
            "Settings.Global.BOOT_COUNT" in activity,
            "Pending handoff state is persisted with monotonic time and boot identity")
    require("KEY_PENDING_START_AT_LEGACY" in activity and
            "KEY_PENDING_START_ELAPSED_MS_LEGACY" not in activity,
            "Legacy pending timestamp migration uses only the declared preference key")
    require("HandoffPolicy.remainingStartDelayMs" in activity and
            "isPendingHandoffFresh()" in activity and
            "fun isPendingFresh(" in policy,
            "Foreground playback delay and boot-aware stale pending handoffs are bounded")
    require("override fun onPause()" in activity and "override fun onResume()" in activity,
            "Activity lifecycle arms and resumes the handoff")
    require("putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)" in activity,
            "Activity records confirmed playback after the player reports isPlaying")
    require("player.isPlaying && player.playbackState != Player.STATE_ENDED" in service_source,
            "Service persists actual playback rather than playWhenReady requests")
    require("HandoffPolicy.shouldPersistPlayerState(selectedUri, currentUri)" in service_source,
            "Service cannot overwrite a newer Activity selection with an old player checkpoint")
    require("KEY_CONNECTION_ERROR" in activity and "showPendingConnectionErrorIfNeeded()" in activity,
            "Exhausted service-connection errors survive lifecycle pauses and are surfaced on resume")
    player_layout = ET.parse(ROOT / "app/src/main/res/layout/video_player.xml").getroot()
    require(player_layout.attrib.get("{http://schemas.android.com/apk/res-auto}use_controller") == "false",
            "Player controls are disabled in the inflated PlayerView layout")
    require(player_layout.attrib.get("{http://schemas.android.com/apk/res-auto}resize_mode") == "zoom",
            "PlayerView uses zoom cropping for full-screen rendering")
    require(player_layout.attrib.get("{http://schemas.android.com/apk/res-auto}surface_type") == "texture_view",
            "PlayerView uses TextureView so video remains in the app window capture hierarchy")
    require("videoSurface is android.view.TextureView" in workflow_test,
            "Instrumentation verifies capture-friendly TextureView output")
    require("onRenderedFirstFrame()" in activity and "blackCover.visibility = View.GONE" in activity,
            "Black cover is removed after the first rendered frame")
    on_pause = activity.split("    override fun onPause() {", 1)[1].split("    override fun onStop() {", 1)[0]
    on_stop = activity.split("    override fun onStop() {", 1)[1].split("    private fun connectPlaybackService()", 1)[0]
    background_pause = activity.split("    private fun pausePlaybackForBackground()", 1)[1].split(
        "    private fun resumePlaybackAfterBackgroundIfNeeded()", 1
    )[0]
    require("pausePlaybackForBackground()" in on_pause and
            "detachPlayerSurface()" not in on_pause and
            "KEY_RESUME_AFTER_BACKGROUND" in background_pause and
            "seekTo(0L)" in background_pause,
            "Activity pauses and rewinds in background while retaining the capture surface")
    require("controller?.stop()" not in on_stop and "detachPlayerSurface()" not in on_stop,
            "Activity stop retains the player and app-window capture surface")
    require("backgroundingPausesAndRewindsThenForegroundReturnRestartsAtZero" in workflow_test and
            "backgroundHandoffPausesAtZeroWithoutDetachingTheCaptureSurface" in workflow_test and
            "repeatedAppSharingLifecycleTransitionsAlwaysRestartFromBeginning" in workflow_test,
            "Instrumentation verifies pause-at-zero, retained capture surface and foreground restart")
    require("preparePausedPlaybackForExternalProcessDeath" in process_test and
            "verifyPlaybackAfterExternalProcessDeath" in process_test and
            "KEY_RESUME_AFTER_BACKGROUND" in process_test,
            "Process-death instrumentation verifies paused resume intent and foreground restart")

    require("class PlaybackService : MediaSessionService()" in service_source,
            "PlaybackService extends MediaSessionService")
    require("Player.REPEAT_MODE_ONE" in service_source,
            "Playback is configured to loop one selected video")
    require("SAVE_INTERVAL_MS = 1_000L" in service_source,
            "Playback state is checkpointed every second")
    require("KEY_POSITION_MS" in service_source and "KEY_WAS_PLAYING" in service_source,
            "Playback position and play state are persisted")
    require("SessionAccessPolicy.isAllowed(" in service_source and
            "applicationContext.packageName" in service_source and
            "packageName == servicePackageName" in service_source and
            "MEDIA_BUTTON_FALLBACK_TYPE = \"android.intent.action.MEDIA_BUTTON\"" in service_source and
            "CRASH_RECOVERY_FALLBACK_TYPE = \"androidx.media3.session.sticky.crash\"" in service_source and
            "controllerInfo.connectionHints.getString(" in service_source,
            "Only trusted controllers and exact package-scoped Media3 fallback requests can obtain the session")
    require('"com.videoshare.app"' in session_tests and
            '"android.intent.action.MEDIA_BUTTON"' in session_tests and
            '"androidx.media3.session.sticky.crash"' in session_tests,
            "Media-session tests cover component-targeted media-button and crash-recovery package identities")
    require("PlaybackErrorPolicy.canRetry(" in activity and
            "Choose video" in activity and
            'const val VIDEO_ACCESS_EXPIRED = "VIDEO_ACCESS_EXPIRED"' in policy and
            "PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED" in activity and
            "PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED" in service_source,
            "Expired document access cannot expose an unusable retry action")
    require("PlaybackErrorPolicy.canRetry" in tests and
            "VIDEO_ACCESS_EXPIRED" in tests,
            "Retry eligibility has executable unit-test coverage")

    audio_policy = (ROOT / "app/src/main/java/com/videoshare/app/PlaybackAudioPolicy.kt").read_text(encoding="utf-8")
    process_script = (ROOT / "scripts/ci/run-android-emulator-tests.sh").read_text(encoding="utf-8")
    workflow = (ROOT / ".github/workflows/build.yml").read_text(encoding="utf-8")
    require(application.attrib.get(ANDROID + "allowAudioPlaybackCapture") == "true",
            "Manifest opts in to Android playback capture")
    require("setUsage(C.USAGE_MEDIA)" in service_source and
            "setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)" in service_source and
            "setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_ALL)" in service_source,
            "Playback service configures capturable movie audio")
    require("PlaybackAudioPolicy.DEFAULT_VOLUME" in service_source and
            "PlaybackAudioPolicy.HANDLE_AUDIO_FOCUS" in service_source and
            "DEFAULT_VOLUME = 0.20f" in audio_policy and
            "HANDLE_AUDIO_FOCUS = false" in audio_policy,
            "Playback service applies the reviewed audio attenuation policy")
    require("playbackServiceUsesCapturableReducedVolumeMovieAudio" in workflow_test and
            "audioPolicyUsesInitialAttenuationAndAvoidsAudioFocusRequests" in tests,
            "Audio configuration has instrumentation and unit test coverage")
    require("preparePausedPlaybackForExternalProcessDeath" in process_test and
            "verifyPlaybackAfterExternalProcessDeath" in process_test and
            "preparePausedPlaybackForExternalProcessDeath" in process_script and
            "verifyPlaybackAfterExternalProcessDeath" in process_script,
            "Process-death harness verifies paused background state and foreground recovery")
    require("api-level: 36" in workflow,
            "Android instrumentation runs on API 36 / Android 16")
    require("success() && steps.verify_apk.outcome == 'success'" in workflow and
            "always() && steps.verify_apk.outcome == 'success'" not in workflow,
            "Verified APK upload requires whole-job success")

    require("START_DELAY_MS = 3_000L" in policy and "MAX_PENDING_AGE_MS" in policy,
            "Foreground handoff uses a three-second delay and expiry bound")
    require("systemBackClearsSelectedVideoAndReturnsToChooser" in workflow_test,
            "System Back clears selected media and returns to chooser under Android 16")
    require("@Test" in tests and tests.count("@Test") >= 6,
            "Foreground handoff timing and expiry have executable JUnit tests")
    print("PASS: all VideoShare static checks completed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
