// Source "Confetti 2" -> public/vendor/confetti.json.
// node dev/confetti.mjs <source.json> public/vendor/confetti.json
// The result is a 1000x1000 burst from the center, 1.5 s: page code puts the center on the copy button.
// Kept: the pieces of the precomp and the 3 ribbons around it. Dropped: the falling rain and the hidden layers.
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";

const SIDE = 1000;
const LAST_FRAME = 90; // 1.5 s at 60 fps
const FADE_FRAME = 72; // the last 0.3 s
// Source frame WIDE_SOURCE plays at WIDE_FRAME (0.5 s), the drift after it keeps the source speed.
const WIDE_SOURCE = 75;
const WIDE_FRAME = 30;
// The center of the burst: in pixels of the precomp (pieces) and of the composition (ribbons).
const BURST = [1650, 1750];
const RIBBON_BURST = [1704, 1382];
// The farthest piece stops this far from the center, so the edge of the canvas cuts nothing.
const REACH = 450;
const PIECE_BOOST = 1.2; // the pieces stay readable after the whole burst is scaled down
const RIBBON_SHRINK = 0.7; // a ribbon is long, this keeps its far end inside the canvas
// The 3 ribbons in source order: degrees around the center and a pull to it. They fly down, up-right and up-left.
const RIBBONS = [{ turn: 42, pull: 0.75 }, { turn: -22, pull: 1 }, { turn: 10, pull: 1 }];
// Source color (2 decimals) -> brand color. Green and violet are spread over the three.
const BRAND = ["d92b17", "fff5d9", "e84a10"];
const COLORS = {
  "0.31,0.6,0.96": "d92b17", "0.36,0.66,0.9": "d92b17",
  "0.9,0.37,0.36": "fff5d9",
  "0.96,0.77,0.41": "e84a10", "0.9,0.82,0.36": "e84a10",
};
const SPREAD = new Set(["0.57,0.8,0.38", "0.7,0.48,0.91"]);
const DROPPED = new Set(["nm", "mn", "ix", "np", "cix", "ind"]);

const [source, target] = process.argv.slice(2);
const data = JSON.parse(readFileSync(source, "utf8"));
const base = data.layers.find((layer) => layer.ty === 0);
const ribbons = data.layers.filter((layer) => layer.shapes?.some((item) => item.ty === "tm"));
const pieces = data.assets.find((asset) => asset.id === base.refId).layers;
assert.equal(ribbons.length, 3);
assert.equal(base.ks.r.k, 0);

const num = (value) => Math.round(value * 10) / 10;
// The player floors value * 255, so aim a little above the byte.
const channel = (byte) => Math.round(Math.min(1, (byte + 0.2) / 255) * 10000) / 10000;
const time = (frame) => num(frame <= WIDE_SOURCE ? (frame * WIDE_FRAME) / WIDE_SOURCE : WIDE_FRAME + frame - WIDE_SOURCE);
const linear = { o: { x: 0.5, y: 0.5 }, i: { x: 0.5, y: 0.5 } };
const animated = (...keys) => ({ a: 1, k: keys.map(([t, s], index) => (index < keys.length - 1 ? { t, s, ...linear } : { t, s })) });
const fade = () => animated([FADE_FRAME, [100]], [LAST_FRAME, [0]]);

// The source pieces stop at the edges of its square canvas. The square becomes a disc, and every piece
// gets its own radius, so no straight line of pieces shows.
const fromBurst = (point) => point.slice(0, 2).map((c, i) => c - BURST[i]);
const radius = (vector) => Math.max(...vector.map(Math.abs));
const reach = Math.max(...pieces.flatMap((layer) => layer.ks.p.k.map((key) => radius(fromBurst(key.s)))));
const zoom = REACH / reach;
const place = (vector) => [...vector.map((c) => num(SIDE / 2 + c * zoom)), 0];

let spread = 0;
function recolor(items, shift) {
  for (const item of items) {
    if (item.ty === "gr") recolor(item.it, shift);
    if (item.ty !== "fl" && item.ty !== "st") continue;
    const key = item.c.k.slice(0, 3).map((c) => Math.round(c * 100) / 100).join();
    const color = SPREAD.has(key) ? BRAND[spread++ % BRAND.length] : COLORS[key];
    assert.ok(color, `unknown color ${key}`);
    const own = BRAND[(BRAND.indexOf(color) + shift) % BRAND.length];
    item.c.k = [...[0, 2, 4].map((i) => channel(parseInt(own.slice(i, i + 2), 16))), 1];
  }
}

/** Every keyframe under node moves to the time of the burst, `start` is the source frame of its first moment. */
function retime(node, start) {
  if (!node || typeof node !== "object") return;
  if (node.a === 1) for (const key of node.k) key.t = time(Math.max(0, key.t - start));
  else for (const child of Object.values(node)) retime(child, start);
}

// The source leans to one side: every piece gets a twin on the opposite side of the center.
const twins = structuredClone(pieces);
const burst = [...pieces, ...twins];
for (const [index, layer] of burst.entries()) {
  const path = layer.ks.p.k;
  // A piece that waits in the source starts at once.
  const start = path[0].t;
  // A twin has its own radius (and its own color below), so a pair does not look mirrored.
  const own = 0.55 + (0.45 * ((index * 11) % burst.length)) / burst.length;
  const turn = index < pieces.length ? 1 : -1;
  for (const key of path) {
    const vector = fromBurst(key.s);
    const round = (radius(vector) / (Math.hypot(...vector) || 1)) * own * turn;
    key.s = place(vector.map((c) => c * round));
    if (key.to) for (const side of ["to", "ti"]) key[side] = [...key[side].slice(0, 2).map((c) => num(c * round * zoom)), 0];
  }
  retime(layer.ks.p, start);
  retime(layer.ks.r, 0);
  retime(layer.shapes, 0);
  const size = num(layer.ks.s.k.at(-1).s[0] * zoom * PIECE_BOOST);
  // Visible from the first frame, full size in 0.2 s.
  layer.ks.s = animated([0, [num(size * 0.5), num(size * 0.5), 100]], [12, [size, size, 100]]);
}
for (const [index, layer] of ribbons.entries()) {
  const { turn, pull } = RIBBONS[index];
  const angle = (turn * Math.PI) / 180;
  const [x, y] = layer.ks.p.k.slice(0, 2).map((c, i) => c - RIBBON_BURST[i]);
  layer.ks.p.k = place([x * Math.cos(angle) - y * Math.sin(angle), x * Math.sin(angle) + y * Math.cos(angle)].map((c) => c * pull));
  layer.ks.r.k += turn;
  layer.ks.s.k = [...layer.ks.s.k.slice(0, 2).map((percent) => num(percent * zoom * RIBBON_SHRINK * pull)), 100];
  retime(layer.shapes, 0);
}

const layers = [...ribbons, ...burst];
for (const layer of layers) {
  recolor(layer.shapes, twins.includes(layer) ? 1 : 0);
  Object.assign(layer, { ip: 0, op: LAST_FRAME, st: 0 });
  layer.ks.o = fade();
}

const result = { v: data.v, fr: data.fr, ip: 0, op: LAST_FRAME, w: SIDE, h: SIDE, assets: [], layers };
writeFileSync(target, JSON.stringify(result, (key, value) => (DROPPED.has(key) ? undefined : value)));
console.log("layers", layers.length, "zoom", zoom.toFixed(3));
