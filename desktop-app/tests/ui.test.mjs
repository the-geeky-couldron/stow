import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { test } from 'node:test';

import { LANGUAGES, preferredLanguage } from '../ui/i18n.js';
import { buildTree, Choice } from '../ui/picker.js';

const read = (path) => readFileSync(new URL(`../ui/${path}`, import.meta.url), 'utf8');
const locale = (code) => JSON.parse(read(`locales/${code}.json`));
const english = locale('en');

test('every text the page uses exists, and none is left over', () => {
  const html = read('index.html');
  const js = ['renderer.js', 'picker.js', 'i18n.js'].map(read).join('\n');
  const used = new Set();
  for (const [, key] of html.matchAll(/data-i18n(?:-label)?="([^"]+)"/g)) used.add(key);
  for (const [, key] of js.matchAll(/'([a-z_]+\.[a-z_]+)'/g)) if (key in english) used.add(key);
  for (const [, key] of js.matchAll(/\bt\('([^']+)'/g)) used.add(key);
  for (const key of used) assert.ok(key in english, key);
  const dynamic = /^(cat|err|progress)\./;
  const unused = Object.keys(english).filter((k) => !used.has(k) && !dynamic.test(k));
  assert.deepEqual(unused, []);
});

test('every error from the Rust side has a text', () => {
  const root = new URL('../', import.meta.url);
  const dirs = ['core/src/', 'src-tauri/src/'];
  const rust = dirs.flatMap((d) =>
    readdirSync(new URL(d, root)).map((f) => readFileSync(new URL(d + f, root), 'utf8'))
  );
  const codes = [...rust.join('\n').matchAll(/(?:StowError|Self)::new\(\s*"([a-z_]+)"/g)].map((m) => m[1]);
  assert.ok(codes.length > 20);
  for (const code of codes) assert.ok(`err.${code}` in english, code);
});

test('every language is complete, with the same blanks and the right plural forms', () => {
  const files = readdirSync(new URL('../ui/locales/', import.meta.url)).map((f) => f.replace('.json', ''));
  assert.deepEqual(files.sort(), LANGUAGES.map(([code]) => code).sort());
  const blanks = (text) => [...text.matchAll(/\{\w+\}/g)].map((m) => m[0]).sort().join();
  for (const [code] of LANGUAGES) {
    const texts = locale(code);
    assert.deepEqual(Object.keys(texts), Object.keys(english), code);
    const forms = new Intl.PluralRules(code).resolvedOptions().pluralCategories.sort();
    for (const [key, original] of Object.entries(english)) {
      const text = texts[key];
      const where = `${code} ${key}`;
      assert.equal(typeof text, typeof original, where);
      if (typeof text === 'string') {
        assert.ok(text.trim(), where);
        assert.equal(blanks(text), blanks(original), where);
        continue;
      }
      assert.deepEqual(Object.keys(text).sort(), forms, where);
      for (const [form, value] of Object.entries(text)) {
        // "One file" and "two files" may be written without the number.
        const optional = ['zero', 'one', 'two'].includes(form);
        const strip = (s) => (optional ? s.replace('{n}', '') : s);
        assert.equal(blanks(strip(value)), blanks(strip(original.other)), `${where} ${form}`);
      }
    }
  }
});

test('the computer language picks the closest translation', () => {
  assert.equal(preferredLanguage(['xx', 'en-GB']), 'en');
  assert.equal(preferredLanguage(['xx']), 'en');
});

const file = (categoryId, relativePath, sizeBytes = 1) => ({ categoryId, relativePath, sizeBytes });
const files = [
  file('photos_videos', 'DCIM/Camera/1.jpg', 10),
  file('photos_videos', 'DCIM/Camera/2.jpg', 20),
  file('photos_videos', 'DCIM/Shots/3.png', 5),
  file('documents', 'DCIM/notes.txt', 7),
  file('apps', 'Apps/Signal_org.thoughtcrime.securesms.apks/base.apk', 100),
  file('apps', 'Apps/Signal_org.thoughtcrime.securesms.apks/split.apk', 50),
  file('contacts', 'Contacts/contacts.vcf', 3),
];

test('the tree adds up, keeps split apps whole and doesn’t open exports', () => {
  const roots = buildTree(files);
  assert.equal(roots.get('photos_videos').bytes, 35);
  assert.equal(roots.get('contacts').children.size, 0);
  const apps = roots.get('apps').children.get('apps:Apps/').children;
  const signal = apps.get('apps:Apps/Signal_org.thoughtcrime.securesms.apks/');
  assert.deepEqual([signal.name, signal.files, signal.children.size], ['Signal', 2, 0]);
});

test('ticking and unticking keeps parents, neighbours and totals right', () => {
  const roots = buildTree(files);
  const choice = new Choice();
  const camera = 'photos_videos:DCIM/Camera/';
  choice.toggle(camera, roots);
  assert.equal(choice.state('photos_videos:'), 'some');
  assert.equal(choice.state(`${camera}1.jpg`), 'off');
  assert.equal(choice.state('documents:DCIM/notes.txt'), 'on');
  assert.deepEqual(choice.totals(roots), { files: 5, bytes: 165 });

  choice.toggle(`${camera}1.jpg`, roots);
  assert.deepEqual(choice.exclude(), [`${camera}2.jpg`]);
  choice.toggle('photos_videos:', roots);
  assert.equal(choice.state('photos_videos:'), 'on');
  assert.deepEqual(choice.exclude(), []);

  choice.toggle('photos_videos:', roots);
  assert.ok(!choice.categories().includes('photos_videos'));
  choice.toggle(`${camera}2.jpg`, roots);
  assert.equal(choice.state('photos_videos:'), 'some');
  assert.deepEqual(choice.exclude().sort(), [`${camera}1.jpg`, 'photos_videos:DCIM/Shots/']);
  assert.equal(choice.totals(roots).bytes, 180);
});

test('categories can be unticked before the phone is paired', () => {
  const choice = new Choice();
  choice.toggle('sms:', null);
  assert.equal(choice.categories().length, 8);
  assert.equal(Choice.fromCategories(choice.categories()).state('sms:'), 'off');
  assert.deepEqual(new Choice().categories(), []);
});
