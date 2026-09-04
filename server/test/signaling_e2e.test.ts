import { describe, it, before, after } from 'node:test';
import assert from 'node:assert';
import http from 'http';
import express from 'express';
import cors from 'cors';
import { WebSocket, WebSocketServer } from 'ws';
import { PairingManager } from '../src/pairing/PairingManager';
import { SignalingHandler } from '../src/signaling/SignalingHandler';
import { SignalingMessage } from '../src/types';

describe('Signaling Server & Multi-Parent WebRTC E2E Tests', () => {
  let server: http.Server;
  let pairingManager: PairingManager;
  let signalingHandler: SignalingHandler;
  let serverPort: number;
  let wsUrl: string;
  let httpUrl: string;

  before(async () => {
    const app = express();
    app.use(cors());
    app.use(express.json());

    pairingManager = new PairingManager();
    signalingHandler = new SignalingHandler(pairingManager);

    app.get('/health', (req, res) => {
      res.json({ status: 'ok', timestamp: Date.now() });
    });

    app.get('/api/v1/ice-servers', (req, res) => {
      res.json({ iceServers: [{ urls: 'stun:stun.l.google.com:19302' }] });
    });

    app.get('/api/v1/app/version', (req, res) => {
      res.json({
        versionCode: 3,
        versionName: '1.2.1',
        downloadUrl: 'http://localhost/BabyMonitor.apk',
        releaseNotes: 'Test release',
      });
    });

    app.post('/api/v1/pairing/create', (req, res) => {
      const { cameraId, cameraName, serverUrl, customPass } = req.body;
      if (!cameraId) return res.status(400).json({ error: 'cameraId required' });
      const { session, qrPayload } = pairingManager.createSession(cameraId, cameraName || 'Cam', serverUrl || 'http://localhost', customPass);
      res.json({
        sessionId: session.sessionId,
        pairingCode: session.pairingCode,
        customPass: session.customPass,
        authToken: session.authToken,
        qrPayload,
      });
    });

    app.post('/api/v1/pairing/verify', (req, res) => {
      const { pairingCode } = req.body;
      const session = pairingManager.getSessionByCode(pairingCode);
      if (!session) return res.status(404).json({ error: 'Invalid code' });
      res.json({ sessionId: session.sessionId, cameraId: session.cameraId, authToken: session.authToken });
    });

    app.post('/api/v1/pairing/quick-connect', (req, res) => {
      const { cameraId, token, sessionId } = req.body;
      let session = sessionId ? pairingManager.getSessionById(sessionId) : undefined;
      if (!session && cameraId) session = pairingManager.getSessionByCameraId(cameraId);
      if (!session) return res.status(404).json({ error: 'Not found' });
      if (token && token !== session.authToken) return res.status(401).json({ error: 'Unauthorized' });
      res.json({ sessionId: session.sessionId, pairingCode: session.pairingCode, cameraId: session.cameraId, authToken: session.authToken });
    });

    app.post('/api/v1/pairing/regenerate', (req, res) => {
      const { sessionId } = req.body;
      const session = pairingManager.regenerateCode(sessionId);
      if (!session) return res.status(404).json({ error: 'Session not found' });
      res.json({ sessionId: session.sessionId, pairingCode: session.pairingCode });
    });

    app.post('/api/v1/pairing/parent-login', (req, res) => {
      const { password, parentName } = req.body;
      if (!password) return res.status(400).json({ error: 'password required' });
      const session = pairingManager.getSessionByCode(password);
      if (!session) return res.status(404).json({ error: 'Invalid password' });
      res.json({
        success: true,
        sessionId: session.sessionId,
        cameraId: session.cameraId,
        cameraName: session.cameraName,
        authToken: session.authToken,
        pairingCode: session.pairingCode,
        parentName: parentName || 'Ba Mẹ',
        expiresAt: session.expiresAt
      });
    });

    server = http.createServer(app);
    const wss = new WebSocketServer({ server, path: '/ws' });
    wss.on('connection', (ws) => signalingHandler.handleConnection(ws));

    await new Promise<void>((resolve) => {
      server.listen(0, '127.0.0.1', () => {
        const addr = server.address() as any;
        serverPort = addr.port;
        wsUrl = `ws://127.0.0.1:${serverPort}/ws`;
        httpUrl = `http://127.0.0.1:${serverPort}`;
        resolve();
      });
    });
  });

  after(async () => {
    pairingManager.destroy();
    await new Promise<void>((resolve) => server.close(() => resolve()));
  });

  // Helper for waiting WebSocket message
  function waitForMessage(ws: WebSocket, predicate: (msg: SignalingMessage) => boolean, timeoutMs = 3000): Promise<SignalingMessage> {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        ws.removeListener('message', listener);
        reject(new Error(`Timed out after ${timeoutMs}ms waiting for WebSocket message matching condition`));
      }, timeoutMs);

      const listener = (data: string | Buffer) => {
        try {
          const msg = JSON.parse(data.toString()) as SignalingMessage;
          if (predicate(msg)) {
            clearTimeout(timer);
            ws.removeListener('message', listener);
            resolve(msg);
          }
        } catch (e) {
          // ignore non-json
        }
      };

      ws.on('message', listener);
    });
  }

  it('1. REST API: /health, /api/v1/ice-servers, and /api/v1/app/version', async () => {
    const healthRes = await fetch(`${httpUrl}/health`);
    assert.strictEqual(healthRes.status, 200);
    const healthJson = (await healthRes.json()) as any;
    assert.strictEqual(healthJson.status, 'ok');

    const iceRes = await fetch(`${httpUrl}/api/v1/ice-servers`);
    assert.strictEqual(iceRes.status, 200);
    const iceJson = (await iceRes.json()) as any;
    assert.ok(Array.isArray(iceJson.iceServers));
    assert.ok(iceJson.iceServers.length > 0);

    const versionRes = await fetch(`${httpUrl}/api/v1/app/version`);
    assert.strictEqual(versionRes.status, 200);
    const versionJson = (await versionRes.json()) as any;
    assert.strictEqual(versionJson.versionCode, 3);
    assert.strictEqual(versionJson.versionName, '1.2.1');
    assert.ok(versionJson.downloadUrl.includes('/BabyMonitor.apk'));
  });

  it('2. REST API: /api/v1/pairing full lifecycle (create, verify, quick-connect, regenerate)', async () => {
    // Create
    const createRes = await fetch(`${httpUrl}/api/v1/pairing/create`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ cameraId: 'CAM_TEST_101', cameraName: 'Test Cam', customPass: '123456' }),
    });
    assert.strictEqual(createRes.status, 200);
    const createJson = (await createRes.json()) as any;
    assert.ok(createJson.sessionId);
    assert.strictEqual(createJson.pairingCode.length, 6);
    assert.strictEqual(createJson.customPass, '123456');

    // Verify
    const verifyRes = await fetch(`${httpUrl}/api/v1/pairing/verify`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pairingCode: createJson.pairingCode }),
    });
    assert.strictEqual(verifyRes.status, 200);
    const verifyJson = (await verifyRes.json()) as any;
    assert.strictEqual(verifyJson.sessionId, createJson.sessionId);
    assert.strictEqual(verifyJson.cameraId, 'CAM_TEST_101');

    // Quick Connect with correct token
    const quickRes = await fetch(`${httpUrl}/api/v1/pairing/quick-connect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ cameraId: 'CAM_TEST_101', token: createJson.authToken }),
    });
    assert.strictEqual(quickRes.status, 200);

    // Quick Connect with wrong token
    const quickFailRes = await fetch(`${httpUrl}/api/v1/pairing/quick-connect`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ cameraId: 'CAM_TEST_101', token: 'wrong_token' }),
    });
    assert.strictEqual(quickFailRes.status, 401);

    // Parent Login with Custom Password
    const parentLoginRes = await fetch(`${httpUrl}/api/v1/pairing/parent-login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ parentName: 'Bố Tuấn', password: '123456' }),
    });
    assert.strictEqual(parentLoginRes.status, 200);
    const parentLoginJson = (await parentLoginRes.json()) as any;
    assert.strictEqual(parentLoginJson.success, true);
    assert.strictEqual(parentLoginJson.parentName, 'Bố Tuấn');
    assert.strictEqual(parentLoginJson.sessionId, createJson.sessionId);

    // Parent Login with Invalid Password
    const parentLoginFailRes = await fetch(`${httpUrl}/api/v1/pairing/parent-login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ parentName: 'Bố Tuấn', password: 'wrong_password' }),
    });
    assert.strictEqual(parentLoginFailRes.status, 404);

    // Regenerate
    const regenRes = await fetch(`${httpUrl}/api/v1/pairing/regenerate`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sessionId: createJson.sessionId }),
    });
    assert.strictEqual(regenRes.status, 200);
    const regenJson = (await regenRes.json()) as any;
    assert.notStrictEqual(regenJson.pairingCode, createJson.pairingCode);
  });

  it('3. WebRTC End-to-End Signaling: Multi-Parent, Role Assign, SDP Offer/Answer, Control, Failover', async () => {
    // 3.1 Create Session on Server
    const { session } = pairingManager.createSession('DEVICE_A_CAM', 'Nursery Babe', httpUrl);
    const sessionId = session.sessionId;
    const pairingCode = session.pairingCode;

    // 3.2 Connect Camera Device A
    const cameraWs = new WebSocket(wsUrl);
    await new Promise((r) => cameraWs.on('open', r));

    const cameraRegPromise = waitForMessage(cameraWs, (m) => m.type === 'REGISTER_CAMERA' && m.payload?.status === 'REGISTERED');
    cameraWs.send(JSON.stringify({
      type: 'REGISTER_CAMERA',
      sessionId: sessionId,
      senderRole: 'CAMERA',
      senderId: 'DEVICE_A_CAM',
      timestamp: Date.now(),
    }));
    const cameraRegMsg = await cameraRegPromise;
    assert.strictEqual(cameraRegMsg.payload.status, 'REGISTERED');

    // 3.3 Connect Primary Parent Device B
    const parentBWs = new WebSocket(wsUrl);
    await new Promise((r) => parentBWs.on('open', r));

    const parentBJoinPromise = waitForMessage(parentBWs, (m) => m.type === 'JOIN_PARENT' && m.payload?.status === 'CONNECTED');
    const cameraParentBNotify = waitForMessage(cameraWs, (m) => m.type === 'JOIN_PARENT' && m.targetId === 'DEVICE_B_PARENT');

    parentBWs.send(JSON.stringify({
      type: 'JOIN_PARENT',
      sessionId: sessionId,
      senderRole: 'PARENT',
      senderId: 'DEVICE_B_PARENT',
      payload: { pairingCode: pairingCode, parentName: 'Dad Phone' },
      timestamp: Date.now(),
    }));

    const [parentBMsg, camBMsg] = await Promise.all([parentBJoinPromise, cameraParentBNotify]);
    assert.strictEqual(parentBMsg.payload.assignedRole, 'PRIMARY');
    assert.strictEqual(camBMsg.payload.targetParentId, 'DEVICE_B_PARENT');

    // 3.4 Connect Secondary Parent (Web Viewer) Device C
    const parentCWs = new WebSocket(wsUrl);
    await new Promise((r) => parentCWs.on('open', r));

    const parentCJoinPromise = waitForMessage(parentCWs, (m) => m.type === 'JOIN_PARENT' && m.payload?.status === 'CONNECTED');
    const cameraParentCNotify = waitForMessage(cameraWs, (m) => m.type === 'JOIN_PARENT' && m.targetId === 'DEVICE_C_WEB');

    parentCWs.send(JSON.stringify({
      type: 'JOIN_PARENT',
      sessionId: sessionId,
      senderRole: 'PARENT',
      senderId: 'DEVICE_C_WEB',
      payload: { pairingCode: pairingCode, parentName: 'Web Browser Viewer' },
      timestamp: Date.now(),
    }));

    const [parentCMsg, camCMsg] = await Promise.all([parentCJoinPromise, cameraParentCNotify]);
    assert.strictEqual(parentCMsg.payload.assignedRole, 'VIEWER');
    assert.strictEqual(camCMsg.payload.assignedRole, 'VIEWER');

    // 3.5 SDP OFFER from Camera A -> Targeted to Parent B
    const parentBOfferPromise = waitForMessage(parentBWs, (m) => m.type === 'OFFER');
    cameraWs.send(JSON.stringify({
      type: 'OFFER',
      sessionId: sessionId,
      senderRole: 'CAMERA',
      senderId: 'DEVICE_A_CAM',
      targetId: 'DEVICE_B_PARENT',
      payload: { sdp: 'v=0\r\no=camera 100 2 IN IP4 127.0.0.1\r\ns=Test Stream', type: 'offer' },
      timestamp: Date.now(),
    }));
    const parentBOffer = await parentBOfferPromise;
    assert.strictEqual(parentBOffer.payload.type, 'offer');
    assert.strictEqual(parentBOffer.senderId, 'DEVICE_A_CAM');

    // 3.6 SDP ANSWER from Parent B -> Routed to Camera A
    const cameraAnswerPromise = waitForMessage(cameraWs, (m) => m.type === 'ANSWER');
    parentBWs.send(JSON.stringify({
      type: 'ANSWER',
      sessionId: sessionId,
      senderRole: 'PARENT',
      senderId: 'DEVICE_B_PARENT',
      targetId: 'DEVICE_A_CAM',
      payload: { sdp: 'v=0\r\no=parentB 100 2 IN IP4 127.0.0.1\r\ns=Test Answer', type: 'answer' },
      timestamp: Date.now(),
    }));
    const camAnswer = await cameraAnswerPromise;
    assert.strictEqual(camAnswer.payload.type, 'answer');
    assert.strictEqual(camAnswer.senderId, 'DEVICE_B_PARENT');

    // 3.7 ICE Candidates Exchange
    const parentBCandidatePromise = waitForMessage(parentBWs, (m) => m.type === 'ICE_CANDIDATE');
    cameraWs.send(JSON.stringify({
      type: 'ICE_CANDIDATE',
      sessionId: sessionId,
      senderRole: 'CAMERA',
      senderId: 'DEVICE_A_CAM',
      targetId: 'DEVICE_B_PARENT',
      payload: { sdpMid: '0', sdpMLineIndex: 0, sdp: 'candidate:1 1 UDP 2122260223 192.168.1.50 50000 typ host' },
      timestamp: Date.now(),
    }));
    const pBCand = await parentBCandidatePromise;
    assert.strictEqual(pBCand.payload.sdpMid, '0');

    // 3.8 Control Commands: Primary Parent B can send commands
    const cameraControlPromise = waitForMessage(cameraWs, (m) => m.type === 'CONTROL_COMMAND');
    parentBWs.send(JSON.stringify({
      type: 'CONTROL_COMMAND',
      sessionId: sessionId,
      senderRole: 'PARENT',
      senderId: 'DEVICE_B_PARENT',
      payload: { action: 'TOGGLE_TORCH', enabled: true },
      timestamp: Date.now(),
    }));
    const camControl = await cameraControlPromise;
    assert.strictEqual(camControl.payload.action, 'TOGGLE_TORCH');
    assert.strictEqual(camControl.payload.enabled, true);

    // 3.9 Control Commands: Viewer Parent C is rejected with PERMISSION_DENIED
    const parentCErrorPromise = waitForMessage(parentCWs, (m) => m.type === 'ERROR' && m.payload?.code === 'PERMISSION_DENIED');
    parentCWs.send(JSON.stringify({
      type: 'CONTROL_COMMAND',
      sessionId: sessionId,
      senderRole: 'PARENT',
      senderId: 'DEVICE_C_WEB',
      payload: { action: 'SWITCH_CAMERA' },
      timestamp: Date.now(),
    }));
    const pCError = await parentCErrorPromise;
    assert.strictEqual(pCError.payload.code, 'PERMISSION_DENIED');

    // 3.10 Device Status Broadcast to ALL parents
    const pBStatusPromise = waitForMessage(parentBWs, (m) => m.type === 'DEVICE_STATUS');
    const pCStatusPromise = waitForMessage(parentCWs, (m) => m.type === 'DEVICE_STATUS');
    cameraWs.send(JSON.stringify({
      type: 'DEVICE_STATUS',
      sessionId: sessionId,
      senderRole: 'CAMERA',
      senderId: 'DEVICE_A_CAM',
      payload: { batteryLevel: 95, isCharging: true, thermalStatus: 'NORMAL', resolution: '1080p' },
      timestamp: Date.now(),
    }));
    const [statB, statC] = await Promise.all([pBStatusPromise, pCStatusPromise]);
    assert.strictEqual(statB.payload.batteryLevel, 95);
    assert.strictEqual(statC.payload.batteryLevel, 95);

    // 3.11 Primary Parent B Disconnects -> Parent C is promoted to PRIMARY via ROLE_UPDATE
    const parentCPromotionPromise = waitForMessage(parentCWs, (m) => m.type === 'ROLE_UPDATE');
    parentBWs.close();
    const promotionMsg = await parentCPromotionPromise;
    assert.strictEqual(promotionMsg.payload.role, 'PRIMARY');

    // Clean up
    cameraWs.close();
    parentCWs.close();
  });
});
