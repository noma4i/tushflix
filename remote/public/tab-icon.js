// Living tab icon: Chrome and Safari do not animate an icon file, so ready frames are swapped in the icon link.
// Only while the tab is visible and motion is welcome; otherwise the still icons of the page stay.
const FRAMES = 8;
const SIZE = 64;
const PERIOD_MS = 200;

const stills = [...document.querySelectorAll('link[rel="icon"]')];
const live = document.createElement("link");
live.rel = "icon";
live.type = "image/png";

const reduced = matchMedia("(prefers-reduced-motion: reduce)");
let frames;
let timer;
let next = 0;

const sprite = new Image();
sprite.addEventListener("load", () => {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = SIZE;
  const context = canvas.getContext("2d");
  frames = Array.from({ length: FRAMES }, (_, index) => {
    context.clearRect(0, 0, SIZE, SIZE);
    context.drawImage(sprite, -index * SIZE, 0);
    return canvas.toDataURL("image/png");
  });
  update();
});
sprite.src = "/icon-frames.png";

document.addEventListener("visibilitychange", update);
reduced.addEventListener("change", update);

function update() {
  const run = Boolean(frames) && document.visibilityState === "visible" && !reduced.matches;
  if (run === Boolean(timer)) return;
  if (run) {
    stills.forEach((link) => link.remove());
    step();
    document.head.append(live);
    timer = setInterval(step, PERIOD_MS);
  } else {
    clearInterval(timer);
    timer = undefined;
    live.remove();
    document.head.append(...stills);
  }
}

function step() {
  live.href = frames[next];
  next = (next + 1) % FRAMES;
}
