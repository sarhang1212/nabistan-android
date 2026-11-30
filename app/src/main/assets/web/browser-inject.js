/* Nabistan browser: runs inside every web page opened in the Nabistan browser.
   It finds what is being said in the video on the page, and hands it to the app so the avatar can sign it:
   1. captions/subtitles the site already shows (YouTube and any video with a subtitle track): no delay, no cost;
   2. otherwise the sound of the video itself;
   and it slows or pauses the video a moment when the avatar falls behind. */
(function () {
  if (window.__nabInit) { window.__nabInit(); return; }
  var T = "__TOKEN__", B = window.__nabPage;
  if (!B) return;
  function send(m, a, b) { try { if (b !== undefined) B[m](T, a, b); else if (a !== undefined) B[m](T, a); else B[m](T); } catch (e) {} }

  var mode = "auto";            // auto | captions | video | off  (set by the app)
  window.__nabMode = function (m) { mode = m; };

  /* ---------- 1. captions ---------- */
  var shown = "", buf = "", flushT = 0, lastCapAt = 0;
  function flush() { if (buf) { send("captions", buf, location.hostname); buf = ""; } }
  function onCap(t) {
    t = (t || "").replace(/\s+/g, " ").trim();
    if (!t || t === shown) return;
    var add = t;
    if (shown && t.indexOf(shown) === 0) add = t.slice(shown.length);
    else if (shown) {
      // rolling captions: the old line moves up and a new one appears under it
      for (var k = Math.min(shown.length, t.length); k > 0; k--) {
        if (t.indexOf(shown.slice(shown.length - k)) === 0) { add = t.slice(k); break; }
      }
    }
    shown = t; lastCapAt = Date.now();
    add = add.trim();
    if (!add || mode === "video" || mode === "off") return;
    buf += (buf ? " " : "") + add;
    clearTimeout(flushT);
    if (/[.!?؟。]$/.test(buf) || buf.split(" ").length >= 10) flush(); else flushT = setTimeout(flush, 900);
  }
  function readCaps() {
    var els = document.querySelectorAll(".ytp-caption-segment");
    var s = ""; for (var i = 0; i < els.length; i++) s += " " + els[i].textContent;
    if (s.trim()) return s;
    // any video with a subtitle track (WebVTT): the cues showing now
    var vs = document.getElementsByTagName("video");
    for (var j = 0; j < vs.length; j++) {
      var tt = vs[j].textTracks; if (!tt) continue;
      for (var n = 0; n < tt.length; n++) {
        var tr = tt[n];
        if (tr.kind !== "subtitles" && tr.kind !== "captions") continue;
        if (tr.mode === "disabled") tr.mode = "hidden";
        var c = tr.activeCues; if (!c || !c.length) continue;
        var out = ""; for (var q = 0; q < c.length; q++) out += " " + (c[q].text || "").replace(/<[^>]+>/g, "");
        return out;
      }
    }
    return null;
  }
  // YouTube: switch its captions on (Kurdish first, then the video's own language)
  var ytTried = "";
  function ytCaptions() {
    var p = document.getElementById("movie_player");
    if (!p || !p.getOption) return;
    var vid = (location.search.match(/[?&]v=([^&]+)/) || [])[1] || location.pathname;
    if (ytTried === vid) return;
    try {
      if (p.loadModule) p.loadModule("captions");
      var list = p.getOption("captions", "tracklist") || [];
      if (!list.length) return;
      ytTried = vid;
      var cur = p.getOption("captions", "track");
      if (cur && cur.languageCode) return;
      var pick = null;
      for (var i = 0; i < list.length; i++) if (/^(ckb|ku)/.test(list[i].languageCode)) pick = list[i];
      if (!pick) for (var k = 0; k < list.length; k++) if (list[k].kind !== "asr") { pick = list[k]; break; }
      if (!pick) pick = list[0];
      p.setOption("captions", "track", { languageCode: pick.languageCode });
    } catch (e) {}
  }

  /* ---------- 2. the video's own sound ---------- */
  var ac = null, hooked = [], playing = false, zeroSince = 0, playSince = 0, sentNoAudio = false;
  function canHook(v) {
    var s = v.currentSrc || v.src || "";
    if (!s) return false;
    if (s.indexOf("blob:") === 0 || s.indexOf("data:") === 0) return true;   // streamed by the page itself
    try { return new URL(s, location.href).origin === location.origin || v.crossOrigin != null; } catch (e) { return false; }
  }
  function b64(int16) {
    var u8 = new Uint8Array(int16.buffer), s = "";
    for (var i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
    return btoa(s);
  }
  function hook(v) {
    if (hooked.indexOf(v) >= 0) return;
    if (!canHook(v)) { if (!sentNoAudio) { sentNoAudio = true; send("noAudio"); } return; }
    hooked.push(v);
    try {
      ac = ac || new (window.AudioContext || window.webkitAudioContext)();
      var src = ac.createMediaElementSource(v);
      src.connect(ac.destination);                       // you still hear the video
      var sp = ac.createScriptProcessor(4096, 1, 1), g = ac.createGain();
      g.gain.value = 0; src.connect(sp); sp.connect(g); g.connect(ac.destination);
      var ratio = ac.sampleRate / 16000;
      sp.onaudioprocess = function (e) {
        if (v.paused || mode === "off" || mode === "captions") return;
        if (Date.now() - lastCapAt < 6000 && mode !== "video") return;   // captions are doing the work
        var x = e.inputBuffer.getChannelData(0), n = Math.floor(x.length / ratio), out = new Int16Array(n), peak = 0;
        for (var i = 0; i < n; i++) {
          var a = 0, s0 = Math.floor(i * ratio), s1 = Math.min(x.length, Math.floor((i + 1) * ratio));
          for (var j = s0; j < s1; j++) a += x[j];
          a = a / Math.max(1, s1 - s0);
          var w = Math.max(-1, Math.min(1, a)); if (Math.abs(w) > peak) peak = Math.abs(w);
          out[i] = w * 32767;
        }
        // a video from another site gives only silence here: then the app listens with the microphone
        if (peak === 0) { if (!zeroSince) zeroSince = Date.now(); if (Date.now() - zeroSince > 4000 && !sentNoAudio) { sentNoAudio = true; send("noAudio"); } return; }
        zeroSince = 0;
        send("audio", b64(out));
      };
      var wake = function () { if (ac && ac.state !== "running") ac.resume(); };
      v.addEventListener("play", wake); document.addEventListener("touchend", wake, true); wake();
    } catch (e) { if (!sentNoAudio) { sentNoAudio = true; send("noAudio"); } }
  }

  /* ---------- 3. keep the video and the avatar together ---------- */
  var ours = { rate: false, paused: [] };
  window.__nabSync = function (level) {
    var vs = document.getElementsByTagName("video");
    for (var i = 0; i < vs.length; i++) {
      var v = vs[i];
      if (level >= 2) { if (!v.paused) { v.pause(); ours.paused.push(v); } }
      else if (level === 1) { if (v.playbackRate === 1) { v.playbackRate = 0.8; ours.rate = true; } }
      else {
        if (ours.rate && v.playbackRate === 0.8) v.playbackRate = 1;
        if (ours.paused.indexOf(v) >= 0) { var pr = v.play(); if (pr && pr.catch) pr.catch(function () {}); }
      }
    }
    if (level === 0) { ours.rate = false; ours.paused = []; }
  };

  /* ---------- watch the page ---------- */
  var lastState = "";
  function tick() {
    var vs = document.getElementsByTagName("video"), any = false;
    for (var i = 0; i < vs.length; i++) if (!vs[i].paused && !vs[i].ended && vs[i].readyState > 2) { any = true; break; }
    if (any && !playing) playSince = Date.now();
    playing = any;
    if (location.hostname.indexOf("youtube.") >= 0) ytCaptions();
    var t = readCaps(); if (t != null) onCap(t);
    var hasCap = Date.now() - lastCapAt < 6000;
    var state = !any ? "idle" : (hasCap && mode !== "video") ? "captions" : "video";
    // no captions after a few seconds of playing: use the video's sound
    if (any && state === "video" && mode !== "captions" && mode !== "off" && Date.now() - playSince > (mode === "video" ? 0 : 3500)) {
      for (var k = 0; k < vs.length; k++) if (!vs[k].paused) hook(vs[k]);
    }
    if (state !== lastState) { lastState = state; send("state", state); }
  }
  setInterval(tick, 250);
  window.__nabInit = function () { sentNoAudio = false; tick(); };
  tick();
})();
