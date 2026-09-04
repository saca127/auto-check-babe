import express from 'express';
import cors from 'cors';
import http from 'http';
import { WebSocketServer } from 'ws';
import { config } from './config';
import { PairingManager } from './pairing/PairingManager';
import { SignalingHandler } from './signaling/SignalingHandler';

import path from 'path';

const app = express();
app.use(cors());
app.use(express.json());

import fs from 'fs';

// Serve Static Web Parent App with multi-directory resolution
const possiblePublicDirs = [
  path.resolve(__dirname, '../../public'),
  path.resolve(__dirname, '../public'),
  path.resolve(process.cwd(), 'server/public'),
  path.resolve(process.cwd(), 'public')
];

for (const dir of possiblePublicDirs) {
  if (fs.existsSync(dir)) {
    app.use(express.static(dir));
  }
}

app.get('/', (req, res) => {
  for (const dir of possiblePublicDirs) {
    const indexFile = path.join(dir, 'index.html');
    if (fs.existsSync(indexFile)) {
      return res.sendFile(indexFile);
    }
  }
  res.send('Baby Monitor Signaling Server is Running. Public Web UI not found.');
});


const pairingManager = new PairingManager();
const signalingHandler = new SignalingHandler(pairingManager);

// HTTP Health & Diagnostics (Supports Render, Fly.io, Cloudflare, AWS ALB)
app.get(['/health', '/healthz', '/ping'], (req, res) => {
  res.json({
    status: 'ok',
    timestamp: Date.now(),
    uptime: process.uptime(),
  });
});

app.head('*', (req, res) => {
  res.status(200).end();
});

// REST API for ICE Servers configuration
app.get('/api/v1/ice-servers', (req, res) => {
  res.json({
    iceServers: config.iceServers,
  });
});

// REST API for App Version & Auto-Update Check
app.get('/api/v1/app/version', (req, res) => {
  const protocol = req.headers['x-forwarded-proto'] || req.protocol || 'http';
  const host = req.headers.host || `localhost:${config.port}`;
  const baseUrl = `${protocol}://${host}`;

  res.json({
    versionCode: 2,
    versionName: '1.2.1',
    downloadUrl: `${baseUrl}/BabyMonitor.apk`,
    bundleUrl: `${baseUrl}/BabyMonitor.aab`,
    releaseNotes: 'Bản cập nhật mới: Tự động hoá CI/CD, tính năng tự động cập nhật OTA In-App với đếm ngược 10s, bảo mật ẩn mật khẩu và nâng cấp hiệu năng truyền hình ảnh.',
    minSupportedVersion: 1,
    publishedAt: Date.now(),
  });
});

// Create new Pairing Session from Camera Device
app.post('/api/v1/pairing/create', (req, res) => {
  const { cameraId, cameraName, serverUrl, customPass } = req.body;

  if (!cameraId) {
    return res.status(400).json({ error: 'cameraId is required' });
  }

  const baseUrl = serverUrl || `http://${req.headers.host}`;
  const { session, qrPayload } = pairingManager.createSession(
    cameraId,
    cameraName || 'Baby Room Camera',
    baseUrl,
    customPass
  );

  return res.json({
    sessionId: session.sessionId,
    pairingCode: session.pairingCode,
    customPass: session.customPass,
    expiresAt: session.expiresAt,
    qrPayload,
    authToken: session.authToken,
  });
});

// Regenerate 6-digit code for existing Camera session
app.post('/api/v1/pairing/regenerate', (req, res) => {
  const { sessionId } = req.body;
  if (!sessionId) {
    return res.status(400).json({ error: 'sessionId is required' });
  }

  const updatedSession = pairingManager.regenerateCode(sessionId);
  if (!updatedSession) {
    return res.status(404).json({ error: 'Session not found' });
  }

  return res.json({
    sessionId: updatedSession.sessionId,
    pairingCode: updatedSession.pairingCode,
    customPass: updatedSession.customPass,
    expiresAt: updatedSession.expiresAt,
  });
});

// Verify 6-digit PIN before connecting WebSocket
app.post('/api/v1/pairing/verify', (req, res) => {
  const { pairingCode } = req.body;
  if (!pairingCode) {
    return res.status(400).json({ error: 'pairingCode is required' });
  }

  const session = pairingManager.getSessionByCode(pairingCode);
  if (!session) {
    return res.status(404).json({ error: 'Invalid or expired pairing code' });
  }

  return res.json({
    sessionId: session.sessionId,
    cameraId: session.cameraId,
    cameraName: session.cameraName,
    authToken: session.authToken,
    expiresAt: session.expiresAt,
  });
});

// Parent Login with Password or PIN
app.post('/api/v1/pairing/parent-login', (req, res) => {
  const { password, parentName, deviceId } = req.body;
  if (!password) {
    return res.status(400).json({ error: 'Vui lòng nhập mật khẩu hoặc mã PIN' });
  }

  const session = pairingManager.getSessionByCode(password);
  if (!session) {
    return res.status(404).json({ error: 'Mật khẩu không chính xác hoặc Camera phòng bé chưa bật' });
  }

  const resolvedParentName = (parentName && typeof parentName === 'string' && parentName.trim()) ? parentName.trim() : 'Ba Mẹ';

  return res.json({
    success: true,
    sessionId: session.sessionId,
    cameraId: session.cameraId,
    cameraName: session.cameraName,
    authToken: session.authToken,
    pairingCode: session.pairingCode,
    parentName: resolvedParentName,
    expiresAt: session.expiresAt,
  });
});

// Quick Reconnect for saved devices without needing PIN
app.post('/api/v1/pairing/quick-connect', (req, res) => {
  const { cameraId, token, sessionId } = req.body;
  let session = sessionId ? pairingManager.getSessionById(sessionId) : undefined;
  if (!session && cameraId) {
    session = pairingManager.getSessionByCameraId(cameraId);
  }

  if (!session) {
    return res.status(404).json({ error: 'Không tìm thấy phiên hoạt động của Camera này' });
  }

  // If token is provided, verify it
  if (token && token !== session.authToken) {
    return res.status(401).json({ error: 'Mã xác thực không hợp lệ' });
  }

  return res.json({
    sessionId: session.sessionId,
    pairingCode: session.pairingCode,
    cameraId: session.cameraId,
    cameraName: session.cameraName,
    authToken: session.authToken,
    expiresAt: session.expiresAt,
  });
});

const server = http.createServer(app);

// WebSocket Server attached to same HTTP port on /ws path
const wss = new WebSocketServer({ server, path: '/ws' });

wss.on('connection', (ws) => {
  signalingHandler.handleConnection(ws);
});

const listenPort = process.env.PORT ? parseInt(process.env.PORT, 10) : config.port;

server.listen(listenPort, '0.0.0.0', () => {
  console.log(`[BabyMonitor Server] Running on port ${listenPort}`);
  console.log(`[BabyMonitor WebSocket] Available at ws://0.0.0.0:${listenPort}/ws`);
});

export { app, server, pairingManager };
