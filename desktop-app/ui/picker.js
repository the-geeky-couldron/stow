// "Choose what to back up": categories, and folders and files inside them.
import { bytes, t } from './i18n.js';

export const CATEGORIES = [
  'photos_videos', 'documents', 'audio', 'contacts', 'sms',
  'call_logs', 'calendar', 'apps', 'custom_folders',
];
/** Saved as a single export, so half of one can't be picked. */
const WHOLE = new Set(['contacts', 'sms', 'call_logs', 'calendar']);
const PAGE = 200;

/** Drops the package name from `Signal_org.thoughtcrime.securesms.apk`. */
const appTitle = (name) =>
  name.replace(/\.apks?$/i, '').replace(/_[A-Za-z][A-Za-z0-9]*(\.[A-Za-z0-9_]+)+$/, '') || name;

const newNode = (key, name) => ({ key, name, files: 0, bytes: 0, children: new Map() });

/**
 * Turns the phone's file list into one tree per category. A node's key is `category:path`, with a
 * trailing `/` for folders. Split apps are several files that only install together, so each app is
 * a single node.
 */
export function buildTree(files) {
  const roots = new Map(CATEGORIES.map((id) => [id, newNode(`${id}:`, id)]));
  for (const file of files) {
    const root = roots.get(file.categoryId);
    if (!root) continue;
    let node = root;
    const visit = (n) => {
      n.files++;
      n.bytes += file.sizeBytes;
    };
    visit(root);
    if (WHOLE.has(file.categoryId)) continue;
    const parts = file.relativePath.split('/');
    const isApp = file.categoryId === 'apps';
    const depth = isApp ? Math.min(parts.length, 2) : parts.length;
    let key = root.key;
    for (let i = 0; i < depth; i++) {
      const isFolder = i < parts.length - 1;
      key += parts[i] + (isFolder ? '/' : '');
      if (!node.children.has(key)) {
        const child = newNode(key, isApp && i === 1 ? appTitle(parts[i]) : parts[i]);
        node.children.set(key, child);
      }
      node = node.children.get(key);
      visit(node);
    }
  }
  return roots;
}

/** Keys of everything above `key`, nearest last, starting with the category itself. */
function ancestors(key) {
  const colon = key.indexOf(':');
  const out = [];
  if (key.length > colon + 1) out.push(key.slice(0, colon + 1));
  for (let i = key.indexOf('/', colon); i >= 0 && i < key.length - 1; i = key.indexOf('/', i + 1)) {
    out.push(key.slice(0, i + 1));
  }
  return out;
}

/** What is left out: the keys of unticked categories, folders and files. */
export class Choice {
  constructor(excluded = []) {
    this.excluded = new Set(excluded);
  }

  static fromCategories(categories) {
    if (categories.length === 0) return new Choice();
    return new Choice(CATEGORIES.filter((c) => !categories.includes(c)).map((c) => `${c}:`));
  }

  /** `on`, `off` or `some`. */
  state(key) {
    if ([...ancestors(key), key].some((k) => this.excluded.has(k))) return 'off';
    if (!/[:/]$/.test(key)) return 'on';
    for (const k of this.excluded) if (k.startsWith(key)) return 'some';
    return 'on';
  }

  toggle(key, roots) {
    const turnOn = this.state(key) !== 'on';
    const blocker = ancestors(key).find((k) => this.excluded.has(k));
    for (const k of [...this.excluded]) if (k.startsWith(key) && /[:/]$/.test(key)) this.excluded.delete(k);
    this.excluded.delete(key);
    if (!turnOn) {
      this.excluded.add(key);
    } else if (blocker) {
      // Ticking one thing inside an unticked folder leaves its neighbours unticked.
      this.excluded.delete(blocker);
      let node = roots.get(blocker.split(':')[0]);
      const path = [...ancestors(key), key];
      for (const step of path) {
        if (step !== node.key) node = node.children.get(step);
        if (step.length < blocker.length || node.key === key) continue;
        const next = path[path.indexOf(step) + 1];
        for (const sibling of node.children.keys()) if (sibling !== next) this.excluded.add(sibling);
      }
    }
  }

  categories() {
    const on = CATEGORIES.filter((c) => !this.excluded.has(`${c}:`));
    return on.length === CATEGORIES.length ? [] : on;
  }

  /** Folders and files left out of categories that are otherwise included. */
  exclude() {
    return [...this.excluded].filter((k) => !k.endsWith(':'));
  }

  isEmpty() {
    return CATEGORIES.every((c) => this.excluded.has(`${c}:`));
  }

  /** Files and bytes that will be copied. */
  totals(roots) {
    let [files, size] = [0, 0];
    const walk = (node) => {
      const state = this.state(node.key);
      if (state === 'on') {
        files += node.files;
        size += node.bytes;
      } else if (state === 'some') {
        node.children.forEach(walk);
      }
    };
    roots.forEach(walk);
    return { files, bytes: size };
  }

  copy() {
    return new Choice(this.excluded);
  }
}

