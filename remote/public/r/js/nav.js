/** Views over the history API: a view left by Back or forward keeps its DOM and scroll position. */
export function createNav(container, factories, context) {
  const views = new Map();
  let current;
  let shown;

  const nav = {
    /** A new address typed or scanned into the open tab makes an entry without a route: it takes the shown one. */
    adopt() {
      if (shown && history.state?.i === undefined) history.replaceState(shown, '');
    },
    go(route) {
      const i = history.state.i + 1;
      for (const [index, view] of views) {
        if (index >= i) drop(index, view);
      }
      history.pushState({ ...route, i }, '');
      show();
    },
    back() {
      history.back();
    },
    remember(values, viewName) {
      if (viewName && history.state.v !== viewName) return;
      history.replaceState({ ...history.state, ...values }, '');
    },
    start() {
      history.scrollRestoration = 'manual';
      if (history.state?.i === undefined) history.replaceState({ v: 'home', i: 0 }, '');
      addEventListener('popstate', () => {
        if (history.state?.i !== undefined) show();
      });
      show();
    },
    resume() {
      current?.resume?.();
    },
  };

  function drop(index, view) {
    view.destroy?.();
    views.delete(index);
  }

  function show() {
    const route = history.state;
    shown = route;
    if (current) current.scroll = scrollY;
    let view = views.get(route.i);
    if (view && (view.name !== route.v || view.id !== route.id)) {
      drop(route.i, view);
      view = undefined;
    }
    if (!view) {
      view = { ...factories[route.v](route, { ...context, nav }), name: route.v, id: route.id, scroll: 0 };
      views.set(route.i, view);
    }
    current = view;
    container.replaceChildren(view.el);
    scrollTo(0, view.scroll);
    view.resume?.();
  }

  return nav;
}
