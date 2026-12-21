// Writes the site's brand marks from the app's vector drawables: node remote/dev/brand-svg.mjs
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';

const resources = new URL('../../src/main/res/', import.meta.url);
const icons = new URL('../public/r/icons/', import.meta.url);
const colors = Object.fromEntries(
  [...readFileSync(new URL('values/colors.xml', resources), 'utf8').matchAll(/<color name="(\w+)">(#\w+)<\/color>/g)]
    .map(([, name, value]) => [name, value]),
);

const attributes = (source) => Object.fromEntries(
  [...source.matchAll(/android:(\w+)="([^"]*)"/g)].map(([, name, value]) => [name, value]),
);

function toSvg(xml) {
  const { viewportWidth, viewportHeight } = attributes(/<vector\b([^>]*)>/.exec(xml)[1]);
  const body = [...xml.matchAll(/<(\/?)(group|path)\b([^>]*)>/g)].map(([, closing, tag, source]) => {
    if (closing) return '</g>';
    const a = attributes(source);
    if (tag === 'group') {
      const move = `translate(${a.translateX ?? 0} ${a.translateY ?? 0})`;
      return `<g transform="${move} scale(${a.scaleX ?? 1} ${a.scaleY ?? 1})">`;
    }
    const fill = a.fillColor.startsWith('@color/') ? colors[a.fillColor.slice('@color/'.length)] : a.fillColor;
    const rule = a.fillType === 'evenOdd' ? ' fill-rule="evenodd"' : '';
    return `<path fill="${fill}"${rule} d="${a.pathData.replace(/\s+/g, ' ')}"/>`;
  });
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${viewportWidth} ${viewportHeight}">\n${body.join('\n')}\n</svg>\n`;
}

mkdirSync(icons, { recursive: true });
for (const name of ['mark', 'wordmark']) {
  const xml = readFileSync(new URL(`drawable/brand_${name}.xml`, resources), 'utf8');
  writeFileSync(new URL(`${name}.svg`, icons), toSvg(xml));
}
