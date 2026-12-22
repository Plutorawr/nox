// One place that says whether things on screen may move.

export const motion = {
  on: true, // the Animations switch in Settings
  asleep: false, // while Minecraft runs, so Nox leaves the whole PC to the game
};
export const moving = () => motion.on && !motion.asleep && !document.hidden;
