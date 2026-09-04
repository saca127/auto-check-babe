import { WebSocket } from 'ws';
import { v4 as uuidv4 } from 'uuid';
import crypto from 'crypto';
import { PairingSession, PairingState, QRPairingPayload, ConnectedParent, ParentRole } from '../types';
import { config } from '../config';

export class PairingManager {
  private sessions = new Map<string, PairingSession>(); // key: sessionId
  private codeToSessionId = new Map<string, string>(); // key: 6-digit code -> sessionId
  private cleanupTimer: NodeJS.Timeout;

  constructor() {
    this.cleanupTimer = setInterval(() => this.cleanupExpiredSessions(), config.cleanupIntervalMs);
  }

  public createSession(
    cameraId: string,
    cameraName: string,
    serverUrl: string,
    customPass?: string
  ): { session: PairingSession; qrPayload: QRPairingPayload } {
    // Evict any previous session for the same cameraId to prevent ghost sessions
    const existingSession = this.getSessionByCameraId(cameraId);
    if (existingSession) {
      this.removeSession(existingSession.sessionId);
    }

    // Generate unique 6-digit PIN
    let pairingCode = this.generate6DigitCode();
    while (this.codeToSessionId.has(pairingCode)) {
      pairingCode = this.generate6DigitCode();
    }

    const sessionId = `SESSION-${uuidv4().substring(0, 8).toUpperCase()}`;
    const authToken = crypto.randomBytes(32).toString('hex');
    const now = Date.now();
    const expiresAt = now + config.pairingTtlMs;

    const trimmedPass = customPass?.trim() || undefined;

    const session: PairingSession = {
      sessionId,
      pairingCode,
      customPass: trimmedPass,
      cameraId,
      cameraName,
      createdAt: now,
      expiresAt,
      state: PairingState.WAITING_FOR_PARENT,
      authToken,
      parents: new Map(),
    };

    this.sessions.set(sessionId, session);
    this.codeToSessionId.set(pairingCode, sessionId);
    if (trimmedPass) {
      this.codeToSessionId.set(trimmedPass, sessionId);
    }

    const qrPayload: QRPairingPayload = {
      version: 1,
      sessionId,
      pairingCode,
      customPass: trimmedPass,
      cameraId,
      serverUrl,
      token: authToken,
      expiresAt,
    };

    return { session, qrPayload };
  }

  public getSessionById(sessionId: string): PairingSession | undefined {
    const session = this.sessions.get(sessionId);
    if (!session) return undefined;

    // If camera is actively connected or session is already CONNECTED, keep alive
    const isCameraActive = session.cameraWs && session.cameraWs.readyState === 1;
    if (session.state === PairingState.CONNECTED || isCameraActive) {
      return session;
    }

    if (Date.now() > session.expiresAt) {
      session.state = PairingState.EXPIRED;
      return undefined;
    }
    return session;
  }

  public getSessionByCode(code: string): PairingSession | undefined {
    const normalizedCode = code.replace(/\s+/g, '').trim();
    const sessionId = this.codeToSessionId.get(normalizedCode);
    if (!sessionId) return undefined;
    return this.getSessionById(sessionId);
  }

  public getSessionByCameraId(cameraId: string): PairingSession | undefined {
    for (const session of this.sessions.values()) {
      if (session.cameraId === cameraId) {
        return session;
      }
    }
    return undefined;
  }

  public regenerateCode(sessionId: string): PairingSession | undefined {
    const session = this.sessions.get(sessionId);
    if (!session) return undefined;

    // Remove old dynamic code mapping
    this.codeToSessionId.delete(session.pairingCode);

    // Generate new code
    let newCode = this.generate6DigitCode();
    while (this.codeToSessionId.has(newCode)) {
      newCode = this.generate6DigitCode();
    }

    session.pairingCode = newCode;
    session.expiresAt = Date.now() + config.pairingTtlMs;
    session.state = PairingState.WAITING_FOR_PARENT;
    this.codeToSessionId.set(newCode, sessionId);

    // Ensure customPass is also mapped
    if (session.customPass) {
      this.codeToSessionId.set(session.customPass, sessionId);
    }

    return session;
  }