/** Shows the dialog. `loadFiles` is called when a category is first opened. Resolves on closing. */
export function openPicker({ choice, info, roots, loadFiles, onError }) {
  const dialog = document.getElementById('picker');
  const list = document.getElementById('picker-list');
  const search = document.getElementById('picker-search');
  const total = document.getElementById('picker-total');
  const done = document.getElementById('picker-done');
  const draft = choice.copy();
  const open = new Set();
  const shown = new Map();
  let loading = null;
  search.value = '';

  const load = async (key) => {
    loading = key;
    render();
    try {
      roots = buildTree(await loadFiles());
      open.add(key);
    } catch (error) {
      onError(error);
    }
    loading = null;
    render();
  };

  const row = (node, depth, title, canOpen) => {
    const el = document.createElement('div');
    el.className = 'pick-row';
    el.dataset.key = node.key;
    el.style.setProperty('--depth', depth);
    const toggle = document.createElement('button');
    toggle.type = 'button';
    toggle.className = 'pick-open';
    toggle.textContent = loading === node.key ? '…' : '›';
    toggle.setAttribute('aria-label', t('picker.open', { name: title }));
    toggle.setAttribute('aria-expanded', open.has(node.key));
    toggle.style.visibility = canOpen ? 'visible' : 'hidden';
    toggle.disabled = loading !== null;
    toggle.onclick = () => {
      if (!roots) return load(node.key);
      if (!open.delete(node.key)) open.add(node.key);
      render(node.key);
    };
    const label = document.createElement('label');
    const box = document.createElement('input');
    box.type = 'checkbox';
    const state = draft.state(node.key);
    box.checked = state !== 'off';
    box.indeterminate = state === 'some';
    box.onchange = () => {
      draft.toggle(node.key, roots);
      render();
    };
    const name = document.createElement('span');
    name.className = 'pick-name';
    name.dir = 'auto';
    name.textContent = title;
    label.append(box, name);
    const size = document.createElement('span');
    size.className = 'row-val mono';
    size.textContent = node.files === undefined ? '' : bytes(node.bytes);
    el.append(toggle, label, size);
    return el;
  };

  const more = (node, count, depth) => {
    const el = document.createElement('button');
    el.type = 'button';
    el.className = 'link-btn pick-more';
    el.style.setProperty('--depth', depth);
    el.textContent = t('picker.more', { n: count });
    el.onclick = () => {
      shown.set(node.key, (shown.get(node.key) ?? PAGE) + PAGE);
      render();
    };
    return el;
  };

  const sorted = (node) =>
    [...node.children.values()].sort(
      (a, b) => (b.children.size > 0) - (a.children.size > 0) || a.name.localeCompare(b.name)
    );

  const addChildren = (rows, node, depth) => {
    const children = sorted(node);
    const limit = shown.get(node.key) ?? PAGE;
    for (const child of children.slice(0, limit)) {
      rows.push(row(child, depth, child.name, child.children.size > 0));
      if (open.has(child.key)) addChildren(rows, child, depth + 1);
    }
    if (children.length > limit) rows.push(more(node, children.length - limit, depth));
  };

  function render() {
    const focused = document.activeElement?.closest?.('.pick-row')?.dataset.key;
    const rows = [];
    const query = search.value.trim().toLowerCase();
    if (query && roots) {
      const found = [];
      const walk = (node) => {
        if (node.children.size === 0 && !node.key.endsWith(':')) {
          if (node.key.slice(node.key.indexOf(':') + 1).toLowerCase().includes(query)) found.push(node);
        } else node.children.forEach(walk);
      };
      roots.forEach(walk);
      const limit = shown.get('?') ?? PAGE;
      for (const node of found.slice(0, limit)) rows.push(row(node, 0, node.name, false));
      if (found.length > limit) rows.push(more({ key: '?' }, found.length - limit, 0));
      if (found.length === 0) {
        const none = document.createElement('div');
        none.className = 'ledger-empty';
        none.textContent = t('picker.none');
        rows.push(none);
      }
    } else {
      for (const id of CATEGORIES) {
        const known = info?.categories.find((c) => c.id === id);
        const node = roots?.get(id) ?? {
          key: `${id}:`, files: known?.fileCount, bytes: known?.totalBytes, children: new Map(),
        };
        const canOpen = !WHOLE.has(id) && !!info && node.files > 0;
        rows.push(row(node, 0, t(`cat.${id}`), canOpen));
        if (roots && open.has(node.key)) addChildren(rows, node, 1);
      }
    }
    list.replaceChildren(...rows);
    if (focused) {
      list.querySelector(`[data-key="${CSS.escape(focused)}"] input`)?.focus();
    }
    if (roots) {
      const sum = draft.totals(roots);
      total.textContent = t('picker.total', { n: sum.files, size: bytes(sum.bytes) });
      done.disabled = sum.files === 0;
    } else {
      total.textContent = info ? '' : t('picker.pair_first');
      done.disabled = draft.isEmpty();
    }
  }

  const searchable = async () => {
    if (search.value.trim() && !roots && info && !loading) await load('');
    else render();
  };

  return new Promise((resolve) => {
    search.oninput = searchable;
    search.disabled = !info;
    document.getElementById('picker-all').onclick = () => {
      draft.excluded.clear();
      render();
    };
    document.getElementById('picker-cancel').onclick = () => dialog.close('cancel');
    done.onclick = () => dialog.close('done');
    dialog.onclose = () => resolve({ choice: dialog.returnValue === 'done' ? draft : choice, roots });
    dialog.oncancel = () => {
      dialog.returnValue = 'cancel';
    };
    render();
    dialog.showModal();
  });
}
