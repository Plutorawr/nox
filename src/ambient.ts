// Small square specks of dust drifting slowly upward behind everything.
import { moving } from "./motion";

interface Speck { x: number; y: number; depth: number; wobble: number }

export function dust(canvas: HTMLCanvasElement) {
  const g = canvas.getContext("2d")!;
  let w = 0, h = 0;
  let specks: Speck[] = [];

  function resize() {
    w = canvas.width = window.innerWidth;
    h = canvas.height = window.innerHeight;
    specks = Array.from({ length: Math.round((w * h) / 20000) }, () => ({
      x: Math.random() * w, y: Math.random() * h, depth: 0.3 + Math.random() ** 2, wobble: Math.random() * 9,
    }));
    paint(0);
  }

  function paint(t: number) {
    g.clearRect(0, 0, w, h);
    for (const s of specks) {
      const size = Math.max(2, Math.round(s.depth * 6));
      g.fillStyle = `rgba(214, 211, 255, ${(0.16 + 0.3 * s.depth * (0.6 + 0.4 * Math.sin(t + s.wobble))).toFixed(2)})`;
      g.fillRect(Math.round(s.x), Math.round(s.y), size, size);
    }
  }

  let last = performance.now();
  function frame(now: number) {
    requestAnimationFrame(frame);
    if (now - last < 33) return; // 30 times a second is plenty for dust
    const dt = Math.min(0.1, (now - last) / 1000);
    last = now;
    if (!moving()) return;
    const t = now / 1000;
    for (const s of specks) {
      s.y -= 16 * s.depth * dt;
      s.x += Math.sin(t * 0.4 + s.wobble) * 3.6 * dt;
      if (s.y < -8) {
        s.y = h + 8;
        s.x = Math.random() * w;
      }
    }
    paint(t);
  }

  resize();
  window.addEventListener("resize", resize);
  requestAnimationFrame(frame);
}
