"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.config = void 0;
const dotenv_1 = __importDefault(require("dotenv"));
dotenv_1.default.config();
exports.config = {
    port: parseInt(process.env.PORT || '8080', 10),
    host: process.env.HOST || '0.0.0.0',
    pairingTtlMs: parseInt(process.env.PAIRING_TTL_MS || '300000', 10), // 5 minutes default
    cleanupIntervalMs: 60000, // 1 minute
    iceServers: [
        {
            urls: [
                'stun:stun.l.google.com:19302',
                'stun:stun1.l.google.com:19302',
                'stun:stun2.l.google.com:19302'
            ]
        },
        ...(process.env.TURN_SERVER_URL
            ? [
                {
                    urls: process.env.TURN_SERVER_URL,
                    username: process.env.TURN_USERNAME || 'babymonitor',
                    credential: process.env.TURN_PASSWORD || 'secretturnpassword'
                }
            ]
            : [])
    ]
};
//# sourceMappingURL=config.js.map