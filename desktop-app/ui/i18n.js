// Texts live in locales/<language>.json. English fills any gap.

/** Languages in the picker, each named in its own script. */
export const LANGUAGES = [
  ['en', 'English'],
  ['zh', '简体中文'],
  ['hi', 'हिन्दी'],
  ['es', 'Español'],
  ['ar', 'العربية'],
  ['fr', 'Français'],
  ['bn', 'বাংলা'],
  ['pt', 'Português (Brasil)'],
  ['ru', 'Русский'],
  ['id', 'Bahasa Indonesia'],
  ['ur', 'اردو'],
  ['de', 'Deutsch'],
  ['ja', '日本語'],
  ['mr', 'मराठी'],
  ['vi', 'Tiếng Việt'],
  ['it', 'Italiano'],
];

const RTL = new Set(['ar', 'ur']);
const UNITS = ['B', 'KB', 'MB', 'GB', 'TB'];

let language = 'en';
let texts = {};
let english = {};
let plural = new Intl.PluralRules('en');

const load = async (code) => (await fetch(`locales/${code}.json`)).json();

/** The best supported language for the computer's own list of preferences. */
export function preferredLanguage(wanted = navigator.languages) {
  const known = LANGUAGES.map(([code]) => code);
  for (const tag of wanted) {
    const exact = known.find((code) => code.toLowerCase() === tag.toLowerCase());
    const base = tag.split('-')[0].toLowerCase();
    const found = exact || known.find((code) => code.split('-')[0] === base);
    if (found) return found;
  }
  return 'en';
}

export async function setLanguage(code) {
  language = LANGUAGES.some(([known]) => known === code) ? code : 'en';
  english = await load('en');
  texts = language === 'en' ? english : await load(language);
  plural = new Intl.PluralRules(language);
  document.documentElement.lang = language;
  document.documentElement.dir = RTL.has(language) ? 'rtl' : 'ltr';
  for (const el of document.querySelectorAll('[data-i18n]')) {
    el.textContent = t(el.dataset.i18n);
  }
  for (const el of document.querySelectorAll('[data-i18n-label]')) {
    const text = t(el.dataset.i18nLabel);
    el.setAttribute('aria-label', text);
    if ('placeholder' in el) el.placeholder = text;
  }
}

/** Latin digits everywhere, to match sizes, versions and PINs. */
export const number = (n) => new Intl.NumberFormat(language, { numberingSystem: 'latn' }).format(n);

/** Looks up a text. `{n}` picks the plural form; other `{names}` are filled in as they are. */
export function t(key, args = {}) {
  let text = texts[key] ?? english[key] ?? key;
  if (typeof text === 'object') text = text[plural.select(args.n)] ?? text.other;
  return text.replace(/\{(\w+)\}/g, (_, name) => {
    const value = name === 'n' ? number(args.n) : String(args[name] ?? '');
    // Keeps paths, sizes and names in their own direction inside right-to-left sentences.
    return RTL.has(language) ? `\u2068${value}\u2069` : value;
  });
}

export function bytes(value) {
  let size = value || 0;
  let unit = 0;
  while (size >= 1024 && unit < UNITS.length - 1) {
    size /= 1024;
    unit++;
  }
  const digits = unit === 0 ? 0 : unit >= 3 ? 2 : 1;
  return `${size.toFixed(digits)} ${UNITS[unit]}`;
}

export function date(ms) {
  if (!ms) return '';
  const format = { dateStyle: 'medium', numberingSystem: 'latn' };
  return new Intl.DateTimeFormat(language, format).format(ms);
}

/** A message for an error from the Rust side. */
export function errorText(error) {
  if (!error?.code) return t('err.internal', { detail: error?.message ?? String(error) });
  const key = `err.${error.code}`;
  return key in english ? t(key, error.args) : t('err.internal', { detail: error.code });
}
