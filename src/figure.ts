// The 3D player figure: flat faces placed with CSS 3D transforms, each showing
// its part of a standard Minecraft skin image (64×64, or old 64×32).
// Units: 1 skin pixel = 10 CSS px. The figure's origin is its centre (±160 px tall).

type Side = "front" | "back" | "right" | "left" | "top" | "bottom";
const SIDES: Side[] = ["front", "back", "right", "left", "top", "bottom"];
const LIGHT: Record<Side, number> = { front: 1, back: 0.62, right: 0.8, left: 0.8, top: 1.15, bottom: 0.5 };
const S = 10;

interface Part {
  x: number; // centre, CSS px
  y: number;
  w: number; // size in skin pixels
  h: number;
  d: number;
  u: number; // texture origin in the skin
  v: number;
  grow?: number; // overlay layers sit slightly outside the base (skin px)
  mirror?: boolean; // old 64×32 skins reuse the right limbs for the left ones
}

// Where each face's picture is inside the skin image, for a box at (u, v) of size w×h×d.
// "Our" left side (−x, the viewer's left) is the character's right side.
function rect(p: Part, side: Side): [number, number, number, number] {
  const { u, v, w, h, d } = p;
  const charRight: [number, number, number, number] = [u, v + d, d, h];
  const charLeft: [number, number, number, number] = [u + d + w, v + d, d, h];
  switch (side) {
    case "top": return [u + d, v, w, d];
    case "bottom": return [u + d + w, v, w, d];
    case "front": return [u + d, v + d, w, h];
    case "back": return [u + 2 * d + w, v + d, w, h];
    case "left": return p.mirror ? charLeft : charRight;
    case "right": return p.mirror ? charRight : charLeft;
  }
}

function partFaces(p: Part, texH: number): string {
  const g = (p.grow ?? 0) * S;
  const W = p.w * S + g, H = p.h * S + g, D = p.d * S + g;
  return SIDES.map((side) => {
    let fw = W, fh = H, x = p.x, y = p.y, z = 0, rot = "";
    if (side === "front") z = D / 2;
    else if (side === "back") { z = -D / 2; rot = " rotateY(180deg)"; }
    else if (side === "right") { fw = D; x += W / 2; rot = " rotateY(90deg)"; }
    else if (side === "left") { fw = D; x -= W / 2; rot = " rotateY(-90deg)"; }
    else if (side === "top") { fh = D; y -= H / 2; rot = " rotateX(90deg)"; }
    else { fh = D; y += H / 2; rot = " rotateX(-90deg)"; }
    if (p.mirror) rot += " scaleX(-1)";
    const [ru, rv, rw, rh] = rect(p, side);
    const kx = fw / rw, ky = fh / rh;
    return (
      `<i data-side="${side}" style="left:${-fw / 2}px;top:${-fh / 2}px;width:${fw}px;height:${fh}px;` +
      `background-size:${64 * kx}px ${texH * ky}px;background-position:${-ru * kx}px ${-rv * ky}px;` +
      `filter:brightness(${LIGHT[side]});transform:translate3d(${x}px,${y}px,${z}px)${rot}"></i>`
    );
  }).join("");
}

/** Builds the figure's faces. `legacy` = an old 64×32 skin; `slim` = 3-pixel arms. */
export function buildFigure(slim: boolean, legacy: boolean): string {
  const aw = slim ? 3 : 4;
  const ax = (4 + aw / 2) * S; // arm centre distance from the middle
  const texH = legacy ? 32 : 64;
  const parts: Part[] = [
    { x: 0, y: -120, w: 8, h: 8, d: 8, u: 0, v: 0 }, // head
    { x: 0, y: -20, w: 8, h: 12, d: 4, u: 16, v: 16 }, // body
    { x: -ax, y: -20, w: aw, h: 12, d: 4, u: 40, v: 16 }, // character's right arm
    { x: ax, y: -20, w: aw, h: 12, d: 4, u: legacy ? 40 : 32, v: legacy ? 16 : 48, mirror: legacy }, // left arm
    { x: -20, y: 100, w: 4, h: 12, d: 4, u: 0, v: 16 }, // right leg
    { x: 20, y: 100, w: 4, h: 12, d: 4, u: legacy ? 0 : 16, v: legacy ? 16 : 48, mirror: legacy }, // left leg
    { x: 0, y: -120, w: 8, h: 8, d: 8, u: 32, v: 0, grow: 1 }, // hat layer
  ];
  if (!legacy) {
    parts.push(
      { x: 0, y: -20, w: 8, h: 12, d: 4, u: 16, v: 32, grow: 0.5 }, // jacket
      { x: -ax, y: -20, w: aw, h: 12, d: 4, u: 40, v: 32, grow: 0.5 }, // right sleeve
      { x: ax, y: -20, w: aw, h: 12, d: 4, u: 48, v: 48, grow: 0.5 }, // left sleeve
      { x: -20, y: 100, w: 4, h: 12, d: 4, u: 0, v: 32, grow: 0.5 }, // right trouser
      { x: 20, y: 100, w: 4, h: 12, d: 4, u: 0, v: 48, grow: 0.5 }, // left trouser
    );
  }
  return parts.map((p) => partFaces(p, texH)).join("");
}

