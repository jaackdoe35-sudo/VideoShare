# VideoShare device acceptance tests

Run these tests on the actual Redmi Note 14 4G with the installed WhatsApp and HyperOS versions. Record the OS build, WhatsApp version, APK version and test date with the evidence.

## A. Selection and standby

- [ ] Launch VideoShare with no previously selected video.
- [ ] Confirm the only app control is **Choose video**.
- [ ] Select a video from local device storage.
- [ ] Confirm the display becomes completely black.
- [ ] Confirm no player controls, title, timer, menu or status text appears.
- [ ] Confirm playback remains paused behind the black screen while VideoShare is in the background.
- [ ] Close and reopen VideoShare; confirm the selected video is restored if its URI grant is still valid.

## B. WhatsApp single-app handoff

- [ ] Start or join a WhatsApp video call with a second device/account.
- [ ] Start **Share screen → Share one app**.
- [ ] Select VideoShare.
- [ ] Confirm Android brings VideoShare to the foreground.
- [ ] Confirm VideoShare starts playback automatically after returning to the foreground.
- [ ] Measure the delay from VideoShare's foreground return to playback; target is three seconds.
- [ ] Confirm no tap or other manual input is required.
- [ ] Confirm the black cover remains until the first actual video frame is rendered.
- [ ] Confirm the recipient sees the same video, not the chooser or another app.
- [ ] Confirm playback starts from the beginning and loops.

## C. Activity and service resilience

- [ ] Rotate the device if rotation is enabled; confirm the Activity reconnects without resetting playback.
- [ ] Return to WhatsApp and reselect VideoShare; confirm the playback service remains healthy.
- [ ] Swipe VideoShare from Recents during active playback; confirm media playback continues.
- [ ] Reopen VideoShare; confirm the video surface reconnects.
- [ ] With a test build and controlled conditions, simulate ordinary process death and verify service restart/resume from the saved position.
- [ ] Confirm a missing/unreadable media URI does not repeatedly auto-resume in a crash loop.

## D. Xiaomi power-management settings

- [ ] Set VideoShare battery usage to **No restrictions**.
- [ ] Enable VideoShare Background autostart if the toggle is available.
- [ ] Lock VideoShare in Recents if supported.
- [ ] Confirm Battery Saver and Ultra Battery Saver are off.
- [ ] Run a 30-minute WhatsApp sharing session.
- [ ] Run a 60-minute WhatsApp sharing session.
- [ ] Record black frames, pauses, audio interruption, app restarts, thermal throttling or call disconnection.

## E. Negative and recovery tests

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
