"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.PairingManager = void 0;
const ws_1 = require("ws");
const uuid_1 = require("uuid");
const crypto_1 = __importDefault(require("crypto"));
const types_1 = require("../types");
const config_1 = require("../config");
class PairingManager {
    sessions = new Map(); // key: sessionId
    codeToSessionId = new Map(); // key: 6-digit code -> sessionId
    cleanupTimer;
    constructor() {
        this.cleanupTimer = setInterval(() => this.cleanupExpiredSessions(), config_1.config.cleanupIntervalMs);
    }
    createSession(cameraId, cameraName, serverUrl, customPass) {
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
        const sessionId = `SESSION-${(0, uuid_1.v4)().substring(0, 8).toUpperCase()}`;
        const authToken = crypto_1.default.randomBytes(32).toString('hex');
        const now = Date.now();
        const expiresAt = now + config_1.config.pairingTtlMs;
        const trimmedPass = customPass?.trim() || undefined;
        const session = {
            sessionId,
            pairingCode,
            customPass: trimmedPass,
            cameraId,
            cameraName,
            createdAt: now,
            expiresAt,
            state: types_1.PairingState.WAITING_FOR_PARENT,
            authToken,
            parents: new Map(),
        };
        this.sessions.set(sessionId, session);
        this.codeToSessionId.set(pairingCode, sessionId);
        if (trimmedPass) {
            this.codeToSessionId.set(trimmedPass, sessionId);
        }
        const qrPayload = {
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
    getSessionById(sessionId) {
        const session = this.sessions.get(sessionId);
        if (!session)
            return undefined;
        // If camera is actively connected or session is already CONNECTED, keep alive
        const isCameraActive = session.cameraWs && session.cameraWs.readyState === 1;
        if (session.state === types_1.PairingState.CONNECTED || isCameraActive) {
            return session;
        }
        if (Date.now() > session.expiresAt) {
            session.state = types_1.PairingState.EXPIRED;
            return undefined;
        }
        return session;
    }
    getSessionByCode(code) {
        const normalizedCode = code.replace(/\s+/g, '').trim();
        const sessionId = this.codeToSessionId.get(normalizedCode);
        if (!sessionId)
            return undefined;
        return this.getSessionById(sessionId);
    }
    getSessionByCameraId(cameraId) {
        for (const session of this.sessions.values()) {
            if (session.cameraId === cameraId) {
                return session;
            }
        }
        return undefined;
    }
    regenerateCode(sessionId) {
        const session = this.sessions.get(sessionId);
        if (!session)
            return undefined;
        // Remove old dynamic code mapping
        this.codeToSessionId.delete(session.pairingCode);
        // Generate new code
        let newCode = this.generate6DigitCode();
        while (this.codeToSessionId.has(newCode)) {
            newCode = this.generate6DigitCode();
        }
        session.pairingCode = newCode;
        session.expiresAt = Date.now() + config_1.config.pairingTtlMs;
        session.state = types_1.PairingState.WAITING_FOR_PARENT;
        this.codeToSessionId.set(newCode, sessionId);
        // Ensure customPass is also mapped
        if (session.customPass) {
            this.codeToSessionId.set(session.customPass, sessionId);
        }
        return session;
    }
    addParent(sessionId, parentId, parentName, ws) {
        const session = this.sessions.get(sessionId);
        if (!session)
            return undefined;
        // Check if there is already an active PRIMARY parent
        let hasPrimary = false;
        for (const p of session.parents.values()) {
            if (p.role === 'PRIMARY' && p.ws.readyState === ws_1.WebSocket.OPEN && p.parentId !== parentId) {
                hasPrimary = true;
                break;
            }
        }
        const role = hasPrimary ? 'VIEWER' : 'PRIMARY';
        const parent = {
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
        session.state = types_1.PairingState.CONNECTED;
        return { parent, isNewPrimary: role === 'PRIMARY' };
    }
    removeParent(sessionId, parentId) {
        const session = this.sessions.get(sessionId);
        if (!session)
            return {};
        const removed = session.parents.get(parentId);
        if (removed) {
            session.parents.delete(parentId);
        }
        let newPrimary;
        // If the removed parent was PRIMARY, promote the next oldest connected VIEWER to PRIMARY
        if (removed?.role === 'PRIMARY' && session.parents.size > 0) {
            for (const p of session.parents.values()) {
                if (p.ws.readyState === ws_1.WebSocket.OPEN) {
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
            session.state = types_1.PairingState.WAITING_FOR_PARENT;
            session.parentId = undefined;
            session.parentName = undefined;
            session.parentWs = undefined;
        }
        return { removed, newPrimary };
    }
    getParent(sessionId, parentId) {
        const session = this.sessions.get(sessionId);
        return session?.parents.get(parentId);
    }
    updateState(sessionId, state) {
        const session = this.sessions.get(sessionId);
        if (session) {
            session.state = state;
        }
    }
    removeSession(sessionId) {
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
                if (p.ws.readyState === ws_1.WebSocket.OPEN) {
                    p.ws.close();
                }
            }
            session.parents.clear();
            this.sessions.delete(sessionId);
        }
    }
    generate6DigitCode() {
        const num = Math.floor(100000 + Math.random() * 900000);
        return num.toString();
    }
    cleanupExpiredSessions() {
        const now = Date.now();
        for (const [sessionId, session] of this.sessions.entries()) {
            const isCameraActive = session.cameraWs && session.cameraWs.readyState === 1;
            if (now > session.expiresAt && session.state !== types_1.PairingState.CONNECTED && !isCameraActive) {
                this.codeToSessionId.delete(session.pairingCode);
                if (session.customPass) {
                    this.codeToSessionId.delete(session.customPass);
                }
                this.sessions.delete(sessionId);
            }
        }
    }
    destroy() {
        clearInterval(this.cleanupTimer);
        this.sessions.clear();
        this.codeToSessionId.clear();
    }
}
exports.PairingManager = PairingManager;
//# sourceMappingURL=PairingManager.js.map