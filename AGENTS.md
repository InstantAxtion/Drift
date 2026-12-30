# Drift releases

The owner wants a GitHub APK download link after each app update. For a new release, increase the Android version code and version name, run tests and lint, build the release APK and sign it with the same private key. Verify the signature and the uploaded APK. Keep private signing material out of Git and release assets.

The original certificate SHA-256 fingerprint is `2b8cc65b901347c43f8d2c35f84c78ffa3d7ecc44f9812f3999986624605d44e`. The release key is stored outside the repository in the original cloud workspace. If unavailable, recover that signer before releasing an in-place upgrade.

Publish `Drift.apk` and its checksum on the downloads branch. Link the exact download commit in the matching GitHub release and include [Download Drift](https://github.com/InstantAxtion/Drift/raw/refs/heads/downloads/Drift.apk) in the reply after confirming it is live.
