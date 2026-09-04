# Baby Monitor – Two-Phone Camera Monitoring System

## 1. Project Overview

### 1.1. Purpose

Build an Android application that allows two smartphones to work together as a baby-monitoring system without requiring dedicated camera hardware.

The system consists of:

- **Camera Device**: A smartphone placed near the baby. It captures video and audio and sends the stream to the Parent Device.
- **Parent Device**: A smartphone carried by the parent. It receives and displays the video/audio stream from the Camera Device.

The application should prioritize:

1. Reliable real-time video/audio communication.
2. Simple setup and pairing.
3. Automatic reconnection.
4. Operation while the Camera Device screen is locked or the app is in the background, subject to Android OS restrictions.
5. Privacy and secure communication.
6. Low battery and network usage.
7. Clear connection/error states.

---

# 2. Target Platform

## 2.1. Initial Platform

- Android smartphones.
- Deliverable: APK/AAB.
- Recommended implementation: Native Android with Kotlin.
- Minimum Android version should be selected based on the final camera/background requirements. A practical initial target is Android 8.0+.

## 2.2. Future Platform

The architecture should not prevent future support for:

- iOS Camera Device.
- iOS Parent Device.
- Android ↔ iOS communication.
- Web-based Parent Monitor.

The communication protocol should therefore be platform-independent where practical.

---

# 3. Product Architecture

## 3.1. Device Roles

The application has two modes.

### Camera Mode

Responsibilities:

- Request camera permission.
- Request microphone permission.
- Capture video.
- Capture microphone audio.
- Encode video/audio.
- Establish connection with Parent Device.
- Send media stream.
- Show connection status.
- Keep monitoring service alive when possible.
- Detect network changes.
- Reconnect automatically.
- Allow parent device to control selected camera functions.

### Parent Mode

Responsibilities:

- Pair with a Camera Device.
- Receive video.
- Receive audio.
- Display video in real time.
- Play audio.
- Show connection status.
- Control mute/unmute.
- Control camera start/stop.
- Switch between front/rear camera when supported.
- Reconnect automatically.
- Display errors and recovery instructions.

---

# 4. Main User Flow

## 4.1. First Launch

When the application is launched for the first time:

1. Show application introduction.
2. Explain the two-device concept.
3. Ask the user to choose:
   - `Use as Camera`
   - `Use as Parent Monitor`
4. Save the selected role locally.
5. Allow the user to change role from Settings.

---

# 5. Camera Setup Flow

## 5.1. Select Camera Mode

User selects:

> Use this phone as Camera

Application requests:

- Camera permission.
- Microphone permission.
- Notification permission where required by Android version.
- Foreground-service permission/requirements where applicable.

If permissions are denied:

- Explain why they are required.
- Provide a button to retry.
- Provide a link/button to system settings when the permission is permanently denied.

## 5.2. Create Pairing Session

Camera Device generates:

- Device ID.
- Temporary pairing code.
- QR code containing pairing information.

Example:

```text
BABY-482913
```

Pairing information should contain only the minimum information required to establish a secure session.

Do not expose:

- Account passwords.
- Private encryption keys.
- Sensitive device information.

## 5.3. Camera Waiting Screen

Display:

```text
Camera Ready

Scan this QR code from the Parent phone

Pairing code:
482 913

Waiting for Parent device...
```

Display:

- Camera preview.
- Pairing status.
- Network status.
- Battery percentage.
- Audio status.

---

# 6. Parent Setup Flow

## 6.1. Select Parent Mode

User selects:

> Use this phone as Parent Monitor

Show:

- `Scan QR Code`
- `Enter Pairing Code`

## 6.2. QR Pairing

Parent scans QR code.

Application:

1. Validates pairing payload.
2. Establishes secure handshake.
3. Authenticates Camera Device.
4. Establishes media connection.
5. Starts receiving stream.
6. Saves the paired device locally.

## 6.3. Manual Pairing

If QR scanning is unavailable:

1. User selects `Enter Code`.
2. Enters six-digit code.
3. Application discovers/contacts the Camera Device.
4. Performs the same authentication flow.

---

# 7. Connection Architecture

A robust implementation should use WebRTC for real-time media.

## 7.1. Recommended Technology

### Media

- WebRTC.
- Video codec: VP8/H.264 depending on device support.
- Audio codec: Opus.

### Signaling

WebRTC requires signaling to exchange:

- SDP offer.
- SDP answer.
- ICE candidates.

Signaling can initially be implemented through:

- WebSocket.
- HTTPS REST endpoints.
- Firebase-based signaling.

Recommended architecture:

```text
Camera
   |
   | Signaling
   v
Signaling Server
   ^
   |
   | Signaling
Parent

Camera <========== WebRTC ==========> Parent
          Video + Audio
```

