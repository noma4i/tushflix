// Every event the site and the phone page may send, with every value it may carry: no free text reaches Google.
const places = ['corner', 'hero', 'text', 'footer'];
const events = {
  download_apk: { place: places },
  open_releases: { place: places },
  open_github: { place: places },
  report_problem: { place: places },
  show_prompt: {},
  copy_prompt: {},
  connect: {},
  select_tab: { tab: ['popular', 'fresh', 'hot', 'watching', 'history', 'bookmarks'] },
  open_folder: {},
  open_item: { from: ['home', 'folder', 'search'] },
  search: { result: ['found', 'empty', 'failed'] },
  play: { kind: ['movie', 'resume', 'episode'], result: ['ok', 'failed'] },
};

/** Sends one event of the list above. A missing, blocked or broken tag changes nothing for the caller. */
export function track(name, params = {}) {
  try {
    const sent = {};
    for (const [key, values] of Object.entries(events[name])) {
      if (!values.includes(params[key])) return;
      sent[key] = params[key];
    }
    window.gtag?.('event', name, sent);
  } catch {}
}
