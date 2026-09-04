const { WebSocket } = require('ws');

async function runLiveTest() {
  console.log('=== LIVE REAL-DEVICE WEBRTC INTEGRATION TEST ===\n');

  const pairingCode = '396973';
  const serverWsUrl = 'ws://localhost:8080/ws';

  console.log(`Connecting to WebSocket ${serverWsUrl} as Parent Device...`);
  const ws = new WebSocket(serverWsUrl);

  await new Promise((resolve, reject) => {
    ws.on('open', () => {
      console.log('✅ WebSocket Connected.');
      resolve();
    });
    ws.on('error', reject);
  });

  // Track events
  let receivedOffer = false;
  let receivedCandidates = 0;
  let receivedStatus = false;

  ws.on('message', (data) => {
    try {
      const msg = JSON.parse(data.toString());
      console.log(`\n📩 [RECEIVED MESSAGE] Type: ${msg.type}, SenderRole: ${msg.senderRole}, SenderId: ${msg.senderId}`);

      if (msg.type === 'JOIN_PARENT') {
        console.log(`✅ [JOIN SUCCESS] Assigned Role: ${msg.payload?.assignedRole}, Camera ID: ${msg.payload?.cameraId}`);
        console.log(`⏳ Waiting for Camera Device on phone to start capturing and send SDP Offer...`);
      }

      if (msg.type === 'OFFER') {
        receivedOffer = true;
        console.log(`🎉 [OFFER RECEIVED FROM PHONE!] SDP length: ${msg.payload?.sdp?.length} chars`);
        console.log(`SDP Snippet: ${msg.payload?.sdp?.substring(0, 150)}...`);

        // Send simulated SDP Answer back to phone
        console.log(`📤 Sending SDP ANSWER back to Phone...`);
        const dummyAnswer = 'v=0\r\no=- 123456 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=sendrecv\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\nc=IN IP4 0.0.0.0\r\na=rtcp:9 IN IP4 0.0.0.0\r\na=ice-ufrag:live\r\na=ice-pwd:livepassword\r\na=fingerprint:sha-256 00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00:00\r\na=setup:active\r\na=mid:0\r\na=rtpmap:96 VP8/90000\r\n';
        
        ws.send(JSON.stringify({
          type: 'ANSWER',
          sessionId: msg.sessionId,
          senderRole: 'PARENT',
          senderId: 'LIVE_TEST_PARENT_CLI',
          targetId: msg.senderId,
          payload: {
            type: 'answer',
            sdp: dummyAnswer
          },
          timestamp: Date.now()
        }));

        // Send a test ICE candidate
        ws.send(JSON.stringify({
          type: 'ICE_CANDIDATE',
          sessionId: msg.sessionId,
          senderRole: 'PARENT',
          senderId: 'LIVE_TEST_PARENT_CLI',
          targetId: msg.senderId,
          payload: {
            sdpMid: '0',
            sdpMLineIndex: 0,
            sdp: 'candidate:1 1 UDP 2122260223 127.0.0.1 50000 typ host'
          },
          timestamp: Date.now()
        }));
      }

      if (msg.type === 'ICE_CANDIDATE') {
        receivedCandidates++;
        console.log(`❄️ [ICE CANDIDATE #${receivedCandidates} FROM PHONE] sdpMid: ${msg.payload?.sdpMid}, candidate: ${msg.payload?.sdp?.substring(0, 60)}...`);
      }

      if (msg.type === 'DEVICE_STATUS') {
        receivedStatus = true;
        console.log(`📊 [DEVICE TELEMETRY FROM PHONE] Battery: ${msg.payload?.batteryLevel}%, Charging: ${msg.payload?.isCharging}, Thermal: ${msg.payload?.thermalStatus}`);
      }

    } catch (e) {
      console.error('Failed to parse message:', e);
    }
  });

  // Send JOIN_PARENT
  console.log(`📤 Sending JOIN_PARENT with PIN ${pairingCode}...`);
  ws.send(JSON.stringify({
    type: 'JOIN_PARENT',
    sessionId: '',
    senderRole: 'PARENT',
    senderId: 'LIVE_TEST_PARENT_CLI',
    payload: {
      pairingCode: pairingCode,
      parentName: 'Live Test Automation Suite'
    },
    timestamp: Date.now()
  }));

  // Wait for 6 seconds to observe phone response and SDP handshake
  await new Promise((r) => setTimeout(r, 6000));

  console.log('\n========================================');
  console.log('           TEST RESULTS SUMMARY         ');
  console.log('========================================');
  console.log(`- Received SDP Offer from Real Phone: ${receivedOffer ? 'PASSED ✅' : 'FAILED ❌'}`);
  console.log(`- Received ICE Candidates from Phone: ${receivedCandidates > 0 ? `PASSED (${receivedCandidates} candidates) ✅` : 'FAILED ❌'}`);
  console.log('========================================\n');

  ws.close();
  process.exit(receivedOffer ? 0 : 1);
}

runLiveTest().catch((err) => {
  console.error('Test error:', err);
  process.exit(1);
});
