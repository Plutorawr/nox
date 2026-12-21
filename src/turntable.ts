// Poses and lights the 3D player. It stands still at a slight angle and only
// spins while the game loads, then eases back. A fixed "studio" light from the
// upper left shades each face by how much it faces that light.

type Vec = [number, number, number];
const NORMALS: Record<string, Vec> = {
  front: [0, 0, 1], back: [0, 0, -1], right: [1, 0, 0], left: [-1, 0, 0], top: [0, -1, 0], bottom: [0, 1, 0],
};
const LIGHT: Vec = (() => {
  const v: Vec = [-0.45, -0.6, 0.66]; // upper left, in front (CSS y points down)
  const l = Math.hypot(...v);
  return [v[0] / l, v[1] / l, v[2] / l];
})();
const REST = -28; // resting angle, degrees
const TILT = -10;
const BUSY_SPEED = 80; // degrees per second while loading

export interface Turntable {
  /** Call after the figure's faces were rebuilt (new skin). */
  refresh(): void;
  setBusy(busy: boolean): void;
}

export function turntable(rig: HTMLElement): Turntable {
  let faces: { el: HTMLElement; n: Vec }[] = [];
  let ry = REST;
  let busy = false;
  let dirty = true;
  const still = window.matchMedia("(prefers-reduced-motion: reduce)");

  function draw() {
    rig.style.transform = `rotateX(${TILT}deg) rotateY(${ry.toFixed(2)}deg)`;
    const a = (TILT * Math.PI) / 180, b = (ry * Math.PI) / 180;
    const ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b);
    for (const f of faces) {
      const [x, y, z] = f.n;
      // CSS applies "rotateX() rotateY()" as: turn around Y first, then tilt around X.
      const x1 = cb * x + sb * z, z1 = -sb * x + cb * z;
      const y2 = ca * y - sa * z1, z2 = sa * y + ca * z1;
      if (z2 < -0.05) continue; // facing away: can't be seen
      const d = Math.max(0, x1 * LIGHT[0] + y2 * LIGHT[1] + z2 * LIGHT[2]);
      f.el.style.filter = `brightness(${(0.4 + 0.78 * d).toFixed(3)})`;
    }
  }

  let last = performance.now();
  function frame(now: number) {
    const dt = Math.min(0.05, (now - last) / 1000);
    last = now;
    if (busy && !still.matches) {
      ry += BUSY_SPEED * dt;
      dirty = true;
    } else if (ry !== REST) {
      // Ease forward to the resting angle (never spin backwards).
      const target = REST + Math.ceil((ry - REST) / 360) * 360;
      const step = Math.max(BUSY_SPEED * 0.4, (target - ry) * 2.5) * dt;
      ry = Math.min(target, ry + step);
      if (ry === target) ry = REST;
      dirty = true;
    }
    if (dirty) {
      draw();
      dirty = false;
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  return {
    refresh() {
      faces = [...rig.querySelectorAll<HTMLElement>("i[data-side]")].map((el) => ({ el, n: NORMALS[el.dataset.side!] }));
      dirty = true;
    },
    setBusy(b) {
      busy = b;
    },
  };
}
