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

const tv = "icons/qr-tv.svg";

describe("phone page state screen", () => {
  beforeAll(async () => {
    vi.stubGlobal("document", { getElementById: byId, activeElement: null });
    vi.stubGlobal("localStorage", {});
    vi.stubGlobal("location", { hash: "" });
    vi.stubGlobal("addEventListener", () => {});
    // @ts-expect-error the phone page is plain JavaScript
    await import("../public/r/js/main.js");
  });

  it("shows the TV with the QR code on the first scan screen", () => {
    expect(byId("status-mark")).toMatchObject({ src: tv, hidden: false });
  });

  it.each([
    { state: "scan", src: tv, title: t.scanTitle, hint: "" },
    { state: "off", src: tv, title: t.offTitle, hint: t.offHint },
    { state: "lost", src: "icons/offline.svg", title: t.lostTitle, hint: t.lostHint },
    { state: "silent", src: "icons/503.svg", title: t.silentTitle, hint: t.silentHint },
    { state: "denied", src: "icons/403.svg", title: t.deniedTitle, hint: t.deniedHint },
  ])("state $state", ({ state, src, title, hint }) => {
    page.show(state);
    expect(byId("status-mark")).toMatchObject({ src, alt: "", hidden: false });
    expect([byId("status-title").textContent, byId("status-hint").textContent]).toEqual([title, hint]);
  });

  it("state connecting shows the loader and no picture", () => {
    page.show("connecting");
    expect([byId("status-mark").hidden, byId("status-loader").hidden]).toEqual([true, false]);
    expect(byId("status-title").textContent).toBe("");
  });
});
