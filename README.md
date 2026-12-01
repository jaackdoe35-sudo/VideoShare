# VideoShare

## Purpose

VideoShare is a simple Android video player made for one specific task: **play a video selected by the phone owner so that the video can be shown to another person through WhatsApp screen sharing.**

The app is not intended to be a general-purpose media centre, video editor, call interface, or AI creation suite. Its job is to prepare one selected video, present it without distractions, and start playback automatically at the right point in the WhatsApp sharing workflow.

## The experience VideoShare must provide

### 1. Select a video

When VideoShare opens and no video has been selected, the only app interface should be a single **Choose video** action. The user selects a video available on the Android device through the system file picker.

### 2. Prepare a completely blank screen

As soon as a video has been selected, VideoShare prepares it and displays a full-screen black screen.

While waiting:
- The display must be entirely black.
- No buttons, playback controls, menus, titles, logos, timers, status messages, call graphics, or other app interface elements should appear over the video area.
- The video must remain paused.
- The black screen must remain in place until the video is actually ready to show its first frame.

The black screen is intentional. It gives the WhatsApp share a clean starting image instead of exposing the file picker, player controls, or an unwanted frame from the video.

### 3. Start the WhatsApp screen-sharing session

The user switches to WhatsApp, starts or joins a call, and starts WhatsApp's **Share screen** function.

VideoShare does not start the call or operate WhatsApp's controls. The user remains in control of the WhatsApp call and sharing session.

### 4. Return to VideoShare and start automatically

After screen sharing has been started, the user returns to VideoShare. Returning VideoShare to the foreground is the playback trigger.

VideoShare then:
1. Keeps the display black for a **three-second delay**.
2. Starts the selected video automatically from the beginning.
3. Removes the black standby cover only when the first video frame has been rendered.
4. Plays the video full-screen, without app controls or decorative overlays.
5. Repeats the video continuously until the user leaves or stops the app.

The intended result is that the person watching the WhatsApp screen share first sees a blank black screen, followed by the selected video after the short delay.

### 5. Choose another video

The Android Back action returns the app to its initial selection screen. The user can then choose a different video and repeat the same process.

## Core requirements and acceptance criteria

A working release must demonstrate all of the following on the target Android phone:

- A video can be selected from the device using Android's file picker.
- After selection, the player is prepared but does not start playing.
- The player screen is completely black before the delayed start.
- The playback screen contains no visible app interface or controls.
- Starting WhatsApp screen sharing and returning to VideoShare triggers the three-second delay.
- Playback begins automatically from the beginning after the delay.
- The black screen remains visible until the first video frame is ready.
- The video is visible in the WhatsApp screen share.
- Playback continues smoothly and loops without requiring another tap.
- The user can return to video selection and choose a different file.

A successful APK build alone does not prove these behaviours. They must be checked during an actual WhatsApp call and screen-sharing session on the target phone.

## What VideoShare does not do

VideoShare is deliberately limited in scope. It does not:
- Create, answer, or manage WhatsApp calls.
- Control WhatsApp's microphone, camera, speaker, or call interface.
- Pretend to be WhatsApp or display a fake call interface.
- Modify WhatsApp or bypass Android's screen-capture consent, privacy indicators, or app restrictions.
- Guarantee that WhatsApp or every Android device exposes the same screen-sharing options.
- Edit the selected video or generate new video content.
- Add watermarks, captions, playback buttons, or branding over the shared video.

## Android screen-sharing limitation

WhatsApp and Android control the screen-sharing session. VideoShare cannot directly read the exact moment WhatsApp starts sharing. The current implementation therefore uses VideoShare returning to the foreground as the trigger for the three-second delay.

The intended order is: **start screen sharing in WhatsApp, then return to VideoShare.** Android version, device manufacturer, WhatsApp version, and the selected sharing mode can affect how the app moves between the foreground and background. If VideoShare is not returned to the foreground, its delayed-start trigger cannot run. This is why the full workflow must be tested on the actual phone.

## Build and release status

The repository contains a GitHub Actions workflow for building and checking a debug APK. A successful build verifies that an APK was produced and packaged; it does not verify WhatsApp capture, the black-screen delay, playback smoothness, or looping.

Those user-visible behaviours remain release acceptance tests and must be confirmed on a real Android device before the app is considered ready.
