# Drift Player 2.12 streaming tests

Both editions share the same Media3 1.7.1 playback service. These checks compare its new loading policy with the stock DefaultLoadControl used in 2.11.

## Local HTTP playback

We served a synthetic 3.97 Mbps H.264 MP4 over a throttled loopback HTTP connection to ExoPlayer. We measured wall time from the server beginning to send the video body to the player's first STATE_READY event. The playerOnly debug variant ran under Robolectric on Android API 33 with a headless video renderer. We ran two batches. Each began with one warm-up per version at 8 Mbps, followed by five alternating runs per version at each rate.

| Connection | 2.11 samples in ms | 2.12 samples in ms | Median change |
| --- | --- | --- | --- |
| 8 Mbps | 495, 496, 488, 489, 493 | 268, 280, 277, 266, 269 | 493 → 269 ms |
| 4 Mbps | 975, 969, 973, 978, 971 | 975, 982, 973, 971, 978 | 973 → 975 ms |

| Repeat | 2.11 samples in ms | 2.12 samples in ms | Median change |
| --- | --- | --- | --- |
| 8 Mbps | 496, 484, 495, 487, 490 | 268, 267, 277, 275, 277 | 490 → 275 ms |
| 4 Mbps | 978, 969, 969, 976, 993 | 977, 973, 967, 975, 977 | 976 → 975 ms |

The stronger connection reached the new threshold sooner. At 4 Mbps the medians were within 2 ms. This measures initial buffering in a controlled environment. Stremio source discovery, TorBox response time, internet routing, phone decoding and display time are outside this test. Timing varies between runs.

## Simulated link slowdown

[StreamBufferTest](../app/src/test/java/app/drift/player/StreamBufferTest.java) drives both Media3 loading policies in 20 ms steps for 210 seconds of simulated time. It models a 4 Mbps video, a 256 MiB heap, an unmetered network, and uninterrupted delivery at the specified rate. The model assumes enough memory for the reserve. It excludes connection errors and decoder delays.

| Simulated connection | 2.11 stalls | 2.12 stalls |
| --- | ---: | ---: |
| 8 Mbps, dropping to 1 Mbps from second 100 to 180 | 2 | 0 |
| Constant 3 Mbps | 20 | 11 |
| Constant 4, 5 or 12 Mbps | 0 | 0 |

In the slowdown test the buffer peaked at 50 seconds in 2.11 and 90 seconds in 2.12. At a constant 3 Mbps, playback still spent roughly a quarter of the run waiting for data. Fewer interruptions can mean a longer individual wait while the buffer refills. A lower bitrate is a better fit for a continuously slow connection.

## Reproduce

Run from the repository root with the Android build prerequisites and FFmpeg with libx264. The benchmark binds an ephemeral loopback port for each trial. The video stays in the ignored build directory.

```sh
mkdir -p app/build/tmp/stream-benchmark
ffmpeg -n -f lavfi -i testsrc2=duration=8:size=640x360:rate=25 -an -c:v libx264 -preset ultrafast -b:v 4M -minrate 4M -maxrate 4M -bufsize 4M -x264-params nal-hrd=cbr:force-cfr=1 -movflags +faststart app/build/tmp/stream-benchmark/clip.mp4
./gradlew -I performance/bench.init.gradle :app:testPlayerOnlyDebugUnitTest --tests '*NetworkBench' --tests '*StreamBufferTest' --rerun-tasks
```

The HTTP benchmark is in [NetworkBench.java](NetworkBench.java). Read the printed samples in `app/build/test-results/testPlayerOnlyDebugUnitTest/TEST-app.drift.player.NetworkBench.xml` and the simulation output in the adjacent `TEST-app.drift.player.StreamBufferTest.xml`.
