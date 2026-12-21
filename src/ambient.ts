// A few faint specks of dust drifting slowly upward behind everything.

interface Speck { x: number; y: number; r: number; speed: number; alpha: number; wobble: number }

export function dust(canvas: HTMLCanvasElement) {
  const g = canvas.getContext("2d")!;
  const still = window.matchMedia("(prefers-reduced-motion: reduce)");
  let w = 0, h = 0;
  let specks: Speck[] = [];

  const make = (y = Math.random() * h): Speck => ({
    x: Math.random() * w, y,
    r: 0.6 + Math.random() * 1.4,
    speed: 4 + Math.random() * 10, // pixels per second
    alpha: 0.08 + Math.random() * 0.25,
    wobble: Math.random() * 6.28,
  });

  function resize() {
    const dpr = window.devicePixelRatio || 1;
    w = window.innerWidth;
    h = window.innerHeight;
    canvas.width = w * dpr;
    canvas.height = h * dpr;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    const count = Math.round((w * h) / 24000); // about 38 in a 1200×760 window
    specks = Array.from({ length: count }, () => make());
  }

  function paint() {
    g.clearRect(0, 0, w, h);
    for (const s of specks) {
      g.fillStyle = `rgba(214, 211, 255, ${s.alpha})`;
      g.beginPath();
      g.arc(s.x + Math.sin(s.wobble) * 6, s.y, s.r, 0, Math.PI * 2);
      g.fill();
    }
  }

  let last = performance.now();
  function frame(now: number) {
    const dt = Math.min(0.1, (now - last) / 1000);
    last = now;
    if (!still.matches) {
      for (const s of specks) {
        s.y -= s.speed * dt;
        s.wobble += dt * 0.5;
        if (s.y < -4) Object.assign(s, make(h + 4));
      }
      paint();
    }
    requestAnimationFrame(frame);
  }

  resize();
  paint();
  window.addEventListener("resize", () => {
    resize();
    paint();
  });
  requestAnimationFrame(frame);
}
