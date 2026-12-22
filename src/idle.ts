// Small life-like movement: the player's arms sway, its head follows the mouse,
// and the big name shifts slightly for depth. While the game loads, the player
// looks straight out of the screen at you.
import { motion, moving } from "./motion";

const LEVEL = 10; // the player is seen from slightly above; this lifts its eyes to meet yours

export function idle(rig: HTMLElement, word: HTMLElement) {
  let head: HTMLElement | null = null, armL: HTMLElement | null = null, armR: HTMLElement | null = null;
  const look = { x: 0, y: 0 }, goal = { x: 0, y: 0 }, shift = { x: 0, y: 0 };
  let lastMove = -1e9;
  let watching = false;

  window.addEventListener("pointermove", (e) => {
    const r = rig.getBoundingClientRect(), w = window.innerWidth, h = window.innerHeight;
    const headY = r.top - h * 0.25; // the rig's own point is at the hips
    goal.x = Math.max(-38, Math.min(38, ((e.clientX - r.left) / w) * 86)) + 10;
    goal.y = Math.max(-20, Math.min(16, ((headY - e.clientY) / h) * 35));
    shift.x = (0.5 - e.clientX / w) * 17;
    shift.y = (0.5 - e.clientY / h) * 8;
    lastMove = performance.now();
  });

  const pose = (el: HTMLElement | null, t: string) => el && (el.style.transform = t);
  let last = performance.now(), rested = false;
  function frame(now: number) {
    requestAnimationFrame(frame);
    const dt = Math.min(0.1, (now - last) / 1000);
    last = now;
    if (!moving()) {
      if (rested || motion.on) return; // asleep or hidden: hold this pose
      rested = true; // animations are off: take a neutral pose once, then do nothing
      look.x = 0;
      look.y = watching ? LEVEL : 0;
      pose(head, `rotateX(${look.y}deg)`);
      pose(armL, "");
      pose(armR, "");
      word.style.translate = "";
      return;
    }
    rested = false;
    const t = now / 1000;
    // With no mouse movement for a while, the player glances around on its own.
    const alone = now - lastMove > 5000;
    const tx = watching ? 0 : alone ? Math.sin(t * 0.5) * 16 * Math.sin(t * 0.21) : goal.x;
    const ty = watching ? LEVEL : alone ? Math.sin(t * 0.37) * 4 : goal.y;
    const k = 1 - Math.exp(-dt * 6);
    look.x += (tx - look.x) * k;
    look.y += (ty - look.y) * k;
    pose(head, `rotateY(${look.x.toFixed(2)}deg) rotateX(${look.y.toFixed(2)}deg)`);
    const a = 3 + Math.cos(t * 1.8) * 2.4, b = Math.sin(t * 1.34) * 3;
    pose(armL, `rotateZ(${a.toFixed(2)}deg) rotateX(${b.toFixed(2)}deg)`);
    pose(armR, `rotateZ(${(-a).toFixed(2)}deg) rotateX(${(-b).toFixed(2)}deg)`);
    word.style.translate = `${shift.x.toFixed(1)}px ${shift.y.toFixed(1)}px`;
  }
  requestAnimationFrame(frame);

  return {
    /** Look at the viewer instead of the mouse. */
    watch(on: boolean) {
      watching = on;
      rested = false;
    },
    /** Groups a freshly built figure's faces into head, arms and the rest, so each can turn. */
    rejoin() {
      const faces = [...rig.children];
      // Part numbers follow the order in figure.ts; each part has six faces.
      const limb = (parts: number[], x: number, y: number) => {
        const g = document.createElement("u");
        g.style.transformOrigin = `${x}px ${y}px 0`;
        parts.forEach((p) => g.append(...faces.slice(p * 6, p * 6 + 6)));
        rig.append(g);
        return g;
      };
      head = limb([0, 6], 0, -80);
      armL = limb([2, 8], -50, -76);
      armR = limb([3, 9], 50, -76);
      limb([1, 7, 4, 5, 10, 11], 0, 0);
      rested = false;
    },
  };
}
