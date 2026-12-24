// Counts a click on a marked link. The navigation goes on as usual.
import { track } from "./analytics.js";

document.addEventListener("click", (event) => {
  const link = event.target.closest("a[data-event]");
  if (link) track(link.dataset.event, { place: link.dataset.place });
});
