# FireRobot Android V0.4.0 – Multi-target + Gesture Reliability + Tech Cover

Target device: Samsung Galaxy M12, Android 13, ARM64. This package is an experimental source build; it has not yet been compiled by Android Gradle or tested on the physical phone in this environment.

## What's new in V0.4.0

- **Three target classes can trigger aiming:** fire, orange cat, and gray cat.
- Fire and orange cat use separate HSV hue bands based on the supplied mobile color samples.
- Gray cat uses a low-saturation/medium-value mask, then geometric filters. Gray is especially ambiguous and may still match gray scenery.
- Morphological open/close filtering removes some isolated noise and joins small fragmented regions.
- Candidate contours are filtered by area, bounding-box size, aspect ratio, fill ratio, and playable-screen region.
- The selected candidate must remain spatially consistent for at least three analyzed frames.
- Target disappearance for eight frames rearms the next target.
- A single completed gesture is sent per detected target. A cancelled/rejected gesture may be retried once; overlapping gestures are blocked.
- Gesture completion/cancellation callbacks are handled separately from game success. The app does not claim that a completed Android gesture means the target was hit.
- Touch input uses Android's official AccessibilityService `dispatchGesture()` API. The end of the stroke releases the touch. A service-side in-flight guard prevents concurrent gestures from cancelling one another.
- The estimated start point remains the supplied nozzle estimate (20.4% width, 90% height). The endpoint is the selected target center mapped back to screen pixels.
- A new dark cyber-tech FIRE ROBOT cover is used on the start screen and as the launcher icon.

## Detection limitations

This is a hand-tuned HSV/contour detector, not a trained object-detection model. Orange scenery can resemble an orange cat; gray windows, walls, branches, and interface elements can resemble a gray cat. The geometry and temporal filters reduce false positives but cannot eliminate them. Candidate thresholds must be tuned from actual Galaxy M12 frames. Cat colors and target scale can change with animation, compression, and display brightness.

The game is assumed to accept a drag from the estimated nozzle position to the target center as its aim/fire control. That control mapping has not been verified. Android reports whether the gesture was dispatched/completed/cancelled, not whether the game registered a hit. Begin testing with auto-fire switched off, inspect the detected candidates/status, then enable it only for a safe test.

## GitHub build

1. Extract this ZIP.
2. Upload the **contents** of the `FireRobot-Android` folder to the root of your existing GitHub repository, replacing the older project files.
3. Open **Actions** and run the Android build workflow (or push to `main`/`master`).
4. Download the APK artifact only after the workflow completes successfully.

## First run

1. Install the debug APK and open FireRobot.
2. Grant overlay permission when prompted.
3. Enable FireRobot Accessibility in Android Settings.
4. Allow screen capture when Android asks.
5. Open the game yourself. Tap the floating FR control to start/pause analysis; long-press it to end the session.
6. Keep automatic fire disabled for the first visual check. If candidate labels/positions look correct, enable auto-fire for a short test.
7. Stop immediately if gestures land at unexpected coordinates or the game reacts incorrectly.

## Device/performance notes

- One MediaProjection/ImageReader capture surface.
- Capture is downscaled to a maximum height of 800 px and analysis is throttled to at most 8 FPS.
- System bars are cropped from the analyzed frame and mapped back to display coordinates.
- MediaProjection may be blocked by secure/protected content in some apps.
- Android Gradle build and physical-device behavior must be verified by GitHub Actions and a real Galaxy M12 test before treating this version as reliable.
