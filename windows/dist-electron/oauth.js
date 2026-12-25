"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.startGoogleLoopbackOAuth = startGoogleLoopbackOAuth;
exports.startFirebaseBrowserSignIn = startFirebaseBrowserSignIn;
const crypto_1 = __importDefault(require("crypto"));
const fs_1 = __importDefault(require("fs"));
const http_1 = __importDefault(require("http"));
const path_1 = __importDefault(require("path"));
const url_1 = require("url");
const electron_1 = require("electron");
function base64UrlEncode(buf) {
    return buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
/**
 * Secure system-browser Google OAuth 2.0 + PKCE loopback flow for Desktop apps.
 * Never embeds or requires a client secret in the Electron bundle.
 */
async function startGoogleLoopbackOAuth(clientId) {
    const cleanClientId = clientId.trim();
    if (!cleanClientId) {
        throw new Error("VITE_GOOGLE_DESKTOP_CLIENT_ID is not configured.");
    }
    const state = base64UrlEncode(crypto_1.default.randomBytes(24));
    const codeVerifier = base64UrlEncode(crypto_1.default.randomBytes(48));
    const codeChallenge = base64UrlEncode(crypto_1.default.createHash("sha256").update(codeVerifier).digest());
    return new Promise((resolve, reject) => {
        let settled = false;
        let timeoutId;
        const cleanup = (server) => {
            if (timeoutId)
                clearTimeout(timeoutId);
            server.close();
        };
        const server = http_1.default.createServer(async (req, res) => {
            if (settled)
                return;
            try {
                const parsed = new url_1.URL(req.url || "/", "http://127.0.0.1");
                if (parsed.pathname !== "/callback") {
                    res.writeHead(404);
                    res.end("Not found");
                    return;
                }
                const error = parsed.searchParams.get("error");
                const returnedState = parsed.searchParams.get("state");
                const code = parsed.searchParams.get("code");
                if (error) {
                    throw new Error(`Google Sign-In was cancelled (${error}).`);
                }
                if (returnedState !== state) {
                    throw new Error("Security check failed (OAuth state mismatch).");
                }
                if (!code) {
                    throw new Error("Missing authorization code from Google.");
                }
                const addr = server.address();
                const port = typeof addr === "object" && addr ? addr.port : 0;
                const redirectUri = `http://127.0.0.1:${port}/callback`;
                const tokenRes = await fetch("https://oauth2.googleapis.com/token", {
                    method: "POST",
                    headers: { "Content-Type": "application/x-www-form-urlencoded" },
                    body: new URLSearchParams({
                        client_id: cleanClientId,
                        code,
                        code_verifier: codeVerifier,
                        grant_type: "authorization_code",
                        redirect_uri: redirectUri
                    }).toString()
                });
                const tokenJson = (await tokenRes.json());
                if (!tokenRes.ok || (!tokenJson.id_token && !tokenJson.access_token)) {
                    throw new Error(tokenJson.error_description || tokenJson.error || "Could not complete Google token exchange.");
                }
                res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
                res.end("<!doctype html><html><body style='background:#09090B;color:#F4F4F5;font-family:system-ui;display:flex;align-items:center;justify-content:center;height:100vh;margin:0'><div><h2 style='color:#EF4444'>WYZE Signed In</h2><p>You can close this browser tab and return to WYZE Desktop.</p></div></body></html>");
                settled = true;
                cleanup(server);
                resolve({
                    idToken: tokenJson.id_token,
                    accessToken: tokenJson.access_token
                });
            }
            catch (err) {
                settled = true;
                res.writeHead(400, { "Content-Type": "text/html; charset=utf-8" });
                res.end("<!doctype html><html><body style='background:#09090B;color:#F4F4F5;font-family:system-ui;display:flex;align-items:center;justify-content:center;height:100vh;margin:0'><div><h2 style='color:#EF4444'>Sign-In Incomplete</h2><p>Return to WYZE Desktop to try again.</p></div></body></html>");
                cleanup(server);
                reject(err instanceof Error ? err : new Error("Google OAuth failed."));
            }
        });
        server.listen(0, "127.0.0.1", () => {
            const addr = server.address();
            if (!addr || typeof addr === "string") {
                settled = true;
                cleanup(server);
                reject(new Error("Could not bind loopback OAuth callback server."));
                return;
            }
            const redirectUri = `http://127.0.0.1:${addr.port}/callback`;
            const authUrl = new url_1.URL("https://accounts.google.com/o/oauth2/v2/auth");
            authUrl.searchParams.set("client_id", cleanClientId);
            authUrl.searchParams.set("redirect_uri", redirectUri);
            authUrl.searchParams.set("response_type", "code");
            authUrl.searchParams.set("scope", "openid email profile");
            authUrl.searchParams.set("state", state);
            authUrl.searchParams.set("code_challenge", codeChallenge);
            authUrl.searchParams.set("code_challenge_method", "S256");
            authUrl.searchParams.set("prompt", "select_account");
            timeoutId = setTimeout(() => {
                if (!settled) {
                    settled = true;
                    cleanup(server);
                    reject(new Error("Google Sign-In timed out. Please try again."));
                }
            }, 120_000);
            electron_1.shell.openExternal(authUrl.toString()).catch((err) => {
                if (!settled) {
                    settled = true;
                    cleanup(server);
                    reject(err instanceof Error ? err : new Error("Could not open system browser."));
                }
            });
        });
        server.on("error", (err) => {
            if (!settled) {
                settled = true;
                cleanup(server);
                reject(err);
            }
        });
    });
}
const MIME_MAP = {
    ".html": "text/html; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".mjs": "application/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".svg": "image/svg+xml",
    ".ico": "image/x-icon",
    ".woff2": "font/woff2"
};
function safeCompareState(a, b) {
    const bufA = Buffer.from(a, "utf8");
    const bufB = Buffer.from(b, "utf8");
    if (bufA.length !== bufB.length)
        return false;
    return crypto_1.default.timingSafeEqual(bufA, bufB);
}
/**
 * Opens a temporary loopback server on 127.0.0.1 serving the bundled Firebase auth-bridge.html
 * page inside the user's real OS browser (Chrome/Edge/Firefox). Avoids Electron's popup block,
 * file:// origin restrictions, embedded WebView blocks, and requires no OAuth client secret.
 */
async function startFirebaseBrowserSignIn(distDir) {
    const resolvedRoot = path_1.default.resolve(distDir);
    const bridgeHtml = path_1.default.join(resolvedRoot, "auth-bridge.html");
    if (!fs_1.default.existsSync(bridgeHtml)) {
        throw new Error("auth-bridge.html is missing from dist/. Run npm run build and rebuild the app.");
    }
    const state = base64UrlEncode(crypto_1.default.randomBytes(24));
    return new Promise((resolve, reject) => {
        let settled = false;
        let timeoutId;
        let boundPort = 0;
        const cleanup = (server) => {
            if (timeoutId)
                clearTimeout(timeoutId);
            server.close();
        };
        const server = http_1.default.createServer((req, res) => {
            const method = req.method || "GET";
            const parsed = new url_1.URL(req.url || "/", `http://localhost:${boundPort || 80}`);
            if (method === "POST" && parsed.pathname === "/__wyze_auth_callback") {
                const origin = String(req.headers.origin || "");
                const allowedOrigins = new Set([
                    `http://localhost:${boundPort}`,
                    `http://127.0.0.1:${boundPort}`
                ]);
                if (origin && !allowedOrigins.has(origin)) {
                    res.writeHead(403, { "Content-Type": "application/json" });
                    res.end(JSON.stringify({ error: "Forbidden origin" }));
                    return;
                }
                let body = "";
                let tooLarge = false;
                req.on("data", (chunk) => {
                    body += chunk.toString("utf8");
                    if (body.length > 32_768) {
                        tooLarge = true;
                        req.destroy();
                    }
                });
                req.on("end", () => {
                    if (settled || tooLarge) {
                        if (!res.writableEnded) {
                            res.writeHead(413);
                            res.end();
                        }
                        return;
                    }
                    try {
                        const payload = JSON.parse(body);
                        const returnedState = typeof payload.state === "string" ? payload.state : "";
                        if (!returnedState || !safeCompareState(returnedState, state)) {
                            res.writeHead(403, { "Content-Type": "application/json" });
                            res.end(JSON.stringify({ error: "Invalid state" }));
                            return;
                        }
                        const idToken = typeof payload.idToken === "string" ? payload.idToken.trim() : "";
                        const accessToken = typeof payload.accessToken === "string" ? payload.accessToken.trim() : "";
                        if (!idToken && !accessToken) {
                            const errMsg = typeof payload.error === "string" && payload.error
                                ? payload.error
                                : "Google Sign-In did not return credentials.";
                            res.writeHead(400, { "Content-Type": "application/json" });
                            res.end(JSON.stringify({ error: errMsg }));
                            return;
                        }
                        res.writeHead(200, { "Content-Type": "application/json" });
                        res.end(JSON.stringify({ ok: true }));
                        settled = true;
                        setTimeout(() => cleanup(server), 300);
                        resolve({
                            idToken: idToken || undefined,
                            accessToken: accessToken || undefined
                        });
                    }
                    catch {
                        res.writeHead(400, { "Content-Type": "application/json" });
                        res.end(JSON.stringify({ error: "Invalid JSON payload" }));
                    }
                });
                return;
            }
            if (method !== "GET" && method !== "HEAD") {
                res.writeHead(405);
                res.end();
                return;
            }
            let rawRel;
            try {
                rawRel = decodeURIComponent(parsed.pathname === "/" ? "/auth-bridge.html" : parsed.pathname);
            }
            catch {
                res.writeHead(400);
                res.end("Bad request");
                return;
            }
            const candidate = path_1.default.resolve(resolvedRoot, `.${rawRel}`);
            if (!candidate.startsWith(resolvedRoot + path_1.default.sep) && candidate !== bridgeHtml) {
                res.writeHead(403);
                res.end("Forbidden");
                return;
            }
            fs_1.default.stat(candidate, (err, stat) => {
                if (err || !stat.isFile()) {
                    res.writeHead(404);
                    res.end("Not found");
                    return;
                }
                const ext = path_1.default.extname(candidate).toLowerCase();
                res.writeHead(200, {
                    "Content-Type": MIME_MAP[ext] || "application/octet-stream",
                    "Cache-Control": "no-store"
                });
                if (method === "HEAD") {
                    res.end();
                    return;
                }
                fs_1.default.createReadStream(candidate).pipe(res);
            });
        });
        server.listen(0, "127.0.0.1", () => {
            const addr = server.address();
            if (!addr || typeof addr === "string") {
                settled = true;
                cleanup(server);
                reject(new Error("Could not start local Sign-In server."));
                return;
            }
            boundPort = addr.port;
            // Use "localhost" so Firebase Auth's default authorized domain matches automatically
            const signInUrl = `http://localhost:${boundPort}/auth-bridge.html?state=${encodeURIComponent(state)}`;
            timeoutId = setTimeout(() => {
                if (!settled) {
                    settled = true;
                    cleanup(server);
                    reject(new Error("Google Sign-In timed out. Please try again."));
                }
            }, 120_000);
            electron_1.shell.openExternal(signInUrl).catch((err) => {
                if (!settled) {
                    settled = true;
                    cleanup(server);
                    reject(err instanceof Error ? err : new Error("Could not open your web browser."));
                }
            });
        });
        server.on("error", (err) => {
            if (!settled) {
                settled = true;
                cleanup(server);
                reject(err);
            }
        });
    });
}
