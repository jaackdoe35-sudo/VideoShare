# Xiaomi / HyperOS background settings for VideoShare

These settings reduce Xiaomi battery management's likelihood of interrupting an active VideoShare session. Menu labels and availability vary by HyperOS release and device region.

## 1. Set VideoShare battery usage to No restrictions

1. Open **Settings**.
2. Open **Apps** or **Manage apps**.
3. Select **VideoShare**.
4. Open **Battery saver**, **Power** or the battery-management page.
5. Choose **No restrictions**.

On some Xiaomi releases, the per-app battery page is available under **Settings → Battery → select the app → No restrictions**.

## 2. Enable Background autostart

1. Open **Settings**.
2. Go to **Apps → Permissions → Background autostart**.
3. Enable **VideoShare**, if it is listed.

Some HyperOS versions expose the toggle from **Settings → Apps → Manage apps → VideoShare → Background autostart**.

## 3. Lock VideoShare in Recents, if available

1. Open VideoShare once.
2. Open the system **Recents** screen.
3. Long-press the VideoShare app card or open its app-card menu.
4. Tap the lock icon, if this option is available.

On some Xiaomi releases the same option is under **Security → Settings → Boost speed → Lock apps**.

This lock is intended to prevent accidental clearing from Recents. It is not a guarantee against operating-system process termination.

## 4. During a WhatsApp sharing session

- Keep Battery Saver and Ultra Battery Saver turned off.
- Avoid using **Clear all** in Recents.
- Keep the phone sufficiently charged; video decoding and screen sharing use significant power.
- Do not use Android's explicit **Stop** control for VideoShare while playback is required.

## Limits

These settings improve background eligibility but cannot override Android's explicit Stop command, a force-stop, severe memory pressure, thermal shutdown, a system update or hardware/codec failure.

Xiaomi reference material:
- [Background autostart for apps](https://www.mi.com/global/support/faq/details/KA-497677/)
- [No restrictions for app battery usage](https://www.mi.com/global/support/faq/details/KA-538010/)
- [Background App lock on Redmi Note 14 Pro](https://www.mi.com/global/support/faq/details/KA-535435/)

The exact options on the Redmi Note 14 4G should be checked on the installed HyperOS version.
