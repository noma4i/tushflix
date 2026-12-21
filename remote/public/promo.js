// Install prompt: the first click on the panel opens the text, every next one copies all of it.
// Goes first, the star count below waits for the network.
const panel = document.querySelector(".prompt");
const button = panel.querySelector(".copy");
const label = button.querySelector("span");
const status = panel.querySelector('[role="status"]');
const prompt = panel.querySelector("pre");
const idle = button.dataset.copy;
let reset;
// The confetti: its download, its layer and the running player.
let confetti, layer, playing;

button.hidden = false;
panel.addEventListener("click", async (event) => {
  if (!panel.classList.contains("open")) {
    panel.classList.add("open");
    button.removeAttribute("aria-expanded");
    label.textContent = idle;
    confetti = loadConfetti();
    return;
  }
  // A visitor who selects a part of the text keeps the selection; the button always copies.
  if (!event.target.closest(".copy") && !getSelection().isCollapsed) return;
  try {
    await navigator.clipboard.writeText(prompt.textContent);
    say(button.dataset.copied);
    celebrate();
    reset = setTimeout(() => say(idle), 2000);
  } catch {
    getSelection().selectAllChildren(prompt);
    say(button.dataset.selected);
  }
});

function say(message) {
  clearTimeout(reset);
  label.textContent = message;
  status.textContent = message === idle ? "" : message;
}

/**
 * The player and the animation of the confetti, fetched when the prompt is opened, so the first copy
 * plays at once. Resolves to null when either fails: the copy then works without confetti.
 */
function loadConfetti() {
  const player = new Promise((resolve, reject) => {
    const script = document.createElement("script");
    script.src = "/vendor/lottie_light_canvas.min.js";
    script.onload = resolve;
    script.onerror = reject;
    document.head.append(script);
  });
  const animation = fetch("/vendor/confetti.json").then((response) => (response.ok ? response.json() : Promise.reject(response)));
  return Promise.all([player, animation]).then(([, data]) => data, () => null);
}

/**
 * A copy of the animation in window pixels. The file holds positions in thousandths of the window and
 * sizes of the pieces in pixels, so the rain covers any window and the pieces keep their size.
 */
function fit(animation, width, height) {
  const data = structuredClone(animation);
  data.w = width;
  data.h = height;
  for (const { ks } of data.layers) {
    for (const key of ks.p.k) key.s = [(key.s[0] * width) / 1000, (key.s[1] * height) / 1000, 0];
  }
  return data;
}

/** Plays the rain once from the start. It answers a click, so it plays with reduced motion too (owner). */
async function celebrate() {
  const animation = await confetti;
  if (!animation) return;
  if (!layer) {
    layer = document.createElement("div");
    layer.className = "confetti";
    layer.setAttribute("aria-hidden", "true");
    document.body.append(layer);
  }
  playing?.destroy();
  layer.hidden = false;
  playing = lottie.loadAnimation({
    container: layer,
    renderer: "canvas",
    loop: false,
    animationData: fit(animation, layer.clientWidth, layer.clientHeight),
    rendererSettings: { preserveAspectRatio: "xMidYMid slice", dpr: devicePixelRatio },
  });
  playing.addEventListener("complete", () => {
    playing.destroy();
    layer.hidden = true;
  });
}

// Star count in the corner link. Without it the link just shows no number.
const link = document.querySelector(".repo");
const group = link.querySelector(".stars");
const count = group.querySelector(".count");

try {
  const response = await fetch("/api/stars");
  const { stars } = response.ok ? await response.json() : {};
  if (Number.isInteger(stars) && stars >= 0) {
    count.textContent = short(stars);
    group.hidden = false;
    link.setAttribute("aria-label", link.dataset.starsLabel + count.textContent);
  }
} catch {
  // No answer: the link stays as it is.
}

/** 950 -> "950", 1200 -> "1,2K". */
function short(number) {
  return number < 1000 ? String(number) : `${String(Math.floor(number / 100) / 10).replace(".", ",")}K`;
}