The signaling server should not need to relay the media stream under normal conditions.

---

# 8. Network Modes

The application should support two connection scenarios.

## 8.1. Same Wi-Fi

Preferred for local monitoring.

Example:

```text
Camera Phone
192.168.1.20
      |
      | Wi-Fi
      |
Parent Phone
192.168.1.21
```

Advantages:

- Low latency.
- Lower Internet bandwidth usage.
- Potentially better reliability.
- No external media relay required when direct connectivity is possible.

## 8.2. Different Networks

Example:

```text
Camera Phone
   |
Mobile/Wi-Fi
   |
Internet
   |
Parent Phone
```

Use WebRTC ICE with:

- STUN.
- TURN fallback.

TURN is important because direct peer-to-peer connectivity is not always possible due to NAT/firewall restrictions.

---

# 9. Signaling Server

## 9.1. Responsibilities

The signaling server should:

- Register temporary device sessions.
- Exchange pairing information.
- Exchange WebRTC SDP.
- Exchange ICE candidates.
- Track session state.
- Expire inactive pairing sessions.
- Reject invalid/expired pairing codes.

The server should not permanently store video/audio.

## 9.2. Pairing Session

Suggested states:

```text
CREATED
WAITING_FOR_PARENT
PARENT_CONNECTED
AUTHENTICATING
CONNECTED
DISCONNECTED
EXPIRED
CLOSED
```

## 9.3. Pairing Code Expiration

Pairing codes should expire automatically.

Recommended:

- Default expiration: 5 minutes.
- Generate a new code after expiration.
- Allow the Camera user to manually regenerate the code.

---

# 10. Secure Pairing

Security is a core requirement because the application transmits camera and microphone data.

## 10.1. Requirements

- HTTPS/WSS for signaling.
- DTLS-SRTP through WebRTC for media.
- Random session identifiers.
- Short-lived pairing codes.
- Authentication between the two devices.
- Reject unknown Parent devices.
- Prevent reuse of expired pairing codes.

## 10.2. Pairing Confirmation

After scanning:

Camera:

```text
New Parent Device detected.

Allow connection?

[Allow] [Reject]
```

Parent:

```text
Connecting to Baby Camera...
```

The Camera should have the ability to reject the connection.

## 10.3. Persistent Pairing

After successful pairing, the devices can store a persistent device relationship.

Example:

```text
Baby Room Camera
Device ID: CAM-8F29
Paired: Yes
```

User must be able to remove the pairing.

---

# 11. Camera Screen

The Camera UI should be intentionally simple.

## 11.1. Main Screen

Display:

- Camera preview.
- Connection status.
- Microphone status.
- Battery.
- Network indicator.
- Parent connected/disconnected state.

Example:

```text
--------------------------------
|                              |
|        CAMERA PREVIEW        |
|                              |
|                              |
--------------------------------

● Connected to Parent

Battery: 82%
Wi-Fi: Excellent
Microphone: ON

[Mute Camera] [Settings]
```

## 11.2. Camera Preview

Allow:

- Front camera.
- Rear camera.
- Camera orientation handling.
- Preview start/stop.

---

# 12. Parent Monitor Screen

The Parent screen is the primary monitoring interface.

## 12.1. Video

Requirements:

- Full-screen video.
- Preserve aspect ratio.
- Handle device rotation.
- Show loading state before stream starts.
- Show frozen-stream detection.
- Display reconnecting state.

## 12.2. Audio

Parent should be able to:

- Mute audio.
- Unmute audio.
- Adjust local device volume.

Important:

Muting Parent audio should normally stop local playback only; it should not necessarily disable microphone capture on the Camera.

## 12.3. Controls

Recommended controls:

```text
[Audio]
[Camera]
[Flip Camera]
[Night Mode]
[Settings]
```

Controls should be hidden automatically after inactivity and displayed when the user taps the screen.

---

# 13. Camera Controls From Parent

Parent should optionally control:

### Camera

- Start camera.
- Stop camera.
- Switch front/rear camera.

### Audio

- Enable camera microphone.
- Disable camera microphone.

### Optional

- Torch.
- Screen brightness.
- Camera resolution.

These controls must be permission-aware and should fail gracefully if Android/device hardware does not support them.

---

# 14. Background Operation

This is one of the most important technical requirements.

## 14.1. Camera App Background

The Camera Device should continue monitoring when:

- User presses Home.
- Screen is turned off.
- Phone is locked.

Use an Android Foreground Service for long-running camera/microphone operation where permitted.

Display an ongoing notification such as:

```text
Baby Monitor

Camera is active
Parent connected
```

