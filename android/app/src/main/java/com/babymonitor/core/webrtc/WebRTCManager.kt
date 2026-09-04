package com.babymonitor.core.webrtc

import android.content.Context
import android.util.Log
import com.babymonitor.core.model.CameraFacing
import com.babymonitor.core.model.DiagnosticsStats
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.ConcurrentHashMap

class WebRTCManager(
    private val context: Context,
    private val eglBaseContext: EglBase.Context = EglBase.create().eglBaseContext
) {
    private val rootEglBase: EglBase = EglBase.create(eglBaseContext)
    private var peerConnectionFactory: PeerConnectionFactory? = null
    
    // Multi-Peer connections map (peerId -> PeerConnection)
    private val peerConnections = ConcurrentHashMap<String, PeerConnection>()

    // Local Tracks
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null

    // Surface renderers
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var activeRemoteVideoTrack: VideoTrack? = null

    private var currentCameraFacing = CameraFacing.BACK
    private var isTorchOn = false

    var onIceCandidateGenerated: ((peerId: String, candidate: IceCandidate) -> Unit)? = null
    var onRemoteTrackReceived: ((MediaStream) -> Unit)? = null
    var onConnectionStateChanged: ((peerId: String, state: PeerConnection.PeerConnectionState) -> Unit)? = null
    var onIceConnectionStateChanged: ((peerId: String, state: PeerConnection.IceConnectionState) -> Unit)? = null

    init {
        initPeerConnectionFactory()
    }

    private fun initPeerConnectionFactory() {
        val options = PeerConnectionFactory.InitializationOptions.builder(context)
            .setEnableInternalTracer(true)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(options)

        val encoderFactory = DefaultVideoEncoderFactory(
            rootEglBase.eglBaseContext,
            true, // enableIntelVp8Encoder
            true  // enableH264HighProfile
        )
        val decoderFactory = DefaultVideoDecoderFactory(rootEglBase.eglBaseContext)

        val audioDeviceModule = JavaAudioDeviceModule.builder(context)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    fun initCameraSource(
        width: Int = 1920,
        height: Int = 1080,
        fps: Int = 30,
        facing: CameraFacing = CameraFacing.BACK
    ) {
        val factory = peerConnectionFactory ?: return

        // Audio
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }
        localAudioSource = factory.createAudioSource(audioConstraints)
        localAudioTrack = factory.createAudioTrack("ARDAMSa0", localAudioSource)

        // Video
        val enumerator = Camera2Enumerator(context)
        videoCapturer = createCameraCapturer(enumerator, facing)
        currentCameraFacing = facing

        videoCapturer?.let { capturer ->
            val surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", rootEglBase.eglBaseContext)
            localVideoSource = factory.createVideoSource(capturer.isScreencast)
            capturer.initialize(surfaceTextureHelper, context, localVideoSource!!.capturerObserver)
            try {
                capturer.startCapture(width, height, fps)
            } catch (e: Exception) {
                Log.w("WebRTCManager", "Failed to start 1080p, falling back to 720p", e)
                try {
                    capturer.startCapture(1280, 720, 30)
                } catch (e2: Exception) {
                    Log.e("WebRTCManager", "Failed to start camera capture", e2)
                }
            }

            localVideoTrack = factory.createVideoTrack("ARDAMSv0", localVideoSource)
            localRenderer?.let { localVideoTrack?.addSink(it) }
        }
    }

    private fun createCameraCapturer(enumerator: CameraEnumerator, facing: CameraFacing): CameraVideoCapturer? {
        val deviceNames = enumerator.deviceNames
        for (deviceName in deviceNames) {
            val isFront = enumerator.isFrontFacing(deviceName)
            if (facing == CameraFacing.FRONT && isFront) {
                return enumerator.createCapturer(deviceName, null)
            }
            if (facing == CameraFacing.BACK && !isFront) {
                return enumerator.createCapturer(deviceName, null)
            }
        }
        return null
    }

    private var currentResolution: String = "1080p"

    fun getCurrentResolution(): String = currentResolution

    fun changeResolution(preset: String): Boolean {
        val (w, h) = when (preset.lowercase()) {
            "1080p", "1080" -> Pair(1920, 1080)
            "720p", "720" -> Pair(1280, 720)
            "480p", "480" -> Pair(854, 480)
            else -> Pair(1920, 1080)
        }
        currentResolution = preset
        return try {
            videoCapturer?.changeCaptureFormat(w, h, 30)
            Log.d("WebRTCManager", "Dynamic change resolution to ${w}x${h} @ 30fps ($preset)")
            true
        } catch (e: Exception) {
            Log.e("WebRTCManager", "Failed to change resolution dynamically", e)
            false
        }
    }

    fun getCurrentFacing(): CameraFacing = currentCameraFacing
    fun isTorchActive(): Boolean = isTorchOn

    fun switchCamera(onComplete: ((CameraFacing) -> Unit)? = null) {
        videoCapturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                currentCameraFacing = if (isFrontCamera) CameraFacing.FRONT else CameraFacing.BACK
                if (isFrontCamera && isTorchOn) {
                    toggleTorch() // turn off rear torch if on
                }
                onComplete?.invoke(currentCameraFacing)
            }

            override fun onCameraSwitchError(errorDescription: String?) {
                Log.e("WebRTCManager", "Switch camera error: $errorDescription")
            }
        })
    }

    fun toggleTorch(): Boolean {
        try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? android.hardware.camera2.CameraManager ?: return false
            val cameraIds = cameraManager.cameraIdList
            for (id in cameraIds) {
                val characteristics = cameraManager.getCameraCharacteristics(id)
                val hasFlash = characteristics.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = characteristics.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)
                if (hasFlash && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK) {
                    isTorchOn = !isTorchOn
                    cameraManager.setTorchMode(id, isTorchOn)
                    return isTorchOn
                }
            }
        } catch (e: Exception) {
            Log.e("WebRTCManager", "Failed to toggle torch", e)
        }
        return false
    }

    fun setMicrophoneMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setupPeerConnection(peerId: String = "DEFAULT", iceServers: List<PeerConnection.IceServer>) {
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            keyType = PeerConnection.KeyType.ECDSA
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        // Close existing peer connection for this peerId if any
        peerConnections[peerId]?.let {
            try { it.close(); it.dispose() } catch (e: Exception) {}
            peerConnections.remove(peerId)
        }

        val pc = peerConnectionFactory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                Log.d("WebRTCManager", "[$peerId] ICE Connection State: $state")
                onIceConnectionStateChanged?.invoke(peerId, state)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                Log.d("WebRTCManager", "[$peerId] Peer Connection State: $newState")
                onConnectionStateChanged?.invoke(peerId, newState)
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}

            override fun onIceCandidate(candidate: IceCandidate) {
                onIceCandidateGenerated?.invoke(peerId, candidate)
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}

            override fun onAddStream(stream: MediaStream) {
                Log.d("WebRTCManager", "[$peerId] Remote stream added")
                onRemoteTrackReceived?.invoke(stream)
                if (stream.videoTracks.isNotEmpty()) {
                    val track = stream.videoTracks[0]
                    activeRemoteVideoTrack = track
                    remoteRenderer?.let {
                        try {
                            track.addSink(it)
                            Log.d("WebRTCManager", "[$peerId] Added stream video track to remoteRenderer")
                        } catch (e: Exception) {
                            Log.e("WebRTCManager", "Error adding stream sink", e)
                        }
                    }
                }
            }

            override fun onRemoveStream(stream: MediaStream) {}

            override fun onDataChannel(dataChannel: DataChannel) {}

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) {
                Log.d("WebRTCManager", "[$peerId] onAddTrack received: ${receiver.id()}")
                if (mediaStreams.isNotEmpty()) {
                    onRemoteTrackReceived?.invoke(mediaStreams[0])
                }
                val track = receiver.track()
                if (track is VideoTrack) {
                    activeRemoteVideoTrack = track
                    remoteRenderer?.let {
                        try {
                            track.addSink(it)
                            Log.d("WebRTCManager", "[$peerId] Added receiver VideoTrack to remoteRenderer in onAddTrack")
                        } catch (e: Exception) {
                            Log.e("WebRTCManager", "Error adding track sink", e)
                        }
                    }
                }
            }
        })

        if (pc != null) {
            // Add local tracks to peer connection
            localAudioTrack?.let { pc.addTrack(it, listOf("ARDAMS")) }
            localVideoTrack?.let { pc.addTrack(it, listOf("ARDAMS")) }
            peerConnections[peerId] = pc
            Log.d("WebRTCManager", "[$peerId] PeerConnection initialized. Total active peers: ${peerConnections.size}")
        }
    }

    private val pendingIceCandidates = ConcurrentHashMap<String, java.util.concurrent.CopyOnWriteArrayList<IceCandidate>>()

    fun createOffer(peerId: String = "DEFAULT", onSuccess: (SessionDescription) -> Unit) {
        val pc = peerConnections[peerId] ?: peerConnections.values.firstOrNull() ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }

        pc.createOffer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        onSuccess(desc)
                    }
                }, desc)
            }
        }, constraints)
    }

    fun createAnswer(peerId: String = "DEFAULT", onSuccess: (SessionDescription) -> Unit) {
        val pc = peerConnections[peerId] ?: peerConnections.values.firstOrNull() ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }

        pc.createAnswer(object : SdpObserverAdapter() {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SdpObserverAdapter() {
                    override fun onSetSuccess() {
                        onSuccess(desc)
                    }
                }, desc)
            }
        }, constraints)
    }

    fun setRemoteDescription(peerId: String = "DEFAULT", sdp: SessionDescription, onComplete: (() -> Unit)? = null) {
        val pc = peerConnections[peerId] ?: peerConnections.values.firstOrNull() ?: return
        pc.setRemoteDescription(object : SdpObserverAdapter() {
            override fun onSetSuccess() {
                val buffered = pendingIceCandidates.remove(peerId) ?: pendingIceCandidates.remove("DEFAULT")
                buffered?.forEach { cand ->
                    try {
                        pc.addIceCandidate(cand)
                    } catch (e: Exception) {
                        Log.e("WebRTCManager", "Error adding buffered candidate", e)
                    }
                }
                onComplete?.invoke()
            }
        }, sdp)
    }

    fun addIceCandidate(peerId: String = "DEFAULT", candidate: IceCandidate) {
        val pc = peerConnections[peerId] ?: peerConnections.values.firstOrNull()
        if (pc != null && pc.remoteDescription != null) {
            try {
                pc.addIceCandidate(candidate)
            } catch (e: Exception) {
                Log.e("WebRTCManager", "Error adding ice candidate for $peerId", e)
            }
        } else {
            Log.d("WebRTCManager", "Buffering ICE candidate for $peerId until remoteDescription is set")
            pendingIceCandidates.getOrPut(peerId) { java.util.concurrent.CopyOnWriteArrayList() }.add(candidate)
        }
    }

    fun removePeer(peerId: String) {
        pendingIceCandidates.remove(peerId)
        peerConnections[peerId]?.let {
            try { it.close(); it.dispose() } catch (e: Exception) {}
            peerConnections.remove(peerId)
            Log.d("WebRTCManager", "[$peerId] PeerConnection removed. Remaining peers: ${peerConnections.size}")
        }
    }

    fun getStats(peerId: String = "DEFAULT", onResult: (DiagnosticsStats) -> Unit) {
        val pc = peerConnections[peerId] ?: peerConnections.values.firstOrNull()
        pc?.getStats { reports ->
            var rtt = 0.0
            var packetLoss = 0.0
            var jitter = 0.0
            var fps = 0
            val bitrate = 0.0

            for (stats in reports.statsMap.values) {
                if (stats.type == "candidate-pair") {
                    val state = stats.members["state"]?.toString()
                    if (state == "succeeded") {
                        rtt = (stats.members["currentRoundTripTime"]?.toString()?.toDoubleOrNull() ?: 0.0) * 1000.0
                    }
                }
                if (stats.type == "inbound-rtp") {
                    val mediaType = stats.members["mediaType"]?.toString()
                    if (mediaType == "video") {
                        packetLoss = stats.members["fractionLost"]?.toString()?.toDoubleOrNull() ?: 0.0
                        jitter = (stats.members["jitter"]?.toString()?.toDoubleOrNull() ?: 0.0) * 1000.0
                        fps = stats.members["framesPerSecond"]?.toString()?.toIntOrNull() ?: 0
                    }
                }
            }

            onResult(
                DiagnosticsStats(
                    rttMs = rtt,
                    packetLossPercent = packetLoss * 100.0,
                    jitterMs = jitter,
                    fps = fps,
                    bitrateKbps = bitrate
                )
            )
        }
    }

    fun attachRenderers(local: SurfaceViewRenderer? = null, remote: SurfaceViewRenderer? = null) {
        if (local != null) {
            this.localRenderer = local
            try {
                local.init(rootEglBase.eglBaseContext, null)
            } catch (e: Exception) {
                Log.w("WebRTCManager", "localRenderer already initialized or error", e)
            }
            local.setEnableHardwareScaler(true)
            localVideoTrack?.addSink(local)
        }
        if (remote != null) {
            this.remoteRenderer = remote
            try {
                remote.init(rootEglBase.eglBaseContext, null)
            } catch (e: Exception) {
                Log.w("WebRTCManager", "remoteRenderer already initialized or error", e)
            }
            remote.setEnableHardwareScaler(true)
            activeRemoteVideoTrack?.let { track ->
                try {
                    track.setEnabled(true)
                    track.addSink(remote)
                    Log.d("WebRTCManager", "Cached activeRemoteVideoTrack attached to remoteRenderer in attachRenderers")
                } catch (e: Exception) {
                    Log.e("WebRTCManager", "Error attaching cached video track", e)
                }
            }
        }
    }

    fun release() {
        try {
            videoCapturer?.stopCapture()
        } catch (e: Exception) {
            Log.e("WebRTCManager", "Error stopping video capturer", e)
        }
        try { videoCapturer?.dispose() } catch (e: Exception) {}
        videoCapturer = null

        try { localVideoTrack?.dispose() } catch (e: Exception) {}
        try { localAudioTrack?.dispose() } catch (e: Exception) {}
        try { localVideoSource?.dispose() } catch (e: Exception) {}
        try { localAudioSource?.dispose() } catch (e: Exception) {}

        for ((id, pc) in peerConnections) {
            try {
                pc.close()
                pc.dispose()
            } catch (e: Exception) {}
        }
        peerConnections.clear()

        try { localRenderer?.release() } catch (e: Exception) {}
        try { remoteRenderer?.release() } catch (e: Exception) {}

        try { rootEglBase.release() } catch (e: Exception) {}
    }
}

open class SdpObserverAdapter : SdpObserver {
    override fun onCreateSuccess(desc: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String) {
        Log.e("WebRTCManager", "SDP Create Failure: $error")
    }
    override fun onSetFailure(error: String) {
        Log.e("WebRTCManager", "SDP Set Failure: $error")
    }
}
