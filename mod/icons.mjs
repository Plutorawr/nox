// Turns the line icons below into plain lists of points that the mod can draw at any size: node mod/icons.mjs
import { writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

/** SVG shapes in a 24 x 24 box. */
const icons = {
  "cross": "<path d='M12 3v6M12 15v6M3 12h6M15 12h6'/>",
  "keys": "<rect x='8.5' y='4' width='7' height='7' rx='1.5'/><rect x='1' y='13' width='7' height='7' rx='1.5'/><rect x='8.5' y='13' width='7' height='7' rx='1.5'/><rect x='16' y='13' width='7' height='7' rx='1.5'/>",
  "fps": "<path d='M4 18a9 9 0 1 1 16 0'/><path d='m12 14 4-5'/><circle cx='12' cy='14' r='1.2'/>",
  "time": "<path d='M3 18h18M6.5 18a5.5 5.5 0 0 1 11 0M12 5v3M4.5 9.5l2 2M19.5 9.5l-2 2'/>",
  "weather": "<path d='M7 14a4 4 0 1 1 .8-7.9 5 5 0 0 1 9.4 1.6A3.3 3.3 0 0 1 17 14Z'/><path d='M8 17l-1 3M12.500 17l-1 3M17 17l-1 3'/>",
  "fog": "<path d='M4 7h12M8 11h12M3 15h13M8 19h10'/>",
  "sky": "<path d='M12 3c4 5 6 7.500 6 11a6 6 0 0 1-12 0c0-3.500 2-6 6-11Z'/><path d='M9 14.500a3 3 0 0 0 3 3'/>",
  "grade": "<circle cx='12' cy='8.500' r='5'/><circle cx='8.500' cy='15' r='5'/><circle cx='15.500' cy='15' r='5'/>",
  "outline": "<path d='m12 3 8 4.500v9L12 21l-8-4.500v-9Z'/><path d='m4 7.500 8 4.500 8-4.500M12 12v9'/>",
  "hit": "<path d='m20 4-9.500 9.500M20 4h-4l-8 8 4 4 8-8ZM6 12l6 6M8.500 15.500 4 20'/>",
  "blur": "<circle cx='16' cy='12' r='5'/><path d='M8 8H3M7 12H2M8 16H3'/>",
  "zoom": "<circle cx='11' cy='11' r='7'/><path d='m16.500 16.500 4 4M8 11h6M11 8v6'/>",
  "cine": "<rect x='3' y='7' width='12' height='10' rx='2'/><path d='m15 11 6-3v8l-6-3'/>",
  "fov": "<path d='M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12Z'/><circle cx='12' cy='12' r='3'/>",
  "shake": "<path d='M12 20s-8-4.500-8-10.500A4.300 4.300 0 0 1 12 7a4.300 4.300 0 0 1 8 2.500C20 15.500 12 20 12 20Z'/><path d='m12.500 8-2 4h3l-2 4'/>",
  "food": "<path d='M13.500 13.500 9 18a2.200 2.200 0 1 1-3-.8 2.200 2.200 0 1 1 .8-3L10.500 10'/><path d='M10 10.500C8.500 6 13 2.500 17 4s5 6.500 1.500 9-7 1.500-8.500-2.500Z'/>",
  "sprint": "<circle cx='14.500' cy='4.500' r='1.800'/><path d='M7 9.500l4-1.500 3.500 1-2.500 5 3.500 2.500-1 4.500M14.500 9l2 3h3.500M11.500 15l-2 3.500H5'/>",
  "boxes": "<path d='M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3'/><circle cx='12' cy='8.500' r='2'/><path d='M8.500 17v-1.500a3.500 3.500 0 0 1 7 0V17'/>",
  "shield": "<path d='M12 3l7.500 2.500V11c0 5-3.500 8-7.500 10-4-2-7.500-5-7.500-10V5.500Z'/><path d='m8.500 11.500 2.500 2.500 4.500-4.500'/>",
  "wide": "<path d='M12 19 3 7M12 19l9-12M6 5.500a13 13 0 0 1 12 0M9 15a5 5 0 0 1 6 0'/>",
  "effects": "<path d='M10 3h4M10.500 3v5L6 15.500A3.500 3.500 0 0 0 9 21h6a3.500 3.500 0 0 0 3-5.500L13.500 8V3M7.500 14h9'/>",
  "armour": "<path d='M8 4 3 7l1.500 4.500L7 11v9h10v-9l2.500.5L21 7l-5-3a4 4 0 0 1-8 0Z'/>",
  "ping": "<path d='M4 20v-3M9.300 20v-6.500M14.600 20V9.500M20 20V4'/>",
  "coords": "<path d='M12 21s-6.500-6-6.500-11a6.500 6.500 0 0 1 13 0c0 5-6.500 11-6.500 11Z'/><circle cx='12' cy='10' r='2.300'/>",
  "vivid": "<path d='M12 3a9 9 0 1 0 0 18c1.500 0 2-1 1.500-2.200-.6-1.500.3-2.800 2-2.800H18a3 3 0 0 0 3-3C21 7 17 3 12 3Z'/><circle cx='8' cy='10' r='.8'/><circle cx='12' cy='7.500' r='.8'/><circle cx='16' cy='10' r='.8'/>",
  "gamma": "<circle cx='12' cy='12' r='4'/><path d='M12 3v2M12 19v2M3 12h2M19 12h2M5.600 5.600 7 7M17 17l1.400 1.400M5.600 18.400 7 17M17 7l1.400-1.400'/>",
  "item": "<path d='M20 3v4L10 17l-3-3L17 4ZM5 13l6 6M7.500 16.500 4 20'/>",
  "ways": "<path d='M6 21V4M6 4h12l-3 4.500 3 4.500H6'/>",
  "map": "<path d='M9 5 3.500 7v12L9 17l6 2 5.500-2V5L15 7Z'/><path d='M9 5v12M15 7v12'/>",
  "free": "<path d='M21 4 3 11l7 3 3 7Z'/><path d='M21 4 10 14'/>",
  "skies": "<path d='M14 4a7.500 7.500 0 1 0 6 11A7 7 0 0 1 14 4Z'/><path d='M18 5v4M16 7h4'/>",
  "packs": "<path d='M4 4h16v16H4Z'/><path d='M4 15l5-5 5 5 2.500-2.500L20 16'/><circle cx='15' cy='8.500' r='1.300'/>",
  "far": "<path d='M2 19 9 7l4.500 7.500L16 11l6 8Z'/><circle cx='18' cy='5.500' r='1.800'/>",
  "flat": "<path d='m12 5 8 4-8 4-8-4ZM4 14l8 4 8-4'/>",
  "hands": "<path d='M14 4h6v6L10 20l-6-6Z'/><path d='m14 10 .01 0'/>",
  "calm": "<path d='M3 10c3-3 6 3 9 0s6 3 9 0M3 16c3-3 6 3 9 0s6 3 9 0'/>",
  "menu-mods": "<rect x='4' y='4' width='7' height='7' rx='1.500'/><rect x='13' y='4' width='7' height='7' rx='1.500'/><rect x='4' y='13' width='7' height='7' rx='1.500'/><rect x='13' y='13' width='7' height='7' rx='1.500'/>",
  "menu-hud": "<path d='M12 3v18M3 12h18M9 6l3-3 3 3M9 18l3 3 3-3M6 9l-3 3 3 3M18 9l3 3-3 3'/>",
  "menu-keys": "<rect x='2.500' y='6' width='19' height='12' rx='2'/><path d='M6 10h.01M10 10h.01M14 10h.01M18 10h.01M8 14h8'/>",
  "sliders": "<path d='M4 7h9M17 7h3M4 17h3M11 17h9'/><circle cx='15' cy='7' r='2'/><circle cx='9' cy='17' r='2'/>",
  "plus": "<path d='M12 5v14M5 12h14'/>",
  "minus": "<path d='M5 12h14'/>",
  "locate": "<circle cx='12' cy='12' r='6.500'/><circle cx='12' cy='12' r='1.800'/><path d='M12 2.500v3M12 18.500v3M2.500 12h3M18.500 12h3'/>",
  "hidden": "<path d='M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12Z'/><circle cx='12' cy='12' r='3'/><path d='M4 20 20 4'/>",
  "search": "<circle cx='11' cy='11' r='7'/><path d='M16.5 16.5l4 4'/>",
  "sort": "<path d='M7 5v14M4 16l3 3 3-3M17 19V5M14 8l3-3 3 3'/>",
  "arrow-up": "<path d='M5 15l7-7 7 7'/>",
  "arrow-down": "<path d='M5 9l7 7 7-7'/>",
  "arrow-left": "<path d='M15 5l-7 7 7 7'/>",
  "arrow-right": "<path d='M9 5l7 7-7 7'/>",
  "close": "<path d='M5 5l14 14M19 5L5 19'/>"
};

const near = (n) => Math.round(n * 100) / 100;

/** Points along an SVG path. Knows M, L, H, V, C, A and Z, big and small. */
function path(d) {
  const lines = [], t = d.match(/[a-zA-Z]|-?(?:\d+\.?\d*|\.\d+)/g);
  let i = 0, c = "", x = 0, y = 0, line;
  const num = () => Number(t[i++]), curve = (steps, at) => { for (let k = 1; k <= steps; k++) line.push(at(k / steps)); };
  while (i < t.length) {
    if (/[a-zA-Z]/.test(t[i])) c = t[i++];
    const rel = c === c.toLowerCase(), ox = rel ? x : 0, oy = rel ? y : 0;
    switch (c.toUpperCase()) {
      case "M": x = ox + num(); y = oy + num(); lines.push((line = [[x, y]])); c = rel ? "l" : "L"; break;
      case "L": x = ox + num(); y = oy + num(); line.push([x, y]); break;
      case "H": x = ox + num(); line.push([x, y]); break;
      case "V": y = oy + num(); line.push([x, y]); break;
      case "C": {
        const [a, b, e, f, g, h] = Array.from({ length: 6 }, num), p = [[x, y], [ox + a, oy + b], [ox + e, oy + f], [ox + g, oy + h]];
        curve(14, (s) => [0, 1].map((k) => (1 - s) ** 3 * p[0][k] + 3 * s * (1 - s) ** 2 * p[1][k] + 3 * s * s * (1 - s) * p[2][k] + s ** 3 * p[3][k]));
        [x, y] = p[3];
        break;
      }
      case "S": {
        // As C, with the first handle on the starting point: these icons only use it after a straight line.
        const [e, f, g, h] = Array.from({ length: 4 }, num), p = [[x, y], [x, y], [ox + e, oy + f], [ox + g, oy + h]];
        if (line.curved) p[1] = line.curved;
        curve(14, (s) => [0, 1].map((k) => (1 - s) ** 3 * p[0][k] + 3 * s * (1 - s) ** 2 * p[1][k] + 3 * s * s * (1 - s) * p[2][k] + s ** 3 * p[3][k]));
        [x, y] = p[3];
        line.curved = [2 * x - p[2][0], 2 * y - p[2][1]];
        break;
      }
      case "A": {
        // From the end points to a centre and angles, as the SVG standard describes it (no rotation).
        let rx = num(), ry = num(); num();
        const big = num(), sweep = num(), ex = ox + num(), ey = oy + num(), dx = (x - ex) / 2, dy = (y - ey) / 2;
        const grow = Math.max(1, Math.sqrt((dx / rx) ** 2 + (dy / ry) ** 2)); rx *= grow; ry *= grow;
        const under = (rx * dy) ** 2 + (ry * dx) ** 2, k = (big === sweep ? -1 : 1) * Math.sqrt(Math.max(0, ((rx * ry) ** 2 - under) / under));
        const mx = (k * rx * dy) / ry, my = (-k * ry * dx) / rx, cx = mx + (x + ex) / 2, cy = my + (y + ey) / 2;
        const from = Math.atan2((dy - my) / ry, (dx - mx) / rx); let turn = Math.atan2((-dy - my) / ry, (-dx - mx) / rx) - from;
        if (sweep && turn < 0) turn += 2 * Math.PI; if (!sweep && turn > 0) turn -= 2 * Math.PI;
        curve(Math.max(2, Math.ceil(Math.abs(turn) * 6)), (s) => [cx + rx * Math.cos(from + turn * s), cy + ry * Math.sin(from + turn * s)]);
        x = ex; y = ey;
        break;
      }
      case "Z": [x, y] = line[0]; line.push([x, y]); break;
      default: throw new Error("unknown path step " + c + " in " + d);
    }
    if (c.toUpperCase() !== "S" && line) line.curved = null;
  }
  return lines;
}

const value = (tag, name) => Number(tag.match(new RegExp("\\b" + name + "='([^']+)'"))?.[1] ?? 0);
function shape(tag) {
  if (tag.startsWith("<path")) return path(tag.match(/ d='([^']+)'/)[1]);
  if (tag.startsWith("<circle")) { const x = value(tag, "cx"), y = value(tag, "cy"), r = value(tag, "r"); return path(`M${x - r} ${y}A${r} ${r} 0 1 1 ${x + r} ${y}A${r} ${r} 0 1 1 ${x - r} ${y}`); }
  const x = value(tag, "x"), y = value(tag, "y"), w = value(tag, "width"), h = value(tag, "height"), r = value(tag, "rx"), c = `A${r} ${r} 0 0 1 `;
  return path(`M${x + r} ${y}H${x + w - r}${c}${x + w} ${y + r}V${y + h - r}${c}${x + w - r} ${y + h}H${x + r}${c}${x} ${y + h - r}V${y + r}${c}${x + r} ${y}`);
}

// One icon a line: name|x,y x,y ...|x,y ... with one part for each stroke.
const text = Object.entries(icons).map(([name, svg]) => [name, ...svg.match(/<[^>]+>/g).flatMap(shape).map((l) => l.map((p) => p.map(near).join(",")).join(" "))].join("|")).join("\n");
if (/NaN/.test(text)) throw new Error("bad shape");
writeFileSync(fileURLToPath(new URL("src/main/resources/assets/nox/icons.txt", import.meta.url)), text + "\n");
console.log(Object.keys(icons).length + " icons, " + text.length + " bytes");