## 14.2. Android Restrictions

Implementation must account for:

- Foreground service requirements.
- Camera/microphone foreground-service types where applicable.
- Notification permission.
- Battery optimization.
- Background execution restrictions.
- Manufacturer-specific battery management.

The application should provide a setup guide for devices that aggressively terminate background applications.

---

# 15. Screen Lock Behavior

Expected Camera behavior:

```text
Screen ON
   |
User locks phone
   |
Foreground service remains active
   |
Camera + microphone continue
   |
Parent continues receiving stream
```

If a device/OS does not permit the required behavior, show a clear warning during setup rather than silently failing.

---

# 16. Battery Management

## 16.1. Camera Optimization

Recommended options:

- 720p default video.
- Adjustable FPS.
- Adaptive bitrate.
- Reduce video resolution under poor battery/network conditions.
- Optional audio-only mode.
- Reduce preview rendering when screen is off.
- Avoid unnecessary polling.

## 16.2. Battery Warning

Example:

```text
Camera battery is low.

Battery: 15%

Connect the Camera phone to a charger.
```

Suggested thresholds:

- 20%: warning.
- 10%: critical warning.
- 5%: critical state.

The exact values should be configurable.

---

# 17. Video Quality

Default profile:

```text
Resolution: 1280 x 720
FPS: 15–30
Bitrate: Adaptive
Codec: VP8/H.264
```

Possible quality settings:

```text
Low
Medium
High
Auto
```

## 17.1. Auto Quality

The application monitors:

- Packet loss.
- RTT.
- Available bandwidth.
- CPU usage.
- Battery.

Then dynamically adjusts:

- Resolution.
- FPS.
- Bitrate.

---

# 18. Audio Quality

Recommended:

- Opus codec.
- Mono audio.
- Noise suppression where supported.
- Echo cancellation where required.
- Automatic gain control where appropriate.

Parent should receive audio with minimal delay.

---

# 19. Connection Status

The system should expose clear connection states.

```text
Disconnected
Connecting
Authenticating
Connected
Poor Connection
Reconnecting
Connection Failed
```

Example:

```text
● Connected
Latency: 82 ms
```

Poor connection:

```text
⚠ Poor connection
Trying to improve video quality...
```

Reconnecting:

```text
Reconnecting...
Attempt 2/5
```

---

# 20. Automatic Reconnection

The application must automatically reconnect after:

- Wi-Fi interruption.
- Mobile network switch.
- Temporary Internet failure.
- Camera app service interruption.
- Parent app network interruption.
- Signaling WebSocket disconnect.

Recommended strategy:

```text
1 second
2 seconds
4 seconds
8 seconds
16 seconds
30 seconds
60 seconds
```

Use exponential backoff with a maximum retry interval.

After successful reconnection:

```text
Connection restored
```

---

# 21. Network Change Handling

Detect:

- Wi-Fi connected.
- Wi-Fi disconnected.
- Mobile data enabled.
- Network changed.
- Internet unavailable.
- Internet restored.

When the network changes:

1. Detect network event.
2. Validate Internet/local connectivity.
3. Re-establish signaling.
4. Renegotiate WebRTC if required.
5. Restore media stream.
6. Update UI.

---

# 22. Offline / Local Network Considerations

The application should distinguish:

### Local network unavailable

```text
Camera and Parent are not reachable.
```

### Internet unavailable but same Wi-Fi

If local direct connectivity is supported:

```text
Internet unavailable.
Trying local connection...
```

### Completely disconnected

```text
No network connection.
```

---

# 23. Camera Failure Handling

Possible errors:

### Camera unavailable

```text
Unable to access camera.

Another application may be using the camera.
```

### Microphone unavailable

```text
Unable to access microphone.
```

### Permission revoked

```text
Camera permission is required.

[Open Settings]
```

### Hardware failure

Stop video but preserve audio if possible.

---

# 24. Parent Failure Handling

If Parent disconnects:

Camera should display:

```text
Parent disconnected

Waiting for Parent...
```

The Camera should remain available for reconnection.

The Camera should not automatically stop monitoring unless configured to do so.

---

# 25. Multiple Parent Devices

Initial MVP:

- One Camera ↔ one Parent.

Future version:

- One Camera ↔ multiple authorized Parent devices.

For MVP, reject a second Parent connection:

```text
Camera is already being monitored by another device.
```

---

# 26. Multiple Cameras

Future feature:

A single Parent Device can pair with multiple cameras.

Example:

```text
Baby Room
Bedroom
Living Room
```

Parent can select:

```text
Baby Room
```

Only one camera stream needs to be actively rendered at a time.

---

# 27. Night Mode

Night mode should optimize the UI and video display.

Options:

- Dark UI.
- Reduce screen brightness.
- Hide unnecessary controls.
- Keep video visible.
- Optional low-light camera enhancement if supported by the hardware.

Do not claim true infrared/night vision unless the phone hardware supports it.

---

# 28. Optional Audio-Only Mode

Parent can switch to:

```text
Audio Only
```

Benefits:

- Lower bandwidth.
- Lower battery consumption.
- Useful when the parent only needs to hear the baby.

Camera may reduce camera workload or stop video transmission.

---

# 29. Two-Way Audio – Optional

A future feature can allow Parent to talk through the Camera phone.

Architecture:

```text
Parent microphone
      |
      v
WebRTC
      |
      v
Camera phone speaker
```

UI:

```text
Hold to Talk
```

The feature should be disabled by default to prevent accidental audio playback.

---

# 30. Notifications

## 30.1. Parent Notifications

Potential notifications:

- Camera disconnected.
- Camera reconnected.
- Low camera battery.
- Connection quality degraded.
- Camera service stopped.

Example:

```text
Baby Monitor

Camera disconnected.
Tap to reconnect.
```

## 30.2. Camera Notifications

Required ongoing foreground notification:

```text
Baby Monitor
Camera is active
```

The notification should provide:

- Open app.
- Stop camera service.

---

# 31. App Lifecycle

## Camera

Expected behavior:

```text
App opened
   ↓
Camera initialized
   ↓
Permissions verified
   ↓
Camera service started
   ↓
Waiting for Parent
   ↓
Parent connects
   ↓
WebRTC established
   ↓
Streaming
```

## Parent

```text
App opened
   ↓
Load paired Camera
   ↓
Connect signaling
   ↓
Create WebRTC connection
   ↓
Receive stream
   ↓
Render video/audio
```

---

# 32. Settings

## Camera Settings

Recommended:

- Camera selection.
- Video quality.
- FPS.
- Audio on/off.
- Camera preview on/off.
- Battery warning.
- Auto reconnect.
- Keep screen awake.
- Background monitoring.
- Pairing management.
- Device name.

## Parent Settings

Recommended:

- Default volume.
- Video quality.
- Audio mode.
- Auto reconnect.
- Night mode.
- Device management.
- Notification preferences.

---

# 33. Device Management

Display paired devices.

Example:

```text
Paired Cameras

Baby Room Camera
Status: Online
Battery: 72%

[Connect]
[Rename]
[Remove]
```

Remove pairing:

```text
Remove "Baby Room Camera"?

This device will no longer be able
to connect automatically.

[Cancel] [Remove]
```

---

# 34. Security Requirements

Security must be treated as a first-class requirement.

## Required

- TLS for signaling.
- Secure WebRTC media.
- Cryptographically random session IDs.
- Short-lived pairing codes.
- Pairing expiration.
- Explicit authorization.
- No plaintext credentials.
- No video/audio storage by default.
- Secure local storage for pairing credentials.
- Log sanitization.

Never write media content or sensitive tokens to normal application logs.

---

# 35. Privacy

The application should clearly state:

```text
Your video and audio are transmitted only
between paired devices.

The application does not record or upload
video/audio unless recording is explicitly enabled.
```

If a cloud/TURN infrastructure is used, the privacy policy must accurately describe what metadata or traffic can pass through it.

---

# 36. Recording – Future Feature

Recording should not be part of the MVP unless required.

Future implementation:

- Local recording.
- Manual start/stop.
- Storage permission handling.
- Recording indicator.
- Encryption.
- Storage management.
- Automatic deletion policy.

When recording:

```text
● RECORDING
00:12:31
```

---

# 37. Event / Activity Log

Optional diagnostic log:

```text
14:02:12 Camera service started
14:02:18 Parent connected
14:02:19 WebRTC connected
14:17:42 Network changed
14:17:45 Reconnected
```

Do not store sensitive media or authentication secrets.

---

# 38. Diagnostics Screen

Useful for QA and troubleshooting.

Display:

```text
Connection
Status: Connected
RTT: 74 ms
Packet Loss: 0.2%
Jitter: 4 ms

Video
Resolution: 1280x720
FPS: 20
Bitrate: 1.4 Mbps

Audio
Codec: Opus
Bitrate: 32 kbps

Network
Type: Wi-Fi
Signal: Good
```

Provide:

```text
Copy Diagnostics
```

Do not include secret keys/tokens.

---

# 39. Error Handling

All errors should be user-readable.

Avoid:

```text
ICE_FAILED
SDP_ERROR
ERR_SOCKET_1006
```

Instead:

```text
Unable to establish a connection.

Please check that both phones have a network
connection and try again.
```

Technical details can be available under:

