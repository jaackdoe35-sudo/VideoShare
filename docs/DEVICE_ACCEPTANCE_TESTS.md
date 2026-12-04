# VideoShare device acceptance tests

Run these tests on the actual Redmi Note 14 4G with the installed WhatsApp and HyperOS versions. Record the OS build, WhatsApp version, APK version and test date with the evidence.

## A. Selection and standby

- [ ] Confirm VideoShare launches in portrait orientation. Do not rotate the phone as part of this acceptance test.
- [ ] On first use, dismiss Android's system-owned **Viewing full screen** confirmation if it appears. It may be shown once when immersive mode is first enabled; it is not part of VideoShare's player UI.
- [ ] Launch VideoShare with no previously selected video.
- [ ] Confirm the only app control is **Choose video**.
- [ ] Select a video from local device storage.
- [ ] Confirm VideoShare starts a visible full-screen preview with no player controls, title, timer, menu or status text.
- [ ] Confirm the first rendered frame appears and the display does not remain black during foreground preview.
- [ ] Switch away from VideoShare; confirm preview playback stops, the player enters the idle state, the video surface detaches and the black standby cover is restored.
- [ ] Return through the WhatsApp **Share one app** picker; confirm the selected video is restored if its URI grant is still valid.

## B. WhatsApp single-app handoff

- [ ] Start or join a WhatsApp video call with a second device/account.
- [ ] Start **Share screen → Share one app**.
- [ ] Select VideoShare.
- [ ] Confirm Android brings VideoShare to the foreground.
- [ ] Confirm VideoShare starts playback automatically after returning to the foreground.
- [ ] Measure the delay from VideoShare's foreground return to playback; target is three seconds.
- [ ] Confirm no tap or other manual input is required after any first-use Android immersive confirmation has been dismissed.
- [ ] Confirm the black cover remains until the first actual video frame is rendered.
- [ ] Confirm the recipient sees the same video, not the chooser or another app.
- [ ] Confirm playback starts from the beginning and loops.

## C. Audio and recipient verification

- [ ] Confirm the service applies the 20% player-volume cap and the selected video's audio is captured by WhatsApp.
- [ ] During a two-device call, confirm the recipient hears the video without it overpowering call audio.
- [ ] Check for echo at both ends with the phone speaker active; repeat with headphones to distinguish acoustic feedback from duplicated digital audio.
- [ ] Confirm the recipient sees moving video frames, not a black or frozen surface, throughout the share session.
- [ ] Record device volume, WhatsApp call route, and recipient-side audio/video observations.

## D. Activity and service resilience

- [ ] Return to WhatsApp and reselect VideoShare; confirm the playback service remains healthy.
- [ ] Switch away from VideoShare or dismiss it from Recents; confirm preview playback stops, the player enters the idle state, the video surface detaches and the black standby cover is restored.
- [ ] Reopen VideoShare; confirm the selected video is still available and the preview restarts according to the current foreground-preview behavior.
- [ ] With a test build and controlled conditions, test both Activity recreation and service/process death. Record whether Android restarts the media service automatically or whether an app relaunch is required.
- [ ] Confirm a missing/unreadable media URI does not repeatedly auto-resume in a crash loop.

## E. Xiaomi power-management settings

- [ ] Set VideoShare battery usage to **No restrictions**.
- [ ] Enable VideoShare Background autostart if the toggle is available.
- [ ] Lock VideoShare in Recents if supported.
- [ ] Confirm Battery Saver and Ultra Battery Saver are off.
- [ ] Run a 30-minute WhatsApp sharing session.
- [ ] Run a 60-minute WhatsApp sharing session.
- [ ] Record black frames, pauses, audio interruption, app restarts, thermal throttling or call disconnection.

## F. Negative and recovery tests

- [ ] Confirm a pending handoff expires after 30 minutes and does not cause a stale automatic start.
- [ ] Confirm a foreground return during an armed pending handoff starts playback only once.
- [ ] Confirm opening VideoShare manually does not create duplicate players or duplicate playback starts.
- [ ] Confirm Back clears the selected video and returns to **Choose video**.
- [ ] Select a different video and repeat the handoff.
- [ ] Explicitly stop VideoShare through Android's Active apps control and confirm the limitation is documented rather than bypassed.
- [ ] Relaunch VideoShare after an explicit stop and confirm selected-video recovery behavior.

## Evidence required for release

- APK SHA-256 and build run.
- Screenshot of the black standby screen.
- Second-device evidence of WhatsApp one-app selection and recipient playback.
- Timing evidence for the three-second delay after the foreground return.
- Loop test evidence.
- Results of the Recents, Activity recreation, service restart and long-duration tests.
- HyperOS battery/autostart settings evidence.

A source-code review or successful APK build alone does not satisfy these device-level acceptance tests.