/** Nox's own default skin (dark hoodie), drawn in code, shown when signed out. */
export function defaultSkin(): string {
  const c = document.createElement("canvas");
  c.width = 64;
  c.height = 64;
  const g = c.getContext("2d")!;
  const px = (x: number, y: number, w: number, h: number, col: string) => {
    g.fillStyle = col;
    g.fillRect(x, y, w, h);
  };
  // Paints every face of a box (u, v, w×h×d) one colour, then lets callers add details.
  const box = (u: number, v: number, w: number, h: number, d: number, col: string) => px(u, v, 2 * (w + d), h + d, col);
  // A horizontal stripe across the four sides of a box, `row` pixels below its top.
  const stripe = (u: number, v: number, w: number, d: number, row: number, rows: number, col: string) =>
    px(u, v + d + row, 2 * (w + d), rows, col);

  const SKIN = "#C9A07E", HAIR = "#2B2238", HOOD = "#2E2A48", TRIM = "#3D3866", ACC = "#B9B4FF", PANTS = "#1B1A26", SHOE = "#0F0F16";

  // Head 8×8×8 at (0,0)
  box(0, 0, 8, 8, 8, SKIN);
  px(8, 0, 8, 8, HAIR); // top
  px(24, 8, 8, 8, HAIR); // back
  stripe(0, 0, 8, 8, 0, 2, HAIR); // hairline all round
  px(8, 10, 1, 1, HAIR); px(15, 10, 1, 1, HAIR); // fringe
  px(9, 12, 2, 1, "#F1F0F8"); px(13, 12, 2, 1, "#F1F0F8"); // eyes
  px(10, 12, 1, 1, "#5A4FB0"); px(13, 12, 1, 1, "#5A4FB0"); // pupils
  px(11, 14, 2, 1, "#9C7258"); // mouth

  // Body 8×12×4 at (16,16)
  box(16, 16, 8, 12, 4, HOOD);
  px(20, 20, 8, 1, TRIM); // collar
  px(24, 21, 1, 10, "#4A4578"); // zip
  px(22, 21, 1, 3, ACC); px(25, 21, 1, 3, ACC); // drawstrings

  // Arms 4×12×4 at (40,16) and (32,48)
  for (const [u, v] of [[40, 16], [32, 48]]) {
    box(u, v, 4, 12, 4, HOOD);
    stripe(u, v, 4, 4, 8, 1, TRIM);
    stripe(u, v, 4, 4, 9, 3, SKIN);
    px(u + 8, v, 4, 4, SKIN); // hand underside
  }
  // Legs 4×12×4 at (0,16) and (16,48)
  for (const [u, v] of [[0, 16], [16, 48]]) {
    box(u, v, 4, 12, 4, PANTS);
    stripe(u, v, 4, 4, 10, 2, SHOE);
    px(u + 8, v, 4, 4, SHOE); // soles
  }
  return c.toDataURL("image/png");
}

/** Loads a skin image to learn whether it's an old 64×32 one. */
export function skinHeight(url: string): Promise<number> {
  return new Promise((resolve) => {
    const img = new Image();
    img.onload = () => resolve(img.naturalHeight === 32 ? 32 : 64);
    img.onerror = () => resolve(64);
    img.src = url;
  });
}
