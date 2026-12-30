#!/usr/bin/env node
/*
 * What a screen reader needs from each page (src/app/pages). Part of `npm run lint`. It fails when:
 * - a page has no `<h1>`, or shows two at once (one `<h1>` in each branch of an `@if` is fine);
 * - a heading skips a level: an `<h3>` in a page without an `<h2>`;
 * - a page has its own `<main>`: the app already puts every page in one.
 * Run from anywhere:  node webApp/scripts/check-pages.mjs
 */
import {readdirSync, readFileSync} from 'node:fs';
import {dirname, join} from 'node:path';
import {fileURLToPath} from 'node:url';

const PAGES = join(dirname(fileURLToPath(import.meta.url)), '..', 'src', 'app', 'pages');

/** Two `<h1>` can stand together unless a branch closes between them (`} @else`, `@case`). */
const together = (template) => template.split(/<h1\b/).slice(1, -1).some((between) => !/\}\s*@(?:else|case|default)/.test(between));

const files = readdirSync(PAGES, {recursive: true, encoding: 'utf8'}).filter((file) => /\.component\.(?:html|ts)$/.test(file));
const templates = files
  .map((file) => ({file: file.replaceAll('\\', '/'), text: readFileSync(join(PAGES, file), 'utf8')}))
  .filter(({file, text}) => file.endsWith('.html') || /^\s*template: `/m.test(text));

const problems = templates.flatMap(({file, text}) => {
  const has = (level) => new RegExp(`<h${level}\\b`).test(text);
  return [
    !has(1) && 'no <h1>: a screen reader cannot tell what the page is',
    together(text) && 'two <h1> can show at once',
    ...[3, 4, 5, 6].map((level) => has(level) && !has(level - 1) && `<h${level}> without an <h${level - 1}>`),
    /<main\b/.test(text) && 'its own <main>: the app already has one around every page',
  ].filter(Boolean).map((problem) => `src/app/pages/${file}  ${problem}`);
});

if (problems.length > 0) {
  console.error(`Pages: ${problems.length} problem(s)\n${problems.join('\n')}`);
  process.exit(1);
}
console.log(`Pages: ${templates.length} pages, no problem.`);
