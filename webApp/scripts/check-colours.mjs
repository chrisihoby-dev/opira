#!/usr/bin/env node
/*
 * Colours live in src/styles.css, and pages name them. Part of `npm run lint`. It fails when:
 * - a file of src/app writes a colour value (#abc, rgb(), hsl(), or a name such as white);
 * - a page uses a token (`var(--name)`) that styles.css does not define: the browser then drops the declaration silently;
 * - styles.css brings back one of the indigo and violet values used before December 2026.
 * Run from anywhere:  node webApp/scripts/check-colours.mjs
 */
import {readdirSync, readFileSync} from 'node:fs';
import {dirname, join, relative, sep} from 'node:path';
import {fileURLToPath} from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', 'src');
// A drawing in a data address cannot read the page's tokens.
const ALLOWED = ['app/utils/default-cover.ts'];
const VALUE = /#[0-9a-f]{3,8}\b|\b(?:rgb|hsl)a?\(/gi;
const NAMED = /:\s*(?:white|black|red|green|blue|gr[ae]y|orange|yellow|purple|indigo|violet)\b/gi;
const OLD_PURPLE = /#(?:4f46e5|4338ca|3730a3|312e81|6366f1|7c3aed|6d28d9|8b5cf6|5b21b6|e0e7ff|eef2ff|ede9fe)\b|\b(?:79, ?70, ?229|99, ?102, ?241|124, ?58, ?237|139, ?92, ?246)\b/gi;

const withoutComments = (text) => text.replace(/\/\*[\s\S]*?\*\//g, (comment) => comment.replace(/[^\n]/g, ' '));
const lineOf = (text, index) => text.slice(0, index).split('\n').length;

const problems = [];
const report = (file, text, pattern, message) => {
  for (const match of text.matchAll(pattern)) {
    problems.push(`src/${file}:${lineOf(text, match.index)}  ${message(match)}`);
  }
};

const styles = withoutComments(readFileSync(join(ROOT, 'styles.css'), 'utf8'));
const defined = new Set([...styles.matchAll(/^\s*(--[a-z0-9-]+)\s*:/gm)].map((match) => match[1]));
report('styles.css', styles, OLD_PURPLE, (match) => `${match[0]} is one of the old purple values`);

const files = readdirSync(join(ROOT, 'app'), {recursive: true, withFileTypes: true})
  .filter((entry) => entry.isFile() && /\.(?:css|html|ts)$/.test(entry.name) && !entry.name.endsWith('.spec.ts'))
  .map((entry) => relative(ROOT, join(entry.parentPath, entry.name)).split(sep).join('/'));

for (const file of files) {
  const text = withoutComments(readFileSync(join(ROOT, file), 'utf8'));
  if (!ALLOWED.includes(file) && !file.endsWith('.html')) {
    report(file, text, VALUE, (match) => `the colour ${match[0]} belongs in styles.css`);
  }
  if (file.endsWith('.css')) {
    report(file, text, NAMED, (match) => `the colour "${match[0].replace(/^:\s*/, '')}" belongs in styles.css`);
  }
  if (file.endsWith('.html')) {
    report(file, text, /style="[^"]*(?:#[0-9a-f]{3,8}\b|rgba?\()[^"]*"/gi, (match) => `${match[0]} writes a colour`);
  }
  for (const match of text.matchAll(/var\((--(?!p-)[a-z0-9-]+)/g)) {
    if (!defined.has(match[1])) {
      problems.push(`src/${file}:${lineOf(text, match.index)}  ${match[1]} is not defined in styles.css`);
    }
  }
}

if (problems.length > 0) {
  console.error(`${problems.length} colour problems:\n${problems.join('\n')}`);
  process.exit(1);
}
console.log(`Colours: ${files.length} files, ${defined.size} tokens, no problem.`);