```text
Technical Details
```

---

# 40. Permissions

Camera Device may require:

- CAMERA.
- RECORD_AUDIO.
- POST_NOTIFICATIONS where required.
- Foreground service permissions/types required by the target Android version.
- Network permissions.
- Bluetooth/local-network permissions only if a specific implementation requires them.

Do not request unrelated permissions.

Parent Device should request only permissions actually required by its features.

---

# 41. Permission State Machine

Example:

```text
Permission Unknown
       |
       v
Request
  /      \
Allow    Deny
 |         |
 v         v
Ready    Explain
           |
           v
      Retry / Settings
```

---

# 42. Data Storage

Use secure local storage for:

- Device ID.
- Paired device ID.
- Session configuration.
- User preferences.

Avoid storing:

- Raw video.
- Raw microphone audio.
- Authentication secrets in plaintext.
- Temporary pairing codes beyond their useful lifetime.

Use Android Keystore-backed encryption for sensitive persistent credentials.

---

# 43. Backend Components

A production architecture may contain:

```text
                    +------------------+
                    | Signaling Server |
                    +--------+---------+
                             |
                 +-----------+-----------+
                 |                       |
                 v                       v
          Camera Device             Parent Device
                 \                       /
                  \                     /
                   +---- WebRTC --------+
                         Media
```

Optional:

```text
                    +------------------+
                    | STUN Server      |
                    +------------------+

                    +------------------+
                    | TURN Server      |
                    +------------------+
```

---

# 44. Backend APIs

Possible endpoints:

```http
POST /api/v1/pairing/sessions
POST /api/v1/pairing/sessions/{id}/join
POST /api/v1/signaling/offer
POST /api/v1/signaling/answer
POST /api/v1/signaling/ice-candidate
DELETE /api/v1/sessions/{id}
```

If WebSocket is used:

```text
wss://server/signaling/{sessionId}
```

The exact API design can be finalized during implementation.

---

# 45. Suggested Android Architecture

Use:

- Kotlin.
- Jetpack Compose or XML UI.
- MVVM/Clean Architecture.
- Kotlin Coroutines.
- StateFlow.
- Android Service.
- WebRTC Android SDK.
- Repository pattern.
- Dependency Injection.

Suggested layers:

```text
UI
 |
ViewModel
 |
Use Cases
 |
Repositories
 |
+----------------------+
|                      |
WebRTC              Signaling
|                      |
Camera/Mic           Backend
```

---

# 46. Suggested Modules

```text
app
core
core-network
core-security
core-storage
feature-onboarding
feature-camera
feature-parent
feature-pairing
feature-settings
feature-diagnostics
webrtc
signaling
```

For an MVP, these can initially remain within a single Android module and be separated as the project grows.

---

# 47. Camera Service

The Camera streaming service should:

1. Initialize camera.
2. Initialize microphone.
3. Create WebRTC PeerConnection.
4. Create local media tracks.
5. Connect to signaling.
6. Wait for Parent.
7. Exchange SDP/ICE.
8. Start media transmission.
9. Monitor connection.
10. Reconnect when necessary.
11. Release resources on stop.

Pseudo-flow:

```text
startService()
    ↓
checkPermissions()
    ↓
initializeWebRTC()
    ↓
connectSignaling()
    ↓
waitForParent()
    ↓
createOffer()
    ↓
exchangeSDP()
    ↓
exchangeICE()
    ↓
CONNECTED
    ↓
streamMedia()
```

---

# 48. Parent WebRTC Flow

```text
connect()
    ↓
connectSignaling()
    ↓
receiveOffer()
    ↓
createAnswer()
    ↓
sendAnswer()
    ↓
exchangeICE()
    ↓
receiveRemoteTracks()
    ↓
renderVideo()
    ↓
playAudio()
```

---

# 49. WebRTC Connection Monitoring

Monitor:

- `connectionState`.
- `iceConnectionState`.
- `signalingState`.
- RTT.
- Packet loss.
- Bitrate.
- Frames dropped.
- Decoder errors.

Example:

```text
CONNECTED
    |
Network degradation
    |
CHECKING
    |
Temporary failure
    |
RECONNECTING
    |
CONNECTED
```

---

# 50. Performance Requirements

Target:

- Video latency: preferably < 500 ms on a good local network.
- Smooth playback.
- No visible freezes during normal operation.
- Automatic recovery from short network interruptions.
- CPU usage should remain reasonable.
- Camera device should not overheat under normal operation.

Performance targets should be measured on real devices rather than assumed from emulator results.

---

# 51. Thermal Handling

Camera streaming can generate substantial heat.

Monitor:

- Device temperature where supported.
- Battery temperature where exposed by Android.
- CPU utilization.

If the device becomes too hot:

```text
Camera temperature is high.

Video quality has been reduced to prevent overheating.
```

Possible automatic actions:

1. Reduce FPS.
2. Reduce resolution.
3. Reduce bitrate.
4. Switch to audio-only.
5. Stop streaming as a last resort.

---

# 52. Orientation

Support:

- Portrait.
- Landscape.

Parent video should adapt to the stream orientation.

Camera should not unexpectedly restart the camera pipeline when orientation changes.

---

# 53. Audio Focus

Parent must handle Android audio focus.

Cases:

- Incoming phone call.
- Music playback.
- Another application using audio.
- Notification sounds.

Expected behavior should be defined explicitly.

Recommended:

- Baby Monitor audio has normal media/audio focus.
- During phone calls, monitoring audio may be paused or ducked.
- Restore audio after the interruption where Android permits.

---

# 54. Camera Conflict

If another application takes the camera:

Camera Monitor should detect the failure.

Expected:

```text
Camera unavailable.

Another application is using the camera.
```

When camera becomes available again, attempt recovery.

---

# 55. App Crash Recovery

Camera service should attempt to recover after unexpected failure where Android permits.

On next application/service startup:

1. Load saved configuration.
2. Check previous Camera mode.
3. Validate permissions.
4. Start monitoring service if configured.
5. Wait for Parent.

Do not create an infinite restart loop.

---

# 56. Parent App Crash Recovery

When Parent restarts:

1. Load paired camera.
2. Attempt reconnect.
3. Re-establish WebRTC.
4. Restore audio/video state.

---

# 57. UX States

## Camera

### Ready

```text
Camera Ready
Waiting for Parent
```

### Connecting

```text
Parent connecting...
```

### Connected

```text
Connected
```

### Disconnected

```text
Parent disconnected
Waiting...
```

### Error

```text
Camera unavailable
[Retry]
```

## Parent

### Connecting

```text
Connecting to Camera...
```

### Connected

```text
● Live
```

### Reconnecting

```text
Connection lost
Reconnecting...
```

### Failed

```text
Unable to connect
[Retry]
```

---

# 58. MVP Scope

The first release should include:

## Camera

- Role selection.
- Camera permission.
- Microphone permission.
- Camera preview.
- QR pairing.
- Pairing code.
- WebRTC video.
- WebRTC audio.
- Foreground service.
- Background monitoring.
- Basic battery display.
- Connection status.
- Automatic reconnect.
- Front/rear camera switch.

## Parent

- Role selection.
- QR scanner.
- Manual pairing code.
- Live video.
- Live audio.
- Mute/unmute.
- Connection status.
- Automatic reconnect.
- Full-screen video.

## Backend

- Secure signaling.
- Pairing session.
- SDP exchange.
- ICE exchange.
- STUN.
- TURN fallback.

---

# 59. Post-MVP Features

Potential Phase 2:

- Two-way audio.
- Multiple cameras.
- Multiple Parent devices.
- Night mode.
- Audio-only mode.
- Camera torch control.
- Advanced diagnostics.
- Push notifications.
- Temperature/health sensors where available.
- Local recording.
- Cloud recording.
- User accounts.
- Remote access management.

---

# 60. QA Test Plan

Testing should cover the following categories.

## 60.1. Pairing

- First-time pairing.
- QR pairing.
- Manual code pairing.
- Invalid code.
- Expired code.
- Reused code.
- Camera rejects Parent.
- Parent cancels pairing.
- Duplicate Parent connection.

## 60.2. Video

- Camera starts.
- Video displays.
- Front camera.
- Rear camera.
- Portrait.
- Landscape.
- Poor network.
- Network interruption.
- Camera unavailable.

## 60.3. Audio

- Audio playback.
- Mute.
- Unmute.
- Microphone permission.
- Microphone unavailable.
- Audio interruption.

## 60.4. Background

- Press Home.
- Lock Camera phone.
- Lock Parent phone.
- Reopen app.
- Background service.
- Notification behavior.

## 60.5. Network

- Same Wi-Fi.
- Different Wi-Fi.
- Wi-Fi → mobile data.
- Mobile data → Wi-Fi.
- Internet lost.
- Internet restored.
- Router restart.
- Weak Wi-Fi.
- High latency.
- Packet loss.

## 60.6. Reconnection

- Camera disconnects.
- Parent disconnects.
- Signaling server disconnects.
- WebRTC connection failure.
- Network changes.
- Application restart.

## 60.7. Battery

- Low battery.
- Battery saver.
- Charging.
- Long-running stream.
- Device thermal increase.

## 60.8. Security

- Invalid pairing.
- Expired session.
- Unauthorized Parent.
- Session reuse.
- Signaling authentication.
- Sensitive data in logs.

---

# 61. Acceptance Criteria

## AC-01 – Role Selection

The user can select Camera or Parent mode.

## AC-02 – Camera Permissions

Camera mode cannot start streaming without the required permissions.

## AC-03 – Pairing

Two devices can securely pair using QR code or pairing code.

## AC-04 – Video

After pairing, Parent receives live video from Camera.

## AC-05 – Audio

After pairing, Parent receives live audio from Camera.

## AC-06 – Low Latency

Video/audio transmission should be real-time with acceptable latency under normal network conditions.

## AC-07 – Background Camera

Camera continues streaming while the application is in the background when supported by the Android OS/device.

## AC-08 – Screen Lock

Camera continues monitoring after the Camera phone is locked when supported by the Android OS/device and required foreground-service conditions are satisfied.

## AC-09 – Reconnection

Temporary network interruptions are recovered automatically.

## AC-10 – Network Switching

The system attempts to recover when the device switches between Wi-Fi and mobile data.

## AC-11 – Security

Unpaired devices cannot access the Camera stream.

## AC-12 – Pairing Expiration

Expired pairing codes cannot be used.

## AC-13 – Camera Switching

Parent can request front/rear camera switching where supported.

## AC-14 – Audio Control

Parent can mute/unmute received audio.

## AC-15 – Status

Both devices display clear connection status.

## AC-16 – Error Handling

Permission, camera, microphone, network, and connection failures provide actionable messages.

## AC-17 – Battery

Camera displays battery status and warns the user when battery is low.

## AC-18 – No Default Recording

Video/audio is not recorded or permanently stored unless the user explicitly enables a recording feature.

---

# 62. GitHub Issue / Epic Structure

Recommended project breakdown:

```text
EPIC: Baby Monitor Android

├── BE-001 Signaling Server
├── BE-002 Pairing API
├── BE-003 STUN/TURN Configuration
│
├── APP-001 Android Project Setup
├── APP-002 Role Selection
├── APP-003 Permission Management
├── APP-004 Camera Preview
├── APP-005 Camera Foreground Service
├── APP-006 Camera WebRTC
├── APP-007 Parent WebRTC
├── APP-008 QR Pairing
├── APP-009 Manual Pairing
├── APP-010 Connection State
├── APP-011 Automatic Reconnection
├── APP-012 Network Change Handling
├── APP-013 Audio Controls
├── APP-014 Camera Controls
├── APP-015 Settings
├── APP-016 Diagnostics
│
└── QA
    ├── QA-001 Pairing Tests
    ├── QA-002 Video Tests
    ├── QA-003 Audio Tests
    ├── QA-004 Background Tests
    ├── QA-005 Network Tests
    ├── QA-006 Reconnection Tests
    ├── QA-007 Security Tests
    └── QA-008 Long-running Stability Tests
```

---

# 63. Development Phases

## Phase 1 – Proof of Concept

Goal:

> Prove that two Android phones can establish a real-time video/audio connection.

Implement:

- Camera capture.
- Microphone capture.
- WebRTC.
- Basic signaling.
- Parent video/audio playback.

No polished UI required.

---

## Phase 2 – Pairing

Implement:

- QR pairing.
- Pairing code.
- Session expiration.
- Authentication.
- Secure signaling.

---

## Phase 3 – Production Camera Mode

Implement:

- Foreground service.
- Background operation.
- Screen lock behavior.
- Battery status.
- Camera controls.
- Network monitoring.

---

## Phase 4 – Production Parent Mode

Implement:

- Full-screen video.
- Audio controls.
- Connection indicators.
- Reconnect.
- Night mode.
- Device management.

---

## Phase 5 – Reliability

Test:

- Long-running sessions.
- Weak network.
- Network switching.
- Device locking.
- App restart.
- Server interruption.
- Thermal behavior.

---

## Phase 6 – Release

Prepare:

- Release signing.
- ProGuard/R8.
- Crash reporting.
- Production backend.
- TURN infrastructure.
- Privacy policy.
- Terms of service.
- Release APK/AAB.

---

# 64. Important Technical Risks

## Risk 1 – Android Background Restrictions

Different Android versions and manufacturers may terminate background services.

Mitigation:

- Foreground Service.
- Correct service types.
- Battery optimization guidance.
- Device compatibility testing.

## Risk 2 – NAT Traversal

Direct WebRTC connection may fail.

Mitigation:

- STUN.
- TURN fallback.
- Connection diagnostics.

## Risk 3 – Battery Drain

Continuous camera streaming consumes significant power.

Mitigation:

