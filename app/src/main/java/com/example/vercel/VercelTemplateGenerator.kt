package com.example.vercel

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class VercelTemplateFile(
    val path: String,
    val title: String,
    val content: String
)

object VercelTemplateGenerator {

    fun getAllFiles(): List<VercelTemplateFile> = listOf(
        VercelTemplateFile(
            path = "public/index.html",
            title = "Live Slideshow & Fast Photo Viewer (public/index.html)",
            content = INDEX_HTML
        ),
        VercelTemplateFile(
            path = "api/frame.js",
            title = "JPEG Frame Receiver API (api/frame.js)",
            content = FRAME_JS
        ),
        VercelTemplateFile(
            path = "vercel.json",
            title = "Vercel Config (vercel.json)",
            content = VERCEL_JSON
        ),
        VercelTemplateFile(
            path = "README.md",
            title = "Documentation (README.md)",
            content = README_MD
        )
    )

    fun getDeployableFiles(): List<VercelTemplateFile> =
        getAllFiles().filter { it.path != "README.md" }

    fun writeZipArchive(outputStream: OutputStream) {
        ZipOutputStream(outputStream).use { zip ->
            for (file in getAllFiles()) {
                zip.putNextEntry(ZipEntry(file.path))
                zip.write(file.content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private const val VERCEL_JSON = """{
  "version": 2,
  "regions": ["fra1"],
  "headers": [
    {
      "source": "/api/(.*)",
      "headers": [
        { "key": "Access-Control-Allow-Origin", "value": "*" },
        { "key": "Access-Control-Allow-Methods", "value": "GET,POST,DELETE,OPTIONS" },
        { "key": "Access-Control-Allow-Headers", "value": "Content-Type" },
        { "key": "Cache-Control", "value": "no-store, no-cache, must-revalidate" }
      ]
    }
  ]
}
"""

    private const val FRAME_JS = """// Direct JPEG Slideshow & Fast Photo endpoint for Free Vercel Hobby Plan ($0/mo)
// Supports both zero-config warm memory AND optional free Vercel KV / Upstash Redis.

const rooms = globalThis.__vercelCamFrames || (globalThis.__vercelCamFrames = new Map());
const instanceId = globalThis.__vercelCamInstanceId || (globalThis.__vercelCamInstanceId = Math.random().toString(36).slice(2, 6));
const TTL_MS = 2 * 60 * 60 * 1000;
const TTL_SEC = 7200;
const VIEWER_ACTIVE_MS = 20 * 1000;

function getRedisConfig() {
  const url = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL || "";
  const token = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN || "";
  return url && token ? { url: url.replace(/\/+$/, ""), token } : null;
}

async function redisCmd(cfg, args) {
  const res = await fetch(cfg.url, {
    method: "POST",
    headers: {
      Authorization: "Bearer " + cfg.token,
      "Content-Type": "application/json"
    },
    body: JSON.stringify(args)
  });
  if (!res.ok) throw new Error("Redis HTTP " + res.status);
  const data = await res.json();
  return data.result;
}

function cleanup() {
  const now = Date.now();
  for (const [key, val] of rooms.entries()) {
    if (now - val.updatedAt > TTL_MS) rooms.delete(key);
  }
}

function countActiveViewers(entry, now) {
  if (!entry.viewers) return 0;
  let count = 0;
  for (const [vid, ts] of entry.viewers.entries()) {
    if (now - ts <= VIEWER_ACTIVE_MS) count++;
    else entry.viewers.delete(vid);
  }
  return count;
}

function findLatestPublicRoom() {
  let bestKey = null;
  let bestUpdated = 0;
  for (const [key, val] of rooms.entries()) {
    if (!val.pin && val.imageBase64 && val.updatedAt > bestUpdated) {
      bestUpdated = val.updatedAt;
      bestKey = key;
    }
  }
  return bestKey;
}

module.exports = async function handler(req, res) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET,POST,DELETE,OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type");
  res.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");

  if (req.method === "OPTIONS") {
    return res.status(200).end();
  }

  cleanup();
  const now = Date.now();
  const redis = getRedisConfig();
  const storageMode = redis ? "vercel-redis" : ("vercel-memory:" + instanceId);

  if (req.method === "GET" && req.query.ping === "1") {
    return res.status(200).json({
      ok: true,
      mode: storageMode,
      activeRooms: rooms.size,
      timestamp: now
    });
  }

  let body = req.body;
  if (typeof body === "string" && body.trim()) {
    try { body = JSON.parse(body); } catch { return res.status(400).json({ error: "Invalid JSON" }); }
  }

  let roomId = String((req.query.room || (body && body.room) || "")).trim().toUpperCase();
  const pin = String((req.query.pin || (body && body.pin) || "")).trim();

  if (!roomId && req.method === "GET") {
    roomId = "CAM01";
  }

  if (!roomId) {
    return res.status(400).json({ error: "Missing room parameter" });
  }

  if (req.method === "DELETE") {
    rooms.delete(roomId);
    if (redis) {
      try { await redisCmd(redis, ["DEL", "vercelcam:room:" + roomId]); } catch {}
    }
    return res.status(200).json({ ok: true, deleted: roomId });
  }

  if (req.method === "POST") {
    const { imageBase64, cameraName, seq, width, height, intervalSec, modeTag } = body || {};
    if (!imageBase64) {
      return res.status(400).json({ error: "Missing imageBase64" });
    }

    const existing = rooms.get(roomId) || {
      pin: pin || "",
      viewers: new Map(),
      seq: 0
    };
    if (existing.pin && pin && existing.pin !== pin) {
      return res.status(403).json({ error: "Invalid room PIN" });
    }

    const nextSeq = Number(seq) || (existing.seq + 1);
    existing.pin = pin || "";
    existing.imageBase64 = imageBase64;
    existing.cameraName = cameraName || "Camera";
    existing.seq = nextSeq;
    existing.width = Number(width) || 0;
    existing.height = Number(height) || 0;
    existing.intervalSec = Number(intervalSec) || 5;
    existing.modeTag = modeTag || "slideshow";
    existing.updatedAt = now;
    rooms.set(roomId, existing);

    if (redis) {
      const payloadStr = JSON.stringify({
        pin: existing.pin,
        imageBase64: existing.imageBase64,
        cameraName: existing.cameraName,
        seq: nextSeq,
        width: existing.width,
        height: existing.height,
        intervalSec: existing.intervalSec,
        modeTag: existing.modeTag,
        updatedAt: now
      });
      await redisCmd(redis, ["SET", "vercelcam:room:" + roomId, payloadStr, "EX", TTL_SEC]);
      await redisCmd(redis, ["SET", "vercelcam:latest_room", roomId, "EX", TTL_SEC]);
    }

    return res.status(200).json({
      ok: true,
      seq: nextSeq,
      mode: storageMode,
      activeViewers: countActiveViewers(existing, now),
      timestamp: now
    });
  }

  if (req.method === "GET") {
    const allowAuto = req.query.auto === "1";
    let entry = rooms.get(roomId);
    let resolvedRoom = roomId;

    if ((!entry || !entry.imageBase64) && redis) {
      try {
        let raw = await redisCmd(redis, ["GET", "vercelcam:room:" + roomId]);
        if (!raw && allowAuto) {
          const latestRoom = await redisCmd(redis, ["GET", "vercelcam:latest_room"]);
          if (latestRoom) {
            raw = await redisCmd(redis, ["GET", "vercelcam:room:" + latestRoom]);
            if (raw) resolvedRoom = latestRoom;
          }
        }
        if (raw) {
          const parsed = JSON.parse(raw);
          entry = {
            ...parsed,
            viewers: (rooms.get(resolvedRoom) && rooms.get(resolvedRoom).viewers) || new Map()
          };
          rooms.set(resolvedRoom, entry);
        }
      } catch {}
    }

    if ((!entry || !entry.imageBase64) && allowAuto) {
      const latestKey = findLatestPublicRoom();
      if (latestKey) {
        entry = rooms.get(latestKey);
        resolvedRoom = latestKey;
      }
    }

    if (!entry || !entry.imageBase64) {
      return res.status(404).json({
        error: "Waiting for first frame",
        room: roomId,
        mode: storageMode
      });
    }
    if (entry.pin && entry.pin !== pin) {
      return res.status(403).json({ error: "Invalid room PIN" });
    }

    const viewerId = String(req.query.vid || req.headers["x-forwarded-for"] || "anon");
    entry.viewers.set(viewerId, now);
    const activeViewers = countActiveViewers(entry, now);

    const since = Number(req.query.since || 0);
    if (since > 0 && entry.seq <= since) {
      return res.status(200).json({
        ok: true,
        changed: false,
        room: resolvedRoom,
        mode: storageMode,
        seq: entry.seq,
        intervalSec: entry.intervalSec,
        modeTag: entry.modeTag || "slideshow",
        activeViewers
      });
    }

    return res.status(200).json({
      ok: true,
      changed: true,
      room: resolvedRoom,
      mode: storageMode,
      seq: entry.seq,
      cameraName: entry.cameraName,
      width: entry.width,
      height: entry.height,
      intervalSec: entry.intervalSec,
      modeTag: entry.modeTag || "slideshow",
      timestamp: entry.updatedAt,
      activeViewers,
      imageBase64: entry.imageBase64
    });
  }

  return res.status(405).json({ error: "Method not allowed" });
};
"""

    private const val INDEX_HTML = """<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>vercel-cam — Live Slideshow & Fast Photo</title>
  <style>
    :root {
      color-scheme: light dark;
      --bg: #090b0e;
      --bg-glow: #151b26;
      --surface: #12161d;
      --input-bg: #0d1016;
      --stage-bg: #040507;
      --border: #272d38;
      --red: #ff3b30;
      --green: #10b981;
      --amber: #f59e0b;
      --text: #f3f4f6;
      --muted: #9ca3af;
      --pill-bg: rgba(18, 22, 29, 0.85);
      --pill-border: rgba(255, 255, 255, 0.12);
    }
    @media (prefers-color-scheme: light) {
      :root {
        --bg: #f4f6fa;
        --bg-glow: #e4eaf3;
        --surface: #ffffff;
        --input-bg: #f1f5f9;
        --stage-bg: #0f172a;
        --border: #d0d8e4;
        --red: #e11d48;
        --green: #059669;
        --amber: #d97706;
        --text: #0f172a;
        --muted: #475569;
        --pill-bg: rgba(15, 23, 42, 0.78);
        --pill-border: rgba(255, 255, 255, 0.16);
      }
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      min-height: 100vh;
      background: radial-gradient(circle at top, var(--bg-glow) 0%, var(--bg) 65%);
      color: var(--text);
      font-family: Inter, system-ui, -apple-system, sans-serif;
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 16px;
    }
    .shell {
      width: 100%;
      max-width: 1080px;
      display: flex;
      flex-direction: column;
      gap: 12px;
    }
    .topbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      background: var(--surface);
      border: 1px solid var(--border);
      border-radius: 14px;
      padding: 12px 16px;
    }
    .brand { display: flex; align-items: center; gap: 10px; font-weight: 700; letter-spacing: -0.02em; }
    .dot { width: 10px; height: 10px; border-radius: 50%; background: var(--amber); }
    .dot.live { background: var(--red); box-shadow: 0 0 12px var(--red); }
    .dot.ok { background: var(--green); box-shadow: 0 0 10px var(--green); }
    .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }
    .controls { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    input, button {
      background: var(--input-bg);
      color: var(--text);
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 8px 12px;
      font-size: 13px;
    }
    button { cursor: pointer; font-weight: 600; }
    button.primary { background: var(--red); border-color: var(--red); color: #ffffff; }
    .stage {
      position: relative;
      background: var(--stage-bg);
      border: 1px solid var(--border);
      border-radius: 18px;
      overflow: hidden;
      min-height: 360px;
      aspect-ratio: 16 / 9;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    img#slideImg {
      width: 100%;
      height: 100%;
      object-fit: contain;
      display: none;
    }
    .empty-msg {
      color: #cbd5e1;
      font-size: 14px;
      text-align: center;
      padding: 24px;
      max-width: 560px;
      line-height: 1.5;
    }
    .hud-top {
      position: absolute;
      top: 12px; left: 12px; right: 12px;
      display: flex;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 8px;
      pointer-events: none;
    }
    .pill {
      background: var(--pill-bg);
      color: #f8fafc;
      border: 1px solid var(--pill-border);
      backdrop-filter: blur(8px);
      padding: 6px 10px;
      border-radius: 999px;
      font-size: 12px;
      display: inline-flex;
      align-items: center;
      gap: 6px;
    }
    .progress-bar {
      position: absolute;
      bottom: 0; left: 0; right: 0;
      height: 3px;
      background: rgba(255,255,255,0.08);
    }
    .progress-fill {
      height: 100%;
      width: 0%;
      background: var(--green);
      transition: width 0.2s linear;
    }
  </style>
</head>
<body>
  <div class="shell">
    <div class="topbar">
      <div class="brand">
        <span id="statusDot" class="dot"></span>
        <span>vercel-cam</span>
        <span id="statusText" class="mono" style="color:var(--muted)">Connecting...</span>
      </div>
      <div class="controls">
        <input id="roomInput" class="mono" placeholder="ROOM (CAM01)" style="width:115px;text-transform:uppercase" />
        <input id="pinInput" class="mono" placeholder="PIN (opt.)" style="width:90px" />
        <button id="connectBtn" class="primary">Watch</button>
        <button id="pauseBtn">Pause</button>
        <button id="saveBtn">Save Frame</button>
        <button id="fsBtn">Fullscreen</button>
        <button id="langBtn" class="mono">RU</button>
      </div>
    </div>

    <div class="stage" id="stage">
      <div class="empty-msg" id="emptyMsg">
        Connecting to Vercel... Waiting for Slideshow or Fast Photo frames from your phone.
      </div>
      <img id="slideImg" alt="Live camera frame" />
      <div class="hud-top">
        <div class="pill"><span id="camLabel">Camera: waiting</span></div>
        <div class="pill mono" id="statsLabel">Waiting • --</div>
      </div>
      <div class="progress-bar"><div id="progressFill" class="progress-fill"></div></div>
    </div>
  </div>

  <script>
    const i18n = {
      en: {
        connecting: "Connecting...",
        watch: "Watch",
        pause: "Pause",
        resume: "Resume",
        save: "Save Frame",
        fullscreen: "Fullscreen",
        pinPlaceholder: "PIN (opt.)",
        emptyMsg: "Connecting to Vercel... Waiting for Slideshow or Fast Photo frames from your phone.",
        camWaiting: "Camera: waiting",
        camPrefix: "Camera: ",
        framePrefix: "Frame #",
        waitingStream: "Waiting for frame",
        badPin: "Invalid room PIN",
        switchBtn: "RU"
      },
      ru: {
        connecting: "Подключение...",
        watch: "Смотреть",
        pause: "Пауза",
        resume: "Продолжить",
        save: "Сохранить кадр",
        fullscreen: "Полный экран",
        pinPlaceholder: "PIN (опц.)",
        emptyMsg: "Подключение к Vercel... Ожидание кадров слайд-шоу или быстрой фото-серии с телефона.",
        camWaiting: "Камера: ожидание",
        camPrefix: "Камера: ",
        framePrefix: "Кадр #",
        waitingStream: "Ожидание кадра",
        badPin: "Неверный PIN комнаты",
        switchBtn: "EN"
      }
    };

    const params = new URLSearchParams(location.search);
    const hasExplicitRoom = Boolean(params.get("room"));
    let lang = params.get("lang") === "ru" ? "ru" : "en";

    const roomInput = document.getElementById("roomInput");
    const pinInput = document.getElementById("pinInput");
    const statusDot = document.getElementById("statusDot");
    const statusText = document.getElementById("statusText");
    const camLabel = document.getElementById("camLabel");
    const statsLabel = document.getElementById("statsLabel");
    const slideImg = document.getElementById("slideImg");
    const emptyMsg = document.getElementById("emptyMsg");
    const progressFill = document.getElementById("progressFill");
    const connectBtn = document.getElementById("connectBtn");
    const pauseBtn = document.getElementById("pauseBtn");
    const saveBtn = document.getElementById("saveBtn");
    const fsBtn = document.getElementById("fsBtn");
    const langBtn = document.getElementById("langBtn");

    roomInput.value = (params.get("room") || "CAM01").toUpperCase();
    pinInput.value = params.get("pin") || "";

    const viewerId = "v_" + Math.random().toString(36).slice(2, 10);
    let currentSeq = 0;
    let frameTimer = null;
    let barTimer = null;
    let paused = false;
    let lastFrameTime = Date.now();
    let expectedIntervalMs = 5000;
    let lastDataUrl = "";
    let lastCameraName = "";

    function applyLang() {
      const t = i18n[lang];
      document.documentElement.lang = lang;
      pinInput.placeholder = t.pinPlaceholder;
      connectBtn.textContent = t.watch;
      pauseBtn.textContent = paused ? t.resume : t.pause;
      saveBtn.textContent = t.save;
      fsBtn.textContent = t.fullscreen;
      emptyMsg.textContent = t.emptyMsg;
      langBtn.textContent = t.switchBtn;
      camLabel.textContent = lastCameraName ? (t.camPrefix + lastCameraName) : t.camWaiting;
    }

    function setStatus(text, state) {
      statusText.textContent = text;
      statusDot.className = "dot" + (state ? " " + state : "");
    }

    function formatSecLabel(sec) {
      if (sec < 1) return Math.round(1 / Math.max(0.1, sec)) + " fps";
      if (sec >= 3600 && sec % 3600 === 0) return (sec / 3600) + "h";
      if (sec >= 60 && sec % 60 === 0) return (sec / 60) + "m";
      return sec + "s";
    }

    function showSlideMode() {
      slideImg.style.display = "block";
      emptyMsg.style.display = "none";
    }

    function rescheduleFramePoll(intervalSec, modeTag) {
      let desiredMs = 1500;
      if (modeTag === "fast-photo") desiredMs = 140;
      else if (intervalSec >= 30) desiredMs = 5000;
      else if (intervalSec >= 10) desiredMs = 3000;
      if (frameTimer && frameTimer._ms === desiredMs) return;
      clearInterval(frameTimer);
      frameTimer = setInterval(fetchFrame, desiredMs);
      frameTimer._ms = desiredMs;
    }

    async function fetchFrame() {
      if (paused) return;
      const t = i18n[lang];
      const room = roomInput.value.trim().toUpperCase() || "CAM01";
      const pin = pinInput.value.trim();

      try {
        const autoFlag = hasExplicitRoom ? "0" : "1";
        const url = "/api/frame?room=" + encodeURIComponent(room) +
          "&pin=" + encodeURIComponent(pin) +
          "&since=" + currentSeq +
          "&auto=" + autoFlag +
          "&vid=" + encodeURIComponent(viewerId);
        const res = await fetch(url, { cache: "no-store" });
        const data = await res.json().catch(() => ({}));

        if (res.status === 404) {
          if (currentSeq === 0) {
            const modeTag = data.mode ? (" [" + data.mode + "]") : "";
            setStatus(t.waitingStream + " (" + room + ")" + modeTag, "");
          }
          return;
        }
        if (res.status === 403) {
          setStatus(t.badPin, "");
          return;
        }
        if (!res.ok) return;

        if (data.room && data.room !== roomInput.value) {
          roomInput.value = data.room;
        }

        const intervalSec = Number(data.intervalSec) || 5;
        const modeTag = data.modeTag || "slideshow";
        expectedIntervalMs = modeTag === "fast-photo" ? Math.max(100, intervalSec * 1000) : intervalSec * 1000;
        rescheduleFramePoll(intervalSec, modeTag);

        if (data.changed && data.imageBase64) {
          currentSeq = data.seq || (currentSeq + 1);
          lastFrameTime = Date.now();
          lastDataUrl = "data:image/jpeg;base64," + data.imageBase64;
          lastCameraName = data.cameraName || "Camera";
          slideImg.src = lastDataUrl;
          showSlideMode();

          camLabel.textContent = t.camPrefix + lastCameraName;
          const approxKb = Math.round((data.imageBase64.length * 3) / 4 / 1024);
          const timeStr = new Date(data.timestamp || Date.now()).toLocaleTimeString();
          statsLabel.textContent = t.framePrefix + currentSeq + " • " + (data.width || "?") + "x" + (data.height || "?") + " • " + approxKb + " KB • " + timeStr;
          const labelTag = modeTag === "fast-photo" ? "FAST" : "LIVE";
          setStatus(labelTag + " (" + formatSecLabel(intervalSec) + ") • " + (data.mode || ""), "live");
        }
      } catch {}
    }

    function startWatching() {
      currentSeq = 0;
      clearInterval(frameTimer);
      clearInterval(barTimer);
      frameTimer = null;

      setStatus(i18n[lang].connecting, "ok");
      fetchFrame();
      rescheduleFramePoll(5, "slideshow");
      barTimer = setInterval(() => {
        if (paused || currentSeq === 0) return;
        const pct = Math.min(100, ((Date.now() - lastFrameTime) / expectedIntervalMs) * 100);
        progressFill.style.width = pct.toFixed(0) + "%";
      }, 150);
    }

    connectBtn.onclick = () => startWatching();
    pauseBtn.onclick = () => {
      paused = !paused;
      pauseBtn.textContent = paused ? i18n[lang].resume : i18n[lang].pause;
      if (!paused) fetchFrame();
    };
    saveBtn.onclick = () => {
      if (!lastDataUrl) return;
      const a = document.createElement("a");
      a.href = lastDataUrl;
      a.download = "vercel-cam-" + roomInput.value + "-snap.jpg";
      a.click();
    };
    fsBtn.onclick = () => {
      const stage = document.getElementById("stage");
      if (!document.fullscreenElement) stage.requestFullscreen?.();
      else document.exitFullscreen?.();
    };
    langBtn.onclick = () => {
      lang = lang === "en" ? "ru" : "en";
      applyLang();
      fetchFrame();
    };

    applyLang();
    startWatching();
  </script>
</body>
</html>
"""

    private const val README_MD = """# vercel-cam — Live Slideshow & Fast Photo on Free Vercel

Broadcast live JPEG frames directly from any Android phone camera (rear, ultra-wide, front, USB) to your free Vercel Hobby account:
1. **Slideshow (1s–1h)**: Low-bandwidth JPEG interval updates (`1s–3600s`) for long monitoring and timelapses.
2. **Fast Photo (1–10 fps)**: Rapid HTTP JPEG frames via `/api/frame` for faster visual updates.

## Optional Upstash Redis (Recommended for Multi-Container Reliability)
If another device gets stuck on **Waiting** while streaming:
1. Open your project on `https://vercel.com/` → **Storage** → **Create Database** → **Upstash Redis** (Free tier).
2. Connect it to your project — `/api/frame.js` will automatically persist frames across all Vercel serverless instances.
"""
}
