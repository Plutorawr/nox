// The profile's name in giant letters behind the player. It fills from left to
// right while the game loads, and pixel clouds drift through the letters.

/** A small cloud picture whose edges match up, so it can drift forever. */
function clouds(): string {
  const w = 96, h = 48;
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const g = c.getContext("2d")!;
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const u = (x / w) * 2 * Math.PI, v = (y / h) * 2 * Math.PI;
      const n = Math.sin(u * 2 + Math.sin(v) * 1.4) + Math.sin(v * 2 + Math.cos(u) * 1.7) + 0.7 * Math.sin(u * 4 - v * 3) + (Math.random() - 0.5) * 0.35;
      g.fillStyle = n > 1.25 ? "#d3cfff" : n > 0.3 ? "#c4bfff" : n > -0.9 ? "#b9b4ff" : "#a79fff";
      g.fillRect(x, y, 1, 1);
    }
  }
  return `url(${c.toDataURL()})`;
}

export function poster(word: HTMLElement) {
  const layers = [...word.querySelectorAll<HTMLElement>("span")];
  word.style.setProperty("--clouds", clouds());
  let name = "";

  /** Picks one or two lines, whichever lets the letters be bigger, and sizes them to the window. */
  function fit() {
    if (!name) return;
    const room = window.innerWidth - 50, tall = window.innerHeight;
    const words = name.split(/\s+/);
    const ways = [words.join(" "), ...words.slice(1).map((_, i) => `${words.slice(0, i + 1).join(" ")}\n${words.slice(i + 1).join(" ")}`)];
    let best = { size: 0, text: name };
    word.style.fontSize = "100px";
    for (const text of ways) {
      layers.forEach((l) => (l.textContent = text));
      const size = Math.min((room / word.offsetWidth) * 100, tall * (text.includes("\n") ? 0.3 : 0.62));
      if (size > best.size) best = { size, text };
    }
    layers.forEach((l) => (l.textContent = best.text));
    word.style.fontSize = `${best.size}px`;
  }

  return {
    fit,
    set(next: string) {
      if (next === name) return;
      name = next;
      fit();
      word.classList.remove("in");
      void word.offsetWidth; // restarts the entrance animation
      word.classList.add("in");
    },
    /** How much of the name is lit, 0 to 100. */
    fill: (pct: number) => word.style.setProperty("--p", `${pct}%`),
  };
}
