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
