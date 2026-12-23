// One place that says whether things on screen may move.

export const motion = {
  on: true, // the Animations switch in Settings
  asleep: false, // while Minecraft runs, so Nox leaves the whole PC to the game
};
export const moving = () => motion.on && !motion.asleep && !document.hidden;

const steps: ((now: number, dt: number) => void)[] = [];
let last = performance.now();

/**
 * Runs something about 30 times a second. Everything that moves all the time shares
 * this one clock, so the screen is redrawn once for all of it. While Minecraft runs
 * it only looks twice a second whether it's time to wake up.
 */
export function always(step: (now: number, dt: number) => void) {
  if (!steps.length) requestAnimationFrame(beat);
  steps.push(step);
}

function beat(now: number) {
  if (motion.asleep) setTimeout(() => requestAnimationFrame(beat), 500);
  else requestAnimationFrame(beat);
  if (now - last < 30) return;
  const dt = Math.min(0.1, (now - last) / 1000);
  last = now;
  for (const step of steps) step(now, dt);
}
