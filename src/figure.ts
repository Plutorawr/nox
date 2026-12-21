// Builds the 3D player figure out of flat faces positioned with CSS 3D transforms.
// Units: 1 skin pixel = 10 CSS px. The figure's origin is its centre (32 px tall → ±160).

type Side = "front" | "back" | "right" | "left" | "top" | "bottom";

const LIGHT: Record<Side, number> = { front: 1, back: 0.62, right: 0.8, left: 0.8, top: 1.18, bottom: 0.5 };

function shade(hex: string, f: number): string {
  const n = parseInt(hex.slice(1), 16);
  const ch = [n >> 16, (n >> 8) & 255, n & 255].map((v) => Math.min(255, Math.round(v * f)));
  return `rgb(${ch.join(",")})`;
}

export function buildFigure(): string {
  const out: string[] = [];

  // One flat face of a box centred at (cx, cy, 0) with size w×h×d. e lifts overlays off the surface.
  const face = (side: Side, cx: number, cy: number, w: number, h: number, d: number, col: string, e = 0) => {
    let fw = w, fh = h, x = cx, y = cy, z = 0, rot = "";
    if (side === "front") z = d / 2 + e;
    else if (side === "back") { z = -d / 2 - e; rot = " rotateY(180deg)"; }
    else if (side === "right") { fw = d; x = cx + w / 2 + e; rot = " rotateY(90deg)"; }
    else if (side === "left") { fw = d; x = cx - w / 2 - e; rot = " rotateY(-90deg)"; }
    else if (side === "top") { fh = d; y = cy - h / 2 - e; rot = " rotateX(90deg)"; }
    else { fh = d; y = cy + h / 2 + e; rot = " rotateX(-90deg)"; }
    out.push(
      `<i style="left:${-fw / 2}px;top:${-fh / 2}px;width:${fw}px;height:${fh}px;` +
        `background:${shade(col, LIGHT[side])};transform:translate3d(${x}px,${y}px,${z}px)${rot}"></i>`,
    );
  };
  const box = (cx: number, cy: number, w: number, h: number, d: number, cols: Partial<Record<Side | "all", string>>, skip: Side[] = []) =>
    (["front", "back", "right", "left", "top", "bottom"] as Side[]).forEach((s) => {
      if (!skip.includes(s)) face(s, cx, cy, w, h, d, cols[s] ?? cols.all!);
    });
  // A horizontal stripe across some sides of a box, `top` px down from its upper edge.
  const band = (sides: Side[], cx: number, cy: number, w: number, h: number, d: number, top: number, bh: number, col: string) =>
    sides.forEach((s) => face(s, cx, cy - h / 2 + top + bh / 2, w, bh, d, col, 0.6));

  const SKIN = "#C9A07E", HAIR = "#2B2238", HOOD = "#2E2A48", ACC = "#B9B4FF", PANTS = "#1B1A26", SHOE = "#0F0F16";

  // Head (centre y -120)
  box(0, -120, 80, 80, 80, { all: SKIN, top: HAIR, back: HAIR });
  band(["front", "left", "right"], 0, -120, 80, 80, 80, 0, 20, HAIR);
  face("front", -35, -135, 10, 10, 80, HAIR, 1.2);
  face("front", 35, -135, 10, 10, 80, HAIR, 1.2);
  face("front", -20, -115, 20, 10, 80, "#F1F0F8", 1.2);
  face("front", 20, -115, 20, 10, 80, "#F1F0F8", 1.2);
  face("front", -15, -115, 10, 10, 80, "#5A4FB0", 1.8);
  face("front", 15, -115, 10, 10, 80, "#5A4FB0", 1.8);
  face("front", 0, -95, 20, 10, 80, "#9C7258", 1.2);

  // Body
  box(0, -20, 80, 120, 40, { all: HOOD }, ["left", "right", "bottom"]);
  band(["front"], 0, -20, 80, 120, 40, 0, 10, "#3D3866");
  face("front", 0, -10, 4, 100, 40, "#4A4578", 0.6);
  face("front", -15, -60, 4, 30, 40, ACC, 0.9);
  face("front", 15, -60, 4, 30, 40, ACC, 0.9);

  // Arms
  for (const x of [-60, 60]) {
    const outer: Side = x < 0 ? "left" : "right";
    box(x, -20, 40, 120, 40, { all: HOOD, bottom: SKIN }, [x < 0 ? "right" : "left"]);
    band(["front", "back", outer], x, -20, 40, 120, 40, 80, 10, "#3D3866");
    band(["front", "back", outer], x, -20, 40, 120, 40, 90, 30, SKIN);
  }

  // Legs
  for (const x of [-20, 20]) {
    box(x, 100, 40, 120, 40, { all: PANTS, bottom: SHOE }, ["top", x < 0 ? "right" : "left"]);
    band(["front", "back", x < 0 ? "left" : "right"], x, 100, 40, 120, 40, 100, 20, SHOE);
  }

  return out.join("");
}
