/* Fiber website: animations, screenshot viewer and download links. No dependencies. */
(function () {
  "use strict";

  document.documentElement.classList.remove("no-js");
  var reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  /* ---------- download buttons (newest release) and download count (all releases) ---------- */
  fetch("https://api.github.com/repos/hubileja1/fiber/releases?per_page=100")
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (releases) {
      if (!Array.isArray(releases)) return;
      var downloads = 0;
      releases.forEach(function (rel) {
        (rel.assets || []).forEach(function (a) {
          if (/\.(exe|jar)$/.test(a.name)) downloads += a.download_count || 0;
        });
      });
      var counter = document.getElementById("downloads");
      if (counter && downloads > 0) {
        counter.textContent = downloads.toLocaleString("en-US") + (downloads === 1 ? " download" : " downloads");
        counter.hidden = false;
      }
      var release = releases.filter(function (rel) { return !rel.draft && !rel.prerelease; })[0];
      if (!release || !release.assets) return;
      release.assets.forEach(function (a) {
        if (/^fiber-installer-.*\.exe$/.test(a.name)) {
          ["download-exe", "download-exe-2"].forEach(function (id) {
            var el = document.getElementById(id);
            if (el) el.href = a.browser_download_url;
          });
        }
        if (/^fiber-installer-.*\.jar$/.test(a.name)) document.getElementById("download-jar").href = a.browser_download_url;
      });
      document.getElementById("version").textContent = release.name || release.tag_name;
    })
    .catch(function () { /* the buttons keep pointing at the latest release page */ });

  /* ---------- video: YouTube loads only after a click ---------- */
  var play = document.getElementById("video-play");
  if (play) {
    play.addEventListener("click", function () {
      var frame = document.createElement("iframe");
      frame.src = "https://www.youtube-nocookie.com/embed/" + play.getAttribute("data-youtube") + "?autoplay=1&rel=0";
      frame.title = "Fiber trailer";
      frame.allow = "autoplay; encrypted-media; picture-in-picture; fullscreen";
      frame.allowFullscreen = true;
      play.replaceWith(frame);
    });
  }

  /* ---------- navigation ---------- */
  var nav = document.getElementById("nav");
  function onScroll() { nav.classList.toggle("scrolled", window.scrollY > 12); }
  window.addEventListener("scroll", onScroll, { passive: true });
  onScroll();

  var toggle = document.getElementById("menu-toggle");
  var menu = document.getElementById("menu");
  toggle.addEventListener("click", function () {
    var open = toggle.getAttribute("aria-expanded") !== "true";
    toggle.setAttribute("aria-expanded", String(open));
    menu.classList.toggle("open", open);
  });
  menu.addEventListener("click", function (e) {
    if (e.target.tagName === "A") {
      toggle.setAttribute("aria-expanded", "false");
      menu.classList.remove("open");
    }
  });

  /* ---------- links to a FAQ entry open it ---------- */
  function openTarget() {
    var el = location.hash && document.getElementById(location.hash.slice(1));
    if (el && el.tagName === "DETAILS") el.open = true;
  }
  window.addEventListener("hashchange", openTarget);
  openTarget();

  /* ---------- reveal on scroll + counters ---------- */
  function countUp(el) {
    var target = Number(el.getAttribute("data-count"));
    var prefix = el.getAttribute("data-prefix") || "";
    var suffix = el.getAttribute("data-suffix") || "";
    if (reduceMotion) { el.textContent = prefix + target + suffix; return; }
    var start = performance.now();
    var duration = 1400;
    (function frame(now) {
      var t = Math.min(1, (now - start) / duration);
      var eased = 1 - Math.pow(1 - t, 3);
      el.textContent = prefix + Math.round(target * eased) + suffix;
      if (t < 1) requestAnimationFrame(frame);
    })(start);
  }

  var revealed = document.querySelectorAll(".reveal");
  if ("IntersectionObserver" in window && !reduceMotion) {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.isIntersecting) return;
        entry.target.classList.add("in");
        entry.target.querySelectorAll("[data-count]").forEach(countUp);
        io.unobserve(entry.target);
      });
    }, { threshold: 0.12, rootMargin: "0px 0px -40px 0px" });
    revealed.forEach(function (el) { io.observe(el); });
  } else {
    revealed.forEach(function (el) { el.classList.add("in"); });
    document.querySelectorAll("[data-count]").forEach(countUp);
  }

  /* ---------- cursor glow on cards ---------- */
  document.querySelectorAll(".card").forEach(function (card) {
    card.addEventListener("pointermove", function (e) {
      var r = card.getBoundingClientRect();
      card.style.setProperty("--mx", (e.clientX - r.left) + "px");
      card.style.setProperty("--my", (e.clientY - r.top) + "px");
    });
  });

  /* ---------- loading screen demo ---------- */
  var fill = document.getElementById("demo-fill");
  var text = document.getElementById("demo-text");
  var MODS = 53;
  if (reduceMotion) {
    fill.style.width = "72%";
    text.textContent = "Loading mods 38 / " + MODS;
  } else {
    var cycle = 5200;
    var demoStart = performance.now();
    (function demo(now) {
      var t = ((now - demoStart) % cycle) / cycle;
      var p = Math.min(1, t / 0.78);                // fill for 78 % of the cycle, then hold
      var eased = p < 1 ? 1 - Math.pow(1 - p, 2.2) : 1;
      fill.style.width = (eased * 100).toFixed(1) + "%";
      text.textContent = "Loading mods " + Math.floor(eased * MODS) + " / " + MODS;
      fill.parentElement.style.opacity = t > 0.92 ? String(1 - (t - 0.92) / 0.08) : "1";
      requestAnimationFrame(demo);
    })(demoStart);
  }

  /* ---------- flowing fibers in the hero ---------- */
  var canvas = document.getElementById("fibers");
  var ctx = canvas.getContext("2d");
  var fibers = [];
  var w = 0, h = 0, dpr = 1, running = true;

  function resize() {
    dpr = Math.min(window.devicePixelRatio || 1, 2);
    w = canvas.clientWidth;
    h = canvas.clientHeight;
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    var count = w < 700 ? 9 : 16;
    fibers = [];
    for (var i = 0; i < count; i++) {
      fibers.push({
        y: h * (0.15 + 0.7 * Math.random()),
        amp: 40 + Math.random() * 120,
        freq: 0.6 + Math.random() * 1.4,
        speed: 0.08 + Math.random() * 0.18,
        phase: Math.random() * Math.PI * 2,
        width: 0.8 + Math.random() * 1.8,
        alpha: 0.12 + Math.random() * 0.35,
        tilt: (Math.random() - 0.5) * 0.5
      });
    }
  }

  function draw(time) {
    ctx.clearRect(0, 0, w, h);
    ctx.globalCompositeOperation = "lighter";
    var t = time / 1000;
    fibers.forEach(function (f) {
      var grad = ctx.createLinearGradient(0, 0, w, 0);
      grad.addColorStop(0, "rgba(34, 211, 238, 0)");
      grad.addColorStop(0.25, "rgba(34, 211, 238," + f.alpha + ")");
      grad.addColorStop(0.75, "rgba(167, 139, 250," + f.alpha + ")");
      grad.addColorStop(1, "rgba(167, 139, 250, 0)");
      ctx.beginPath();
      var steps = 48;
      for (var s = 0; s <= steps; s++) {
        var x = (s / steps) * w;
        var u = s / steps;
        var y = f.y + f.tilt * (x - w / 2)
          + Math.sin(u * Math.PI * f.freq * 2 + t * f.speed * 6 + f.phase) * f.amp * 0.6
          + Math.sin(u * Math.PI * f.freq * 0.7 - t * f.speed * 3 + f.phase * 2) * f.amp * 0.4;
        if (s === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
      }
      ctx.strokeStyle = grad;
      ctx.lineWidth = f.width * 5;                  // soft glow
      ctx.globalAlpha = 0.18;
      ctx.stroke();
      ctx.lineWidth = f.width;                      // bright core
      ctx.globalAlpha = 1;
      ctx.stroke();
    });
    ctx.globalCompositeOperation = "source-over";
  }

  function loop(time) {
    if (!running) return;
    draw(time);
    requestAnimationFrame(loop);
  }

  resize();
  window.addEventListener("resize", function () { resize(); if (reduceMotion) draw(0); });
  if (reduceMotion) {
    draw(0);
  } else {
    // only animate while the hero is on screen and the tab is visible
    var heroVisible = true;
    var setRunning = function () {
      var shouldRun = heroVisible && !document.hidden;
      if (shouldRun && !running) { running = true; requestAnimationFrame(loop); }
      running = shouldRun;
    };
    if ("IntersectionObserver" in window) {
      new IntersectionObserver(function (e) { heroVisible = e[0].isIntersecting; setRunning(); }).observe(canvas);
    }
    document.addEventListener("visibilitychange", setRunning);
    requestAnimationFrame(loop);
  }

  /* ---------- screenshot viewer ---------- */
  var shots = Array.prototype.slice.call(document.querySelectorAll(".shot"));
  var box = document.getElementById("lightbox");
  var img = document.getElementById("lb-img");
  var caption = document.getElementById("lb-caption");
  var current = 0;
  var opener = null;

  function show(i) {
    current = (i + shots.length) % shots.length;
    var src = shots[current].querySelector("img");
    img.style.animation = "none";
    void img.offsetWidth;                          // restart the zoom-in animation
    img.style.animation = "";
    img.src = src.src;
    img.alt = src.alt;
    caption.textContent = shots[current].querySelector(".shot-label").textContent + "  ·  " + (current + 1) + " / " + shots.length;
  }

  function open(i) {
    opener = document.activeElement;
    show(i);
    if (typeof box.showModal === "function") box.showModal(); else box.setAttribute("open", "");
    document.body.style.overflow = "hidden";
  }

  function close() {
    if (typeof box.close === "function") box.close(); else box.removeAttribute("open");
  }

  box.addEventListener("close", function () {
    document.body.style.overflow = "";
    if (opener) opener.focus();
  });

  shots.forEach(function (s, i) { s.addEventListener("click", function () { open(i); }); });
  document.getElementById("lb-close").addEventListener("click", close);
  document.getElementById("lb-prev").addEventListener("click", function () { show(current - 1); });
  document.getElementById("lb-next").addEventListener("click", function () { show(current + 1); });
  box.addEventListener("click", function (e) { if (e.target === box) close(); });
  box.addEventListener("keydown", function (e) {
    if (e.key === "ArrowLeft") { show(current - 1); e.preventDefault(); }
    if (e.key === "ArrowRight") { show(current + 1); e.preventDefault(); }
  });

  var touchX = null;
  box.addEventListener("touchstart", function (e) { touchX = e.touches[0].clientX; }, { passive: true });
  box.addEventListener("touchend", function (e) {
    if (touchX === null) return;
    var dx = e.changedTouches[0].clientX - touchX;
    if (Math.abs(dx) > 50) show(current + (dx < 0 ? 1 : -1));
    touchX = null;
  });
})();
