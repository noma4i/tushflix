// Source "Confetti Animation" -> public/vendor/confetti.json.
// node dev/confetti.mjs <source.json> public/vendor/confetti.json
// The result is a 1000x1000 rain: a piece is measured in pixels, a position in thousandths of the window.
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";

const SIDE = 1000;
const LAST_FRAME = 119; // 3.97 s at 30 fps
const MARGIN = 20;
// Source fill (2 decimals) -> brand color.
const COLORS = { "1,0.6,0.2": "d92b17", "0.07,0.53,0.03": "fff5d9", "1,1,1": "e84a10" };
const DROPPED = new Set(["nm", "mn", "ix", "np", "cix", "ind"]);

const [source, target] = process.argv.slice(2);
const data = JSON.parse(readFileSync(source, "utf8"));
const count = data.layers.length;
const starts = data.layers.map((layer) => layer.ks.p.k[0].s[1]);
const ends = data.layers.map((layer) => layer.ks.p.k.at(-1).t);

const share = (value, values) => (value - Math.min(...values)) / (Math.max(...values) - Math.min(...values));
const num = (value) => Math.round(value * 10) / 10;
// The player floors value * 255, so aim a little above the byte.
const channel = (byte) => Math.round(Math.min(1, (byte + 0.2) / 255) * 10000) / 10000;

/** Applies the group transform to the vertices, centres them and scales the longer side to size. */
function bakePath(path, transform, size) {
  const angle = (transform.r.k * Math.PI) / 180;
  const [sx, sy] = transform.s.k.map((percent) => percent / 100);
  const linear = ([px, py]) => [
    px * sx * Math.cos(angle) - py * sy * Math.sin(angle),
    px * sx * Math.sin(angle) + py * sy * Math.cos(angle),
  ];
  const vertices = path.v.map(linear);
  const xs = vertices.map(([x]) => x);
  const ys = vertices.map(([, y]) => y);
  const [cx, cy] = [xs, ys].map((list) => (Math.min(...list) + Math.max(...list)) / 2);
  const scale = size / Math.max(Math.max(...xs) - Math.min(...xs), Math.max(...ys) - Math.min(...ys));
  path.v = vertices.map(([x, y]) => [num((x - cx) * scale), num((y - cy) * scale)]);
  for (const key of ["i", "o"]) path[key] = path[key].map((point) => linear(point).map((c) => num(c * scale)));
}

const layers = data.layers.map((layer, index) => {
  assert.equal(layer.shapes.length, 1);
  const [group] = layer.shapes;
  // The blue zero-width strokes of the source are dropped.
  const items = group.it.filter((item) => item.ty !== "st");
  const [shape, fill, transform] = items;
  assert.equal(fill.ty, "fl");
  assert.equal(transform.ty, "tr");
  const color = COLORS[fill.c.k.slice(0, 3).map((c) => Math.round(c * 100) / 100).join()];
  assert.ok(color, "unknown fill");
  fill.c.k = [...[0, 2, 4].map((i) => channel(parseInt(color.slice(i, i + 2), 16))), 1];
  if (shape.ty === "el") {
    shape.s.k = [10, 10];
    shape.p.k = [0, 0];
  } else {
    bakePath(shape.ks.k, transform, 12 + (8 * ((index * 37) % count)) / count);
  }
  Object.assign(transform, { p: { a: 0, k: [0, 0] }, s: { a: 0, k: [100, 100] }, r: { a: 0, k: 0 } });
  group.it = items;

  // The higher a piece started in the source, the later it enters and the later it leaves.
  const height = 1 - share(starts[index], starts);
  const end = Math.round(66 + (LAST_FRAME - 66) * (0.75 * height + 0.25 * share(ends[index], ends)));
  const x = num((layer.ks.p.k[0].s[0] * SIDE) / data.w);
  layer.ks.a = { a: 0, k: [0, 0, 0] };
  layer.ks.s = { a: 0, k: [100, 100, 100] };
  layer.ks.p = {
    a: 1,
    k: [
      { t: 0, s: [x, num(-MARGIN - 620 * height), 0], o: { x: 0.3, y: 0.22 }, i: { x: 0.7, y: 0.68 } },
      { t: end, s: [x, SIDE + MARGIN, 0] },
    ],
  };
  if (layer.ks.r.a) layer.ks.r.k.at(-1).t = end;
  layer.op = end + 1;
  return layer;
});

const result = { v: data.v, fr: data.fr, ip: 0, op: LAST_FRAME, w: SIDE, h: SIDE, assets: [], layers };
writeFileSync(target, JSON.stringify(result, (key, value) => (DROPPED.has(key) ? undefined : value)));
console.log("layers", layers.length, "last end", Math.max(...layers.map((layer) => layer.op)));