  public addParent(
    sessionId: string,
    parentId: string,
    parentName: string,
    ws: WebSocket
  ): { parent: import('../types').ConnectedParent; isNewPrimary: boolean } | undefined {
    const session = this.sessions.get(sessionId);
    if (!session) return undefined;

    // Check if there is already an active PRIMARY parent
    let hasPrimary = false;
    for (const p of session.parents.values()) {
      if (p.role === 'PRIMARY' && p.ws.readyState === WebSocket.OPEN && p.parentId !== parentId) {
        hasPrimary = true;
        break;
      }
    }

    const role: import('../types').ParentRole = hasPrimary ? 'VIEWER' : 'PRIMARY';

    const parent: import('../types').ConnectedParent = {
      ws,
      parentId,
      parentName,
      role,
      connectedAt: Date.now(),
    };

    session.parents.set(parentId, parent);
    // Legacy support
    session.parentId = parentId;
    session.parentName = parentName;
    session.parentWs = ws;
    session.state = PairingState.CONNECTED;

    return { parent, isNewPrimary: role === 'PRIMARY' };
  }

  public removeParent(sessionId: string, parentId: string): { removed?: import('../types').ConnectedParent; newPrimary?: import('../types').ConnectedParent } {
    const session = this.sessions.get(sessionId);
    if (!session) return {};

    const removed = session.parents.get(parentId);
    if (removed) {
      session.parents.delete(parentId);
    }

    let newPrimary: import('../types').ConnectedParent | undefined;
    // If the removed parent was PRIMARY, promote the next oldest connected VIEWER to PRIMARY
    if (removed?.role === 'PRIMARY' && session.parents.size > 0) {
      for (const p of session.parents.values()) {
        if (p.ws.readyState === WebSocket.OPEN) {
          p.role = 'PRIMARY';
          newPrimary = p;
          session.parentId = p.parentId;
          session.parentName = p.parentName;
          session.parentWs = p.ws;
          break;
        }
      }
    }

    if (session.parents.size === 0) {
      session.state = PairingState.WAITING_FOR_PARENT;
      session.parentId = undefined;
      session.parentName = undefined;
      session.parentWs = undefined;
    }

    return { removed, newPrimary };
  }

  public getParent(sessionId: string, parentId: string): import('../types').ConnectedParent | undefined {
    const session = this.sessions.get(sessionId);
    return session?.parents.get(parentId);
  }

  public updateState(sessionId: string, state: PairingState): void {
    const session = this.sessions.get(sessionId);
    if (session) {
      session.state = state;
    }
  }

  public removeSession(sessionId: string): void {
    const session = this.sessions.get(sessionId);
    if (session) {
      this.codeToSessionId.delete(session.pairingCode);
      if (session.customPass) {
        this.codeToSessionId.delete(session.customPass);
      }
      if (session.cameraWs && session.cameraWs.readyState === session.cameraWs.OPEN) {
        session.cameraWs.close();
      }
      for (const p of session.parents.values()) {
        if (p.ws.readyState === WebSocket.OPEN) {
          p.ws.close();
        }
      }
      session.parents.clear();
      this.sessions.delete(sessionId);
    }
  }

  private generate6DigitCode(): string {
    const num = Math.floor(100000 + Math.random() * 900000);
    return num.toString();
  }

  private cleanupExpiredSessions(): void {
    const now = Date.now();
    for (const [sessionId, session] of this.sessions.entries()) {
      const isCameraActive = session.cameraWs && session.cameraWs.readyState === 1;
      if (now > session.expiresAt && session.state !== PairingState.CONNECTED && !isCameraActive) {
        this.codeToSessionId.delete(session.pairingCode);
        if (session.customPass) {
          this.codeToSessionId.delete(session.customPass);
        }
        this.sessions.delete(sessionId);
      }
    }
  }

  public destroy(): void {
    clearInterval(this.cleanupTimer);
    this.sessions.clear();
    this.codeToSessionId.clear();
  }
}
