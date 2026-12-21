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
