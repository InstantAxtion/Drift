# Drift Player streaming tests

## Version 2.25 · weak connections

Both editions use the same playback service. The tests below run in Robolectric with Media3. They do not measure phone battery use, a production TorBox endpoint or a carrier network.

[StreamBufferTest](../app/src/test/java/app/drift/player/StreamBufferTest.java) models a fixed 4 Mbps file delivered at 3 Mbps, with 20 ms steps and enough memory for the reserve. At this speed neither version qualifies for fast startup. The previous policy refilled to 3.5 seconds after each stall. The new policy increases that target to 5 and then 7 seconds after repeated stalls.

| Simulation | 2.24 pauses | 2.25 pauses | 2.24 waiting | 2.25 waiting |
| --- | ---: | ---: | ---: | ---: |
| First 210 seconds of wall time | 11 | 7 | 51.26 s | 57.92 s |
| Complete 180-second video | 13 | 8 | 60.58 s | 60.94 s |

Startup took 1.34 seconds in both versions. Waiting excludes startup. The fixed observation window can end while the player is building a reserve. Over the entire clip there were five fewer interruptions with similar total waiting. A smaller fixed file is a better option when the connection stays too slow.

- A second simulation of the same bitrate on unmetered Wi-Fi started at 8 Mbps. Delivery fell to 1 Mbps from second 100 through second 180. The reserve reached 90 seconds before the dip and playback continued with zero stalls.
- With a synthetic bandwidth estimate falling from 8 Mbps to 1 Mbps and 31 seconds of video buffered, the real Media3 track selector moved from a 4 Mbps rendition to 500 kbps. Once the estimate recovered, it stayed low with a 12-second reserve and upgraded at 16 seconds. This requires multiple renditions.
- [EpisodeQueueTest](../app/src/test/java/app/drift/player/EpisodeQueueTest.java) serves a six-second synthetic WAV over loopback HTTP to ExoPlayer. The server deliberately closes a declared-length response halfway through, responds with HTTP 503 to the first retry, then accepts a range request. Both retries use the same nonzero byte offset. Playback reaches 6000 ms without a manual restart.
- In a separate local run, we repeated the dropout with a six-second H.264 MP4 (640×360, 25 fps, no B-frames). The connection closed at byte 1,480,399 inside the sample starting at 3.04 seconds. The player retried at byte 1,480,399 twice, then reached 6000 ms. A headless renderer received all 150 samples at 40 ms intervals with no gaps or duplicates. This verifies delivery through the demuxer. Hardware decoding and screen rendering still depend on the phone.

Run the current checks with `./gradlew :app:testStandardDebugUnitTest --tests '*StreamBufferTest' --tests '*EpisodeQueueTest' --tests '*ChapterIndexTest'`. The older benchmarks below record historical results.

## Version 2.12 streaming tests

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
