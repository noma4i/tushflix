import { beforeAll, describe, expect, it, vi } from "vitest";
// @ts-expect-error the phone page is plain JavaScript
import t from "../public/r/js/config/locales/ru.js";

const page = vi.hoisted(() => ({ show: (_state: string) => {} }));

vi.mock("../public/r/js/link.js", () => ({
  Link: class {
    state = "scan";
    constructor(deps: { onState: (state: string) => void }) {
      page.show = deps.onState;
    }
    start() {}
  },
}));

function element() {
  const classes = new Set<string>();
  return {
    src: "",
    alt: "",
    textContent: "",
    hidden: false,
    inert: false,
    classList: {
      toggle: (name: string, on: boolean) => (on ? classes.add(name) : classes.delete(name)),
      contains: (name: string) => classes.has(name),
    },
  };
}

const elements = new Map<string, ReturnType<typeof element>>();

function byId(id: string) {
  const found = elements.get(id) ?? element();
  elements.set(id, found);
  return found;
}

const scanPicture = { src: "icons/qr-tv.svg", alt: t.scanPicture as string };

describe("phone page picture", () => {
  beforeAll(async () => {
    vi.stubGlobal("document", { getElementById: byId, activeElement: null });
    vi.stubGlobal("localStorage", {});
    vi.stubGlobal("location", { hash: "" });
    vi.stubGlobal("addEventListener", () => {});
    // @ts-expect-error the phone page is plain JavaScript
    await import("../public/r/js/main.js");
  });

  it("shows the TV with the QR code on the first scan screen", () => {
    expect(byId("status-mark")).toMatchObject({ ...scanPicture, hidden: false });
  });

  it.each([
    { state: "scan", hidden: false },
    { state: "connecting", hidden: true },
    { state: "off", hidden: false },
    { state: "lost", hidden: false },
    { state: "silent", hidden: false },
  ])("state $state", ({ state, hidden }) => {
    page.show(state);
    expect(byId("status-mark")).toMatchObject({ ...scanPicture, hidden });
  });
});
