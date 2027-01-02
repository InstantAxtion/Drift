# Drift Player

[Download Drift Player](https://github.com/InstantAxtion/Drift/raw/refs/heads/downloads/DriftPlayer.apk) · [Download Drift Player Timer](https://github.com/InstantAxtion/Drift/raw/refs/heads/downloads/Drift.apk) · [All releases](https://github.com/InstantAxtion/Drift/releases)

Choose an external video player for Stremio on Android 8 or later. Both editions use the blue wave icon. You can download either APK without a GitHub account.

- **Drift Player** includes screen-off audio, picture-in-picture, downloads, saved progress, playback during calls and manual updates. It omits the timer, alarms, check-ins and Discord notification listener.
- **Drift Player Timer** includes the repeating timer and check-ins alongside the same player.

You can install both. Each has its own history, preferences and update connection. If your timer edition still appears as **Drift** in Android or Stremio, it is the same app. The name changes when you install the renamed release.

## Play a video

1. Open the APK on your phone and select **Install**. If Android prompts you, allow installation from the app you used to open this APK. You can turn that permission off after installing.
2. In Stremio, select the external player option in playback settings, or use the external player button while watching. Choose **Drift Player** for playback only or **Drift Player Timer** for playback with timers. If a different player opens automatically, clear that app’s defaults in Android settings.
3. Go Home for picture-in-picture on supported phones. You can also tap the small window icon in the player. To enable the Android permission, look under **Settings → Apps → Special app access → Picture-in-picture** and select your edition.
4. Lock the phone to keep listening. Android media controls let you pause and resume. Back or the back arrow closes playback. If the stream comes from Stremio’s local server, leave Stremio running.

Tap **Full screen** to rotate into landscape and fill the display. Once you’ve held the phone sideways, turn it upright to leave full screen automatically. You can also tap the full-screen button again. The picture keeps its proportions, so the edges may be cropped. Tap **Fit video** to see the whole picture or **Fill screen** to return to the crop. Picture-in-picture always shows the complete frame.

To seek, drag sideways on the timeline. A tap or a swipe up toward the Android navigation controls leaves your position alone. The ten-second skip buttons still work. **Control feedback** adds a short animation and light haptic feedback to playback actions where supported. A brief **Resumed at** message confirms the restored position.

**Skip intro** and **Skip credits** appear on seekable videos with recognized chapter names and times in the first MiB of MKV or MP4 metadata. Drift reads the existing stream and makes no additional requests for these markers. If another chapter follows the credits, skipping stops at that chapter.

Open the **Settings** gear for playback, help and app updates. Battery saver and Season pack autoplay start off. The other playback switches start on. **Play during calls** allows audio to mix with other apps and keeps Drift Player from pausing itself on audio focus loss. The phone, a Bluetooth headset, or the call app can still mute or interrupt media. Headphone disconnection pauses playback to avoid unexpected speaker audio.

## Smoother streaming

Both editions adjust buffering automatically for on-demand videos with a known length. Drift Player can start with half a second of video when data is arriving quickly. Slower streams keep the usual one-second target. After a stall, Drift Player aims to collect 3.5 seconds before resuming. If playback stalls again within a minute, the target grows to 5 seconds and then 7 seconds. This trades longer individual waits for fewer stops. A stable minute resets the target.

For adaptive HLS and DASH sources, Drift leaves bandwidth available for fluctuations, drops quality early when delivery slows and waits for the buffer to recover before upgrading. For an interrupted HTTP transfer, the player can retry up to eight times and continue from the missing bytes on servers that support ranges. Expired links may still need to be reopened in Stremio.

On an unmetered connection, Drift Player can read up to about 90 seconds ahead when memory allows. A consistently fast stream can stop around 65 seconds. Metered connections and low-RAM phones keep the usual 50-second target. Reading ahead can use more data if you leave early. No extra copy of the video is saved on disk. Live streams and local files keep the original buffering rules.

Drift Player starts work after Stremio hands over the stream. If a connection stays slower than the video requires, a smaller file or lower bitrate can help. See the [streaming test results](performance/README.md) for measured startup times and simulated slowdowns.

## Watched episodes in Stremio

Start the episode **from Stremio** and choose either edition as the external player. When playback ends, Drift Player closes the player and sends Stremio a result for the episode it opened. If Drift played several episodes automatically, Stremio can only receive the first episode’s result. Later episodes may still need a manual watched checkmark. This also works if the player is in picture-in-picture or the screen is off and playback is still running. Stremio may process the result when you return to it.

Drift reports completion at the end of a video or when you leave a ready, finite Stremio video at **90%** of its runtime or later. This applies to **Next episode** and Back. Passing that point never interrupts playback. If you return through the notification while the original Stremio window is still running, Drift routes the result through that window. The **Watched result sent to Stremio** message confirms that Drift returned the Android result. Stremio controls the watched checkmark and stream selection.

An earlier exit saves your place in Drift Player. The player ordinarily sends the position and duration to the caller as well. Stremio for Android 2.3.2 can mistake a partial result for a watched episode. When the player identifies that version it keeps partial progress locally instead. Start the same episode from Stremio again to resume and report completion.

The result belongs to the original Android playback request. Opening a downloaded file, pasting a link or starting a separate session from Drift Player cannot update Stremio on its own. Force-closing either app can break the connection. Drift Player needs no Stremio login or library access.

## Next episode

Leave **Settings → Playback → Next episode** and **Screen-off playback** on. Play an episode from Stremio and tap the video to see the controls.

- **Auto · Next episode** means Drift has queued a playable file. It can continue while the phone is locked or the video is in picture-in-picture. Tap the button to skip the credits.
- **Next episode** without Auto sends you back to Stremio. Stremio for Android 2.3.2 handles a completed result by marking the episode watched and checking for the next episode. Drift lets that happen without sending a competing link. For other handoffs, Drift asks Stremio to play the specific next episode. You may still need to select a stream. Drift never opens another app over the lock screen.
- When a next episode is available on screen, **Play now** skips the 10-second wait. **Cancel** or Back dismisses the prompt. Turn off **Up next countdown** in Settings for immediate playback. Queued episodes can still continue immediately with the phone locked or in picture-in-picture.
- **Back** outside the prompt closes playback.

Drift checks this edition’s completed **Downloads** first. Save consecutive episodes using names like `North Shore S01E04.mkv` and `North Shore S01E05.mkv`. A single exact match for the same series, year and season works from either a recognized Stremio stream or another Drift download. Starting from Downloads needs no network lookup.

### Optional season pack autoplay

Stremio for Android sends a single video link. It does not hand off your add-on settings or a playlist. You can turn on **Settings → Playback → Season pack autoplay** in either edition. It is off by default and requires no separate TorBox connection.

**Transfer limit warning** — When your TorBox account is at its active transfer limit, Torrentio may stop or remove another transfer. Only enable this option if that is acceptable.

For a supported Torrentio TorBox link, Drift checks the next episode ID against Torrentio’s public list. It will only use the same provider and pack with a matching filename and a verified file index. The private portion of your playback URL stays on the original playback route. Direct CDN links, individual episode releases, missing metadata, blocked sites and expired links can prevent autoplay.

Drift uses the show name or IMDb ID to check Stremio’s public Cinemeta catalog. It sends no stream links, credentials or playback positions to Cinemeta or to the public episode search. Turn off **Next episode** to stop these searches and clear any queued video without stopping the current episode.

## Continue watching

After playing an episode, return to the player’s home screen and tap **Resume**. The card shows the most recent unfinished video and its position. It reconnects to a running player, or reopens the saved link when playback has closed. **Open Stremio** is still available for choosing a different video.

By default, Drift Player saves your position every two seconds during playback and when you seek, pause, close a video or leave the player. It keeps the last 50 unfinished positions and the most recent replay link in private storage on this phone. These local bookmarks help Resume work even when Stremio supplies an older position. They are separate from the watched list in your Stremio account. Removing the old Clear watch history button leaves both sets of data intact. The timer runs independently.

When Stremio sends an older timestamp for an episode the player recognizes, the player uses the locally saved position. The first handoff after upgrading can only use the position supplied by Stremio. Versions 2.3 and earlier did not keep local watch history.

A provider may expire a stream link, a local Stremio server may stop, or Android may revoke access to a file. Reopen the same episode from its source if needed. Drift Player can match refreshed links by a stable address, a file selector, or a recognizable show name and season and episode number. If a provider changes both the address and identifying information, the exact match may be unavailable. Seeking requires a seekable stream.

## Battery use

For seekable videos with playable audio, Drift Player turns off the video track when the player is hidden or the phone screen is off. It restores the picture when you return. Visible picture-in-picture keeps the video track. Live, unseekable and silent videos keep their existing tracks. Android can use hardware audio offload where supported. Local files use the local playback wake mode.

The optional **Battery saver** setting prefers up to 720p when multiple video tracks are available, limits read-ahead to about 50 seconds and changes the background position update interval from two seconds to six seconds. Drift Player saves a full bookmark on events such as pause, seek and close. Hidden timer controls stop refreshing while Android continues to deliver reminders and show the countdown.

## Use the repeating timer in Drift Player Timer

These timer and call alert settings apply only to **Drift Player Timer**.

- **Timer only** works on its own. Pick **Vibrate only** or **Ring + vibrate**, then tap **Start timer**.
- **Player + timer** opens automatically from Stremio. Tap the video, then **Timer off** to choose a mode and turn it on. Leave it off for uninterrupted playback.
- Allow notifications so the countdown and **Pause**, **Resume** and **Stop** controls are available outside the app. If Android asks for **Alarms and reminders**, grant it for precise timing.
- Each 12-minute countdown ends with five strong pulses lasting about three seconds. The timer continues after you close a video or leave Stremio. Opening another episode shows the same countdown. Pausing the timer freezes the remaining time, and stopping it clears the countdown. Restart the timer after rebooting the phone.
- **Check-ins at :28 and :58** starts enabled. While the timer runs, check-ins follow local time, for example 8:58, 9:28, then 9:58. Android may show the next check-in as an upcoming alarm. Pause or stop the timer to suspend both schedules. You can also turn off just the check-ins.
- With **Ring + vibrate**, check-ins play a distinct ring followed by “Hunter, it’s time to check in.” The recording works offline. **Vibrate only** keeps both reminders silent and gives check-ins a longer vibration pattern.
- Regular alerts follow the time you pressed **Start timer**. Check-ins leave the countdown running. If you start at 8:58, regular alerts ring at 9:10 and 9:22. The 9:28 check-in leaves six minutes on the clock. At 9:30, four minutes remain. The next regular alerts ring at 9:34 and 9:46.
- If a regular alert falls in the same clock minute as a check-in, you get only the check-in. In the example above, the 9:58 check-in covers that regular alert. The next regular alert rings at 10:10. Alerts in different minutes stay separate.
- Both reminders briefly pause a playing video and resume it afterward. A paused video stays paused.

### Test the sound

Connect your earbuds, set a comfortable **media volume**, then open **Timer only → Test alert**. This previews a check-in when enabled, or the regular alert otherwise. Testing leaves the countdown unchanged.

Drift Player Timer requests maximum vibration amplitude. Sound uses Android’s media route to avoid mirroring alarms to the speaker. The app prefers connected Bluetooth audio. If no Bluetooth output is detected, the normal media output, including the phone speaker, can play the alert. If Android reports a Bluetooth connection but routes audio to the speaker, the app mutes the conflicting output.

### Alerts on calls

The Android status bar stays visible over the player so you can get back to a call. The countdown uses a quiet, ongoing notification and keeps its start time across updates. Drift does not dismiss Phone app notifications. Android controls whether a call appears as a banner, a chip or a notification in the shade.

**Vibrate only** stays silent. In **Ring + vibrate**, the regular ring and spoken check-in both follow the same rules.

| Android call status | Alert sound |
| --- | --- |
| No detected call | Full track gain |
| System microphone muted on a call or Discord mic muted | 50% gain |
| Confirmed unmuted phone or Discord call | Vibration only |
| Call detected but mute uncertain | 25% gain |

Drift Player Timer checks Android’s public call mode and voice audio signals during an alert. This includes internet calls such as Discord, WhatsApp and WeChat when Android reports them. Their in-app mute buttons can stay private even when Android reports an open system microphone. In that case the app uses 25%. An undetected call can still receive a normal alert. The app never records microphone audio or adjusts the phone’s system volume. Actual sound and vibration depend on the phone, call app and Do Not Disturb settings.

### Discord call alerts

1. In Drift Player Timer, open **Settings → Discord call alerts → Open settings**. For optional Discord mute detection, grant **Drift Player Timer · Discord call alerts** notification access. You can revoke access in the same place.
2. Keep Discord’s ongoing voice notification enabled. Join a call and return to Drift Player Timer’s Settings. The Discord row shows the mic status that the app can detect. Toggle your mic in Discord to check both states.
3. In **Timer only**, select **Ring + vibrate** and tap **Test alert** at a comfortable media volume. The preview, repeating alarm and spoken check-in all use the same rules.

Android notification access can expose notifications from other apps. Drift Player Timer filters for Discord’s ongoing calls on this device. It checks call metadata and buttons, ignores message text and never operates the buttons. The status stays in memory and clears when the notification disappears or the listener disconnects.

An **Unmute** action means the mic is muted. **Mute** means it is open. Drift Player Timer recognizes Android’s mute action identifiers and common English button labels. Some Discord versions or languages may hide those controls. A detected call with unclear mic status gets 25%. Without notification access, the app still uses Android’s call signals.

### Countdown notification

The large countdown is the main part of the notification. Expand it to see the alert mode and controls. Drift Player Timer turns off the app icon badge for the running and paused countdown. Other notification categories keep their own badge settings.

While the timer runs, a separate Android foreground service keeps the countdown visible when you close a video or swipe the app away. Android ticks the clock. The service holds no wake lock and stops when you pause or stop the timer.

Drift Player Timer restores the countdown from its saved deadline after an update. If the notification disappears, reopening the app also checks for it without restarting the timer. Allow notifications for Drift Player Timer and the **12-minute timer** channel. Android can hide notifications when you force stop the app or restrict its background activity.

The timer follows elapsed time through screen lock. Android can delay delivery under power restrictions. The app skips missed repeats and keeps future alerts on the same 12-minute schedule. Check-ins stay on local clock time.

## What’s changed

Open **Settings → What’s changed** to read the notes for your installed version. Scroll down for earlier releases that changed your edition. The notes work offline and opening them never checks for updates.

## Check for an update

Open **Settings → App updates → Check for new update**. Checks run only when requested. Each edition verifies its own download, package ID and signature. To add the other edition, use its download link above.

The APK links above are public. To set up the built-in updater on a phone that asks for GitHub access, follow these steps once.

1. Tap **Create GitHub token**. On GitHub, choose **Only select repositories** and select **InstantAxtion/Drift**. Under **Repository permissions**, set **Contents** to **Read-only**. GitHub also grants read access to metadata. Choose an expiration and generate the fine-grained token.
2. Copy it into the app on your phone and tap **Check for new update**. Keep it out of chat. Drift Player verifies access and saves the token encrypted with Android Keystore on this phone. Only GitHub’s API receives the token.
3. If prompted, tap **Allow installs** and enable **Allow from this source** for your edition. Allow notifications if you want to see requests for installation approval after leaving this screen.

When you request a check, Drift Player downloads any newer stable release and verifies its SHA-256 checksum, package name, version and signing certificate. Downloads can use mobile data. Starting with version 2.7, you can leave your video open. Drift Player saves playback progress and timer state before starting installation. Android may ask for approval and stops playback when it replaces the app. Reopen your edition and tap **Resume** to continue a saved video. A previously downloaded update can also be installed from this screen without checking again.

**Disconnect GitHub** clears local update access. To renew an expired token, disconnect and repeat setup. To revoke the token itself, delete it from your GitHub account.

## Save an episode

While a direct video is playing, tap the picture, then the download arrow. Confirm the name and tap **Download**. Drift Player requests the whole file from the beginning through Android Download Manager. Wi-Fi only is selected by default. Streaming while downloading can use extra bandwidth.

Open **Downloads** on the home screen to check progress or play completed videos. New videos go to **Downloads/Drift Player** or **Downloads/Drift Player Timer**. Files saved by earlier timer releases stay in **Downloads/Drift**. Use **Open file** to play a video saved by the other edition, TorBox or another app. Only save videos you have permission to download.

A direct file URL must stay active until the transfer finishes. Live streams, HLS and DASH playlists, protected video, and links requiring additional authentication may be unavailable for download. Playback depends on device codec support. Keep private links confidential. The system download service receives the URL for each download you confirm.

## When a network blocks streaming

Drift Player receives a link after Stremio finds a stream. It cannot load a blocked catalog or change a network’s policies. To watch without Wi-Fi or mobile data, save a permitted video at home, check that it plays from **Downloads** in airplane mode, then take it with you. A TorBox dashboard or sign-in page is not a direct video URL.

## Build and test

Use JDK 17 and the Android SDK for API 35 with Build Tools 35.0.0. Set ANDROID_HOME or create local.properties. Run the following from the project root.

```sh
./gradlew :app:testPlayerOnlyDebugUnitTest :app:lintPlayerOnlyDebug :app:assemblePlayerOnlyRelease
./gradlew :app:testStandardDebugUnitTest :app:lintStandardDebug :app:assembleStandardRelease
```

Unsigned APKs are under `app/build/outputs/apk/<flavor>/release`. Sign both with the original private Android signing key using apksigner. Keep that key and its password outside Git. Debug builds use a different signing key.

**Drift Player** (`playerOnly`) uses `app.drift.player.solo` and ships as `DriftPlayer.apk`. **Drift Player Timer** (`standard`) keeps `app.drift.player` and ships as `Drift.apk`. Publish both packages and their matching `.sha256` files on the downloads branch. Include links pinned to that download commit in the GitHub release so existing installations can find the matching update.