- Adaptive bitrate.
- 720p default.
- Adaptive FPS.
- Thermal monitoring.
- Audio-only mode.

## Risk 4 – Device Heating

Long camera sessions may cause thermal throttling.

Mitigation:

- Monitor thermal conditions.
- Reduce quality dynamically.
- Test multiple phone models.

## Risk 5 – Camera Hardware Differences

Camera APIs behave differently across devices.

Mitigation:

- Use CameraX where appropriate.
- Test multiple manufacturers.
- Graceful fallback.

## Risk 6 – Network Instability

Wi-Fi changes and Internet interruptions can break WebRTC.

Mitigation:

- Network callbacks.
- ICE restart.
- Signaling reconnect.
- Exponential backoff.

---

# 65. Recommended Initial Technology Stack

```text
Language:
Kotlin

UI:
Jetpack Compose

Architecture:
MVVM / Clean Architecture

Async:
Kotlin Coroutines + Flow

Camera:
CameraX

Realtime:
WebRTC

Signaling:
WebSocket

Backend:
Node.js / Kotlin / Go / equivalent

Database:
PostgreSQL for server-side session/device metadata

Cache:
Redis optional

TURN:
coturn

Transport:
HTTPS + WSS

Security:
TLS + WebRTC DTLS-SRTP
Android Keystore

Build:
Gradle

CI/CD:
GitHub Actions
```

---

# 66. Recommended MVP Repository Structure

```text
baby-monitor/
│
├── android/
│   ├── app/
│   ├── core/
│   ├── feature-camera/
│   ├── feature-parent/
│   ├── feature-pairing/
│   ├── feature-settings/
│   └── webrtc/
│
├── server/
│   ├── signaling/
│   ├── pairing/
│   └── auth/
│
├── infrastructure/
│   ├── docker/
│   └── turn/
│
├── docs/
│   ├── architecture.md
│   ├── api.md
│   ├── security.md
│   └── testing.md
│
└── README.md
```

---

# 67. Definition of Done – MVP

The MVP can be considered complete when:

- [ ] Two Android phones can be paired.
- [ ] Camera phone can capture video.
- [ ] Camera phone can capture audio.
- [ ] Parent phone receives video.
- [ ] Parent phone receives audio.
- [ ] Video and audio are synchronized sufficiently for normal monitoring.
- [ ] Camera can operate in the background under supported Android conditions.
- [ ] Camera can continue after screen lock under supported Android conditions.
- [ ] Parent can mute/unmute audio.
- [ ] Parent can switch Camera front/rear camera.
- [ ] Temporary network interruption can recover automatically.
- [ ] Wi-Fi/mobile network changes are handled.
- [ ] Invalid pairing codes are rejected.
- [ ] Pairing sessions expire.
- [ ] Unpaired devices cannot access the stream.
- [ ] No media is recorded by default.
- [ ] Camera battery status is visible.
- [ ] Critical errors are displayed clearly.
- [ ] APK/AAB can be built successfully in CI.
- [ ] Release build passes smoke testing.
- [ ] Long-running stability testing is completed.

---

# 68. Recommended First Implementation Order

The development team should implement the project in this order:

```text
1. Android project
       ↓
2. Camera capture
       ↓
3. Microphone capture
       ↓
4. Basic WebRTC connection
       ↓
5. Basic signaling server
       ↓
6. Parent video/audio playback
       ↓
7. QR pairing
       ↓
8. Secure authentication
       ↓
9. Foreground Camera service
       ↓
10. Background/screen-lock support
       ↓
11. Automatic reconnection
       ↓
12. Network switching
       ↓
13. Camera controls
       ↓
14. Audio controls
       ↓
15. Battery/thermal handling
       ↓
16. Diagnostics
       ↓
17. Security testing
       ↓
18. Long-running QA
       ↓
19. Release build
```

---

# 69. Key Product Principle

The application should behave like a dedicated baby monitor rather than a generic video-call application.

The parent should be able to:

1. Open the Parent phone.
2. See whether the Camera is online.
3. Immediately view the baby.
4. Hear the baby with minimal delay.
5. Leave the Camera phone running safely in the baby's room.
6. Recover automatically from normal network interruptions.
7. Understand immediately when something is wrong.

The Camera phone should require minimal interaction after setup.

The ideal Camera workflow is:

```text
Place phone
   ↓
Open Baby Monitor
   ↓
Camera Mode
   ↓
Pair Parent
   ↓
Connect charger
   ↓
Lock screen
   ↓
Leave device monitoring
```

The ideal Parent workflow is:

```text
Open Baby Monitor
   ↓
Connect
   ↓
Watch + Listen
   ↓
Receive connection/battery warnings
   ↓
Reconnect automatically when necessary
```
