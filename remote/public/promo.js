// Install prompt: the first click on the panel opens the text, every next one copies all of it.
// Goes first, the star count below waits for the network.
const panel = document.querySelector(".prompt");
const button = panel.querySelector(".copy");
const label = button.querySelector("span");
const status = panel.querySelector('[role="status"]');
const prompt = panel.querySelector("pre");
const idle = button.dataset.copy;
let reset;

button.hidden = false;
panel.addEventListener("click", async (event) => {
  if (!panel.classList.contains("open")) {
    panel.classList.add("open");
    button.removeAttribute("aria-expanded");
    label.textContent = idle;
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

// Confetti from the copy button. The layer is fixed and clips, so the page never scrolls or shifts.
const layer = document.createElement("div");
layer.className = "confetti";
layer.setAttribute("aria-hidden", "true");
document.body.append(layer);

const FLIGHT_SECONDS = 2.8;
const FLIGHT_STEPS = 48;

/**
 * Keyframes of one piece: thrown upwards, slowed by the air, then drifting down at its own speed
 * while it sways and flips over.
 */
function flight() {
  const between = (low, high) => low + Math.random() * (high - low);
  const angle = between(-1.15, 1.15);
  const speed = between(450, 1500);
  const drag = between(3.2, 5);
  const fall = between(130, 290);
  const sway = between(6, 28);
  const swayRate = between(3, 8);
  const tilt = between(0, 360);
  const spin = between(-360, 360);
  const flip = between(280, 900);
  return Array.from({ length: FLIGHT_STEPS + 1 }, (_, step) => {
    const t = (step / FLIGHT_STEPS) * FLIGHT_SECONDS;
    const slowed = 1 - Math.exp(-drag * t);
    const x = (Math.sin(angle) * speed * slowed) / drag + Math.sin(swayRate * t + tilt) * sway * slowed;
    const y = fall * t + ((-Math.cos(angle) * speed - fall) * slowed) / drag;
    const left = 1 - step / FLIGHT_STEPS;
    return {
      transform: `translate(${x}px, ${y}px) rotate(${tilt + spin * t}deg) rotateX(${flip * t}deg)`,
      opacity: Math.min(1, left / 0.3),
    };
  });
}

/** One burst: a pop upwards, then a tumbling fall. With reduced motion the pieces only fade in and out. No more than 2 are live. */
function celebrate() {
  const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
  while (layer.childElementCount >= 2) layer.firstElementChild.remove();
  const from = button.getBoundingClientRect();
  const burst = document.createElement("div");
  layer.append(burst);
  const total = calm ? 40 : 130;
  const flights = Array.from({ length: total }, (_, index) => {
    const piece = document.createElement("span");
    piece.style.left = `${from.left + from.width / 2}px`;
    piece.style.top = `${from.top + from.height / 2}px`;
    burst.append(piece);
    if (calm) {
      // An even ring around the button, so no side stays empty.
      const angle = ((index + Math.random()) / total) * 2 * Math.PI;
      const far = 1 + Math.random();
      const x = Math.cos(angle) * (from.width / 2 + 10) * far;
      const y = Math.sin(angle) * (from.height / 2 + 14) * far;
      piece.style.transform = `translate(${x}px, ${y}px) rotate(${Math.random() * 180}deg)`;
      return piece.animate(
        [{ opacity: 0 }, { opacity: 1, offset: 0.125 }, { opacity: 1, offset: 0.6 }, { opacity: 0 }],
        { duration: 1200, fill: "forwards" },
      ).finished;
    }
    return piece.animate(flight(), { duration: FLIGHT_SECONDS * 1000, fill: "forwards" }).finished;
  });
  Promise.all(flights).then(() => burst.remove());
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
