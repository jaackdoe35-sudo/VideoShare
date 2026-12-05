# VideoShare device acceptance tests

Run these tests on the actual Redmi Note 14 4G with the installed WhatsApp and HyperOS versions. Record the OS build, WhatsApp version, APK version and test date with the evidence. These tests are not replaced by emulator CI.

## A. Selection and foreground preview

- [ ] Confirm VideoShare launches in portrait orientation. Do not rotate the phone as part of this acceptance test.
- [ ] On first use, dismiss Android's system-owned **Viewing full screen** confirmation if it appears. It may be shown once when immersive mode is first enabled; it is not part of VideoShare's player UI.
- [ ] Launch VideoShare with no previously selected video.
- [ ] Confirm the only app control is **Choose video**.
- [ ] Select a video from local device storage.
- [ ] Confirm VideoShare starts a visible full-screen preview with no player controls, title, timer, menu or status text.
- [ ] Confirm the first rendered frame appears and the display does not remain black during foreground preview.
- [ ] Confirm the video loops continuously during normal foreground playback.

## B. Background pause and WhatsApp single-app handoff

- [ ] Start or join a WhatsApp video call with a second device/account.
- [ ] Start video playback in VideoShare and allow the video position to advance beyond the beginning.
- [ ] Switch away from VideoShare to WhatsApp. Confirm playback pauses and rewinds to 0:00.
- [ ] Confirm the VideoShare player remains prepared and its video surface remains attached; the current design intentionally retains the paused frame rather than detaching the surface or placing a black cover over the app window.
- [ ] In WhatsApp, choose **Share screen → Share one app → VideoShare**.
- [ ] Confirm Android brings VideoShare to the foreground as the selected app.
- [ ] Confirm playback automatically restarts from the beginning without a manual tap.
- [ ] Measure and record the actual interval between VideoShare returning to the foreground and moving video becoming visible. The current app-sharing path has no intentional fixed three-second delay; do not use three seconds as a pass/fail target.
- [ ] Confirm the black/paused frame is replaced by the first newly rendered video frame and the player does not remain frozen or black.
- [ ] Confirm the recipient on the second device sees the selected video, not the chooser or another screen.
- [ ] Confirm playback continues and loops during the share session.
- [ ] Repeat the background/foreground handoff at least three times and record any missed starts, frozen frames or position not resetting to zero.

## C. Audio and recipient verification

- [ ] Confirm the service applies the configured 20% player-volume cap and the selected video's audio is captured by WhatsApp.
- [ ] During a two-device call, confirm the recipient hears the video without it overpowering call audio.
- [ ] Check for echo at both ends with the phone speaker active; repeat with headphones to distinguish acoustic feedback from duplicated digital audio.
- [ ] Confirm the recipient sees moving video frames, not a black or frozen surface, throughout the share session.
- [ ] Record device volume, WhatsApp call route, and recipient-side audio/video observations.

## D. Activity, service and process resilience

- [ ] Return to WhatsApp and reselect VideoShare; confirm playback restarts from 0:00.
- [ ] Switch away from VideoShare or dismiss it from Recents; confirm playback pauses and rewinds to 0:00 while the selected item and capture surface remain available.
- [ ] Reopen VideoShare; confirm the selected video is still available and the foreground-return behavior is consistent.
- [ ] With a test build and controlled conditions, test Activity recreation and service/process death separately. Record whether Android restarts the media service automatically or whether an app relaunch is required.
- [ ] Confirm a missing/unreadable media URI does not repeatedly auto-resume in a crash loop.
- [ ] Confirm Android Back clears the selected video and returns to **Choose video**.

## E. Xiaomi power-management settings and duration

- [ ] Set VideoShare battery usage to **No restrictions**.
- [ ] Enable VideoShare Background autostart if the toggle is available.
- [ ] Lock VideoShare in Recents if supported.
- [ ] Confirm Battery Saver and Ultra Battery Saver are off.
- [ ] Run a 30-minute WhatsApp sharing session.
- [ ] Run a 60-minute WhatsApp sharing session.
- [ ] Record black/frozen frames, pauses, audio interruption, app restarts, thermal throttling or call disconnection.

## F. Additional lifecycle and negative checks

- [ ] Select a different video and repeat the background/foreground handoff.
- [ ] Confirm opening VideoShare manually does not create duplicate players or duplicate playback starts.
- [ ] Explicitly stop VideoShare through Android's Active apps control and confirm the documented Android limitation rather than expecting playback to continue after an explicit stop.
- [ ] Relaunch VideoShare after an explicit stop and confirm selected-video recovery behavior.
- [ ] The boot-aware expiry policy for the separate delayed-start state is covered by automated unit tests. It is not an ordinary step in the current app-sharing flow and is not a user-facing setting to toggle manually.

## Evidence required for acceptance

- APK SHA-256, version and CI build run.
- Screenshot/video evidence showing the selected video paused at the beginning when VideoShare is backgrounded.
- Second-device evidence of WhatsApp one-app selection and recipient playback.
- Timing evidence from foreground return to first moving frame (record the observation; there is no fixed three-second target in the current app-sharing path).
- Repeated handoff and loop test evidence.
- Results of Recents, Activity recreation, service restart and long-duration tests.
- HyperOS battery/autostart settings evidence.
- Device model, HyperOS build, WhatsApp version, APK version and test date.

A source-code review or successful emulator build alone does not satisfy these device-level acceptance tests.
