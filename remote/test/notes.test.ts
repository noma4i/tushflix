import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
// @ts-expect-error the phone page is plain JavaScript
import t from "../public/r/js/config/locales/ru.js";
// @ts-expect-error the phone page is plain JavaScript
import { pagedGrid } from "../public/r/js/views/grid.js";

type Node = {
  tag: string;
  src?: string;
  textContent: string;
  children: Node[];
  append(...nodes: Node[]): void;
  replaceChildren(...nodes: Node[]): void;
  addEventListener(): void;
};

function element(tag: string): Node {
  const node: Node = {
    tag,
    textContent: "",
    children: [],
    append: (...nodes) => void node.children.push(...nodes),
    replaceChildren: (...nodes) => void (node.children = nodes),
    addEventListener() {},
  };
  return node;
}

/** Pictures and texts of a node in reading order. */
const shown = (node: Node): string[] => [
  ...(node.src ? [node.src] : []),
  ...(node.textContent ? [node.textContent] : []),
  ...node.children.flatMap(shown),
];

let reachEnd: () => void;

/** The grid with its list and the block under it. */
function grid(load: (page: number) => Promise<object>) {
  const root: Node = pagedGrid({ load, onOpen() {}, emptyText: t.searchEmpty }).el;
  const [list, tail] = root.children;
  return { list, tail };
}

describe("phone page blocks in place of content", () => {
  beforeEach(() => {
    vi.stubGlobal("document", { createElement: element });
    vi.stubGlobal(
      "IntersectionObserver",
      class {
        constructor(callback: (entries: { isIntersecting: boolean }[]) => void) {
          reachEnd = () => callback([{ isIntersecting: true }]);
        }
        observe() {}
        unobserve() {}
        disconnect() {}
      },
    );
  });
  afterEach(() => vi.unstubAllGlobals());

  it("shows the picture of an empty search over its text", async () => {
    const { tail } = grid(async () => ({ items: [], more: false }));
    reachEnd();

    await vi.waitFor(() => expect(shown(tail)).toEqual(["icons/empty-search.svg", t.searchEmpty]));
  });

  it("shows the failure picture only while no card is on the page", async () => {
    const without = grid(async () => Promise.reject(new Error("failed")));
    reachEnd();
    await vi.waitFor(() => expect(shown(without.tail)).toEqual(["icons/500.svg", t.loadFailed, t.retry]));

    const withCards = grid(async (page) => {
      if (page > 1) throw new Error("failed");
      return { items: [{ id: 1, t: "Title" }], more: true };
    });
    reachEnd();
    await vi.waitFor(() => expect(withCards.list.children).toHaveLength(1));
    reachEnd();
    await vi.waitFor(() => expect(shown(withCards.tail)).toEqual([t.loadFailed, t.retry]));
  });
});
