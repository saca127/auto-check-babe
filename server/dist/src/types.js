"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.PairingState = void 0;
var PairingState;
(function (PairingState) {
    PairingState["CREATED"] = "CREATED";
    PairingState["WAITING_FOR_PARENT"] = "WAITING_FOR_PARENT";
    PairingState["PARENT_CONNECTING"] = "PARENT_CONNECTING";
    PairingState["AUTHENTICATING"] = "AUTHENTICATING";
    PairingState["CONNECTED"] = "CONNECTED";
    PairingState["DISCONNECTED"] = "DISCONNECTED";
    PairingState["EXPIRED"] = "EXPIRED";
    PairingState["CLOSED"] = "CLOSED";
})(PairingState || (exports.PairingState = PairingState = {}));
//# sourceMappingURL=types.js.map