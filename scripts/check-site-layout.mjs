#!/usr/bin/env node
/*
 * Checks the layout of the static site in site/ in a real browser, at eight screen widths. A page fails when:
 * - it scrolls sideways;
 * - a link to one of its sections lands with the heading behind the sticky header;
 * - on a phone, the header is taller than 60 px, or one of its links or buttons is lower than 44 px;
 * - a text has a contrast under 4.5:1 with its background colour, in the light or the dark theme
 *   (gradients are not taken into account);
 * - the text of a figure is smaller than 11 px;
 * - a code block, table or card goes past the right edge of the page's column;
 * - a line of text holds more than 82 characters on average;
 * - from 1152 px, its contents list ("On this page") leaves the screen while reading, or covers the text.
 * - with reduced motion asked for, anything is animated (the views above all ask for it);
 * - with motion, on a phone or a desktop screen, it scrolls sideways, a link lands behind the header, a text fades, or a
 *   block has not finished rising at the end of the page.
 * In each language, no more than 2 code blocks may scroll sideways on a desktop screen.
 *
 * Needs Node 22 or later and Chrome or Edge (CHROME_PATH names another location); installs nothing.
 * Run from the repository root:  node scripts/check-site-layout.mjs [folder for screenshots]   (exit code 1 on a failure)
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { readFile, readdir } from 'node:fs/promises';
import { createServer } from 'node:http';
import { tmpdir } from 'node:os';
import { extname, join, posix } from 'node:path';

const SITE = 'site';
const SCREENS = [
  { width: 320, height: 568 },
  { width: 390, height: 844 },
  { width: 768, height: 1024 },
  { width: 960, height: 1000 }, // the narrowest with every link in the header: 60rem in site.css
  { width: 1024, height: 768 },
  { width: 1280, height: 720 },
  { width: 1440, height: 900 },
  { width: 1920, height: 1080 },
];
const PHONE_MAX_WIDTH = 480;
const TOUCH_MAX_WIDTH = 800;
const DESKTOP_WIDTH = 1440;
const MOTION_WIDTHS = [390, 1440];
const MAX_PHONE_HEADER = 60;
const MIN_TARGET = 44;
const MIN_CONTRAST = 4.5;
const MIN_FIGURE_TEXT = 11;
const MAX_LINE = 82;
const RAIL_MIN_WIDTH = 1152;
const MAX_SCROLLING_CODE = 2;
const TABS = 4;
const BROWSER_START_MS = 20_000;
const RUN_LIMIT_MS = 60_000;
const BROWSERS = [
  process.env.CHROME_PATH,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/usr/bin/google-chrome',
  '/usr/bin/chromium',
  '/usr/bin/chromium-browser',
];
const ENGLISH = '--accept-lang=en-US'; // site/js/language.js sends a browser set to French away from the English pages
const CONTENT_TYPES = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript', '.svg': 'image/svg+xml', '.woff2': 'font/woff2', '.webp': 'image/webp' };

const pictures = process.argv[2];
if (pictures) mkdirSync(pictures, { recursive: true });

const browserPath = BROWSERS.find((path) => path && existsSync(path));
if (!browserPath) {
  console.error('No Chrome or Edge found: set CHROME_PATH.');
  process.exit(1);
}

const server = createServer(async (request, response) => {
  try {
    // 404.html names its files from the root of the published site, /opira/.
    const file = new URL(request.url, 'http://localhost').pathname.replace(/^\/opira\//, '/').replace(/\/$/, '/index.html');
    const body = await readFile(join(SITE, file));
    response.writeHead(200, { 'content-type': CONTENT_TYPES[extname(file)] ?? 'application/octet-stream' });
    response.end(body);
  } catch (error) {
    response.writeHead(error.code === 'ENOENT' ? 404 : 500);
    response.end();
  }
});
await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const address = `http://127.0.0.1:${server.address().port}`;

const profile = mkdtempSync(join(tmpdir(), 'site-layout-'));
const browser = spawn(
  browserPath,
  ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--no-first-run', '--hide-scrollbars', ENGLISH, 'about:blank'],
  { stdio: ['ignore', 'ignore', 'pipe'] },
);
const debuggerUrl = await new Promise((resolve, reject) => {
  let output = '';
  browser.stderr.on('data', (data) => {
    output += data;
    const found = output.match(/ws:\/\/\S+/);
    if (found) resolve(found[0]);
  });
  setTimeout(() => reject(new Error(`The browser did not start:\n${output}`)), BROWSER_START_MS).unref();
});

const socket = new WebSocket(debuggerUrl);
await new Promise((resolve) => (socket.onopen = resolve));
let lastId = 0;
const answers = new Map();
const listeners = new Set();
socket.onmessage = ({ data }) => {
  const message = JSON.parse(data);
  if (!message.id) {
    for (const listener of [...listeners]) listener(message);
    return;
  }
  const { resolve, reject } = answers.get(message.id);
  answers.delete(message.id);
  if (message.error) reject(new Error(message.error.message));
  else resolve(message.result);
};
const send = (method, params = {}, sessionId = undefined) =>
  new Promise((resolve, reject) => {
    answers.set(++lastId, { resolve, reject });
    socket.send(JSON.stringify({ id: lastId, method, params, sessionId }));
  });

async function openTab() {
  // A window each: a tab in the background draws no frames, and scroll-driven animations only move with frames.
  const { targetId } = await send('Target.createTarget', { url: 'about:blank', newWindow: true });
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
  await send('Page.enable', {}, sessionId);
  const run = async (expression) => {
    const { result, exceptionDetails } = await send(
      'Runtime.evaluate',
      { expression, returnByValue: true, awaitPromise: true },
      sessionId,
    );
    if (exceptionDetails) throw new Error(exceptionDetails.exception?.description ?? exceptionDetails.text);
    return result.value;
  };
  return {
    run,
    async open(page, screen, theme, motion) {
      await send(
        'Emulation.setDeviceMetricsOverride',
        { ...screen, deviceScaleFactor: 1, mobile: screen.width <= TOUCH_MAX_WIDTH },
        sessionId,
      );
      await send(
        'Emulation.setEmulatedMedia',
        {
          features: [
            { name: 'prefers-color-scheme', value: theme },
            { name: 'prefers-reduced-motion', value: motion ? 'no-preference' : 'reduce' },
          ],
        },
        sessionId,
      );
      const loaded = new Promise((resolve) => {
        const listener = (message) => {
          if (message.sessionId !== sessionId || message.method !== 'Page.loadEventFired') return;
          listeners.delete(listener);
          resolve();
        };
        listeners.add(listener);
      });
      await send('Page.navigate', { url: `${address}/${page}` }, sessionId);
      await loaded;
      const styled = await run('document.fonts.ready.then(() => document.styleSheets.length > 0 && !!document.querySelector("h1"))');
      if (!styled) throw new Error(`${page} or its stylesheet did not load`);
      const opened = (await run('location.pathname')).slice(1);
      if (opened !== page) throw new Error(`${page} sent the browser to ${opened}`);
    },
    async picture(file) {
      const { data } = await send('Page.captureScreenshot', { format: 'png' }, sessionId);
      writeFileSync(join(pictures, file), Buffer.from(data, 'base64'));
    },
  };
}

/* The functions below run inside the page. */

function measureLayout(limits) {
  const root = document.documentElement;
  const header = document.querySelector('.site-header');
  const problems = [];
  if (root.scrollWidth > innerWidth || root.scrollWidth > limits.width) {
    problems.push(`scrolls sideways: ${root.scrollWidth} px wide`);
  }
  for (const svg of document.querySelectorAll('.figure svg')) {
    const scale = svg.getBoundingClientRect().width / svg.viewBox.baseVal.width;
    for (const text of svg.querySelectorAll('text')) {
      const size = parseFloat(getComputedStyle(text).fontSize) * scale;
      if (size < limits.figureText) problems.push(`figure text "${text.textContent}" is ${size.toFixed(1)} px`);
    }
  }
  if (limits.phone) {
    const height = Math.round(header.getBoundingClientRect().height);
    if (height > limits.header) problems.push(`header is ${height} px high`);
    header.querySelector('[popover]')?.showPopover?.();
    for (const target of header.querySelectorAll('a, button')) {
      const box = target.getBoundingClientRect();
      if (box.height && Math.round(box.height) < limits.target) {
        problems.push(`"${target.textContent.trim()}" is ${Math.round(box.height)} px high`);
      }
      if (box.height && (box.left < 0 || box.right > innerWidth)) problems.push(`"${target.textContent.trim()}" is off screen`);
    }
    header.querySelector('[popover]')?.hidePopover?.();
  }
  const pen = document.createElement('canvas').getContext('2d');
  let longest = 0;
  for (const text of document.querySelectorAll('main p, main li, main td')) {
    const words = text.textContent.trim().replace(/\s+/g, ' ');
    if (words.length < limits.line * 2 || text.querySelector('p, pre, li')) continue;
    const style = getComputedStyle(text);
    pen.font = `${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
    pen.wordSpacing = style.wordSpacing;
    const width = text.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
    longest = Math.max(longest, width / (pen.measureText(words).width / words.length));
  }
  if (longest > limits.line) problems.push(`lines of about ${Math.round(longest)} characters`);
  const main = document.querySelector('main');
  const edge = main.getBoundingClientRect().right - parseFloat(getComputedStyle(main).paddingRight);
  for (const block of main.querySelectorAll('pre, .table-wrap, .card, .note')) {
    const past = Math.round(block.getBoundingClientRect().right - edge);
    if (past > 0) problems.push(`<${block.tagName.toLowerCase()}> "${block.textContent.trim().slice(0, 30)}" is ${past} px past the edge`);
  }
  const contents = document.querySelector('.toc');
  if (contents && limits.width >= limits.rail) {
    const sections = [...document.querySelectorAll('main h2[id]')].filter((heading) => !contents.contains(heading));
    for (const heading of sections.slice(1, -1)) {
      heading.scrollIntoView();
      const box = contents.getBoundingClientRect();
      if (box.top < header.getBoundingClientRect().bottom || box.bottom > innerHeight) {
        problems.push(`the contents list is not whole on screen at #${heading.id}`);
      }
    }
    const left = contents.getBoundingClientRect().left;
    const covered = [...document.querySelectorAll('main > *, main section > *')].filter(
      (block) => !contents.contains(block) && block.getBoundingClientRect().right > left,
    );
    if (covered.length) problems.push(`the contents list covers ${covered.length} blocks, first <${covered[0].tagName.toLowerCase()}>`);
    scrollTo(0, 0);
  }
  const scrolling = [...document.querySelectorAll('pre')].filter((block) => block.scrollWidth > block.clientWidth + 1).length;
  return { problems, scrolling };
}

function measureAnchors(ids) {
  const problems = [];
  for (const id of ids) {
    scrollTo(0, 0);
    document.getElementById(id).scrollIntoView();
    const hidden =
      document.querySelector('.site-header').getBoundingClientRect().bottom - document.getElementById(id).getBoundingClientRect().top;
    if (hidden > 0.5) problems.push(`#${id} lands ${Math.round(hidden)} px behind the header`);
  }
  scrollTo(0, 0);
  return problems;
}

function measureContrast(minimum) {
  const canvas = document.createElement('canvas');
  canvas.width = canvas.height = 1;
  const context = canvas.getContext('2d', { willReadFrequently: true });
  const flatten = (colours) => {
    context.clearRect(0, 0, 1, 1);
    for (const colour of colours) {
      context.fillStyle = colour;
      context.fillRect(0, 0, 1, 1);
    }
    return [...context.getImageData(0, 0, 1, 1).data].slice(0, 3);
  };
  const luminance = (colour) => {
    const [red, green, blue] = colour.map((channel) => {
      const value = channel / 255;
      return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
  };
  const found = new Map();
  const texts = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) {
    const element = texts.currentNode.parentElement;
    if (!texts.currentNode.textContent.trim() || element.closest('svg')) continue;
    const backgrounds = [];
    for (let parent = element; parent; parent = parent.parentElement) backgrounds.unshift(getComputedStyle(parent).backgroundColor);
    const behind = flatten(['#fff', ...backgrounds]);
    const colour = getComputedStyle(element).color;
    const [low, high] = [luminance(behind), luminance(flatten([`rgb(${behind})`, colour]))].sort((a, b) => a - b);
    const ratio = (high + 0.05) / (low + 0.05);
    if (ratio < minimum) {
      found.set(`${colour} ${behind}`, `contrast ${ratio.toFixed(2)}:1 on "${texts.currentNode.textContent.trim().slice(0, 30)}"`);
    }
  }
  return [...found.values()];
}

async function measureMotion(ids) {
  const problems = [];
  const frame = () => new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  const name = ({ effect }) => `${effect.target.className?.baseVal ?? effect.target.className}`.trim() || effect.target.tagName;
  const animations = document.getAnimations();
  if (!animations.length) problems.push('nothing is animated');
  await frame();
  // At the top, every block further down is as far from its place as it will ever be.
  if (document.documentElement.scrollWidth > innerWidth) problems.push('with motion, it scrolls sideways');
  for (const animation of animations) {
    const fades = animation.effect.getKeyframes().some((keyframe) => 'opacity' in keyframe);
    if (fades && !animation.effect.pseudoElement && animation.effect.target.textContent.trim()) {
      problems.push(`the text of "${name(animation)}" fades`);
    }
  }
  for (const id of ids) {
    scrollTo(0, 0);
    await frame();
    document.getElementById(id).scrollIntoView();
    await frame();
    const hidden =
      document.querySelector('.site-header').getBoundingClientRect().bottom - document.getElementById(id).getBoundingClientRect().top;
    if (hidden > 0.5) problems.push(`with motion, #${id} lands ${Math.round(hidden)} px behind the header`);
  }
  scrollTo(0, document.documentElement.scrollHeight);
  await frame();
  for (const animation of document.getAnimations()) {
    const byScroll = animation.timeline !== document.timeline;
    if (byScroll && animation.effect.getComputedTiming().progress < 1 && animation.playState !== 'finished') {
      problems.push(`"${name(animation)}" is still moving at the end of the page`);
    }
  }
  return problems;
}

/* The run: every page, screen and theme, shared between a few tabs. */

// Paths from site/: 'idea.html', 'fr/idea.html'.
const pages = (await readdir(SITE, { recursive: true }))
  .filter((file) => file.endsWith('.html'))
  .map((file) => file.replaceAll('\\', '/'))
  .sort();
const targets = new Map(pages.map((page) => [page, new Set()]));
for (const page of pages) {
  for (const [, file, id] of (await readFile(join(SITE, page), 'utf8')).matchAll(/href="([\w./-]+\.html)?#([\w-]+)"/g)) {
    if (id !== 'content') targets.get(file ? posix.join(posix.dirname(page), file) : page)?.add(id);
  }
}

const jobs = pages.flatMap((page) => [
  ...SCREENS.map((screen) => ({ page, screen, theme: 'light' })),
  { page, screen: SCREENS.find(({ width }) => width === DESKTOP_WIDTH), theme: 'dark' },
  ...SCREENS.filter(({ width }) => MOTION_WIDTHS.includes(width)).map((screen) => ({ page, screen, theme: 'light', motion: true })),
]);
const failures = [];
const scrollingCode = new Map(pages.map((page) => [posix.dirname(page), 0]));
let anchorsChecked = 0;

async function work() {
  const tab = await openTab();
  for (let job = jobs.shift(); job; job = jobs.shift()) {
    const { page, screen, theme, motion } = job;
    const problems = [];
    await tab.open(page, screen, theme, motion);
    if (motion) {
      const moving = await tab.run(`(${measureMotion})(${JSON.stringify([...targets.get(page)])})`);
      failures.push(...moving.map((problem) => `site/${page} at ${screen.width} px: ${problem}`));
      continue;
    }
    const animated = await tab.run('document.getAnimations().length');
    if (animated) problems.push(`${animated} animations although reduced motion is asked for`);
    if (pictures) await tab.picture(`${page.replace('.html', '').replaceAll('/', '-')}-${screen.width}-${theme}.png`);
    if (theme === 'light') {
      const limits = {
        width: screen.width,
        phone: screen.width <= PHONE_MAX_WIDTH,
        header: MAX_PHONE_HEADER,
        target: MIN_TARGET,
        figureText: MIN_FIGURE_TEXT,
        line: MAX_LINE,
        rail: RAIL_MIN_WIDTH,
      };
      const layout = await tab.run(`(${measureLayout})(${JSON.stringify(limits)})`);
      problems.push(...layout.problems);
      if (screen.width === DESKTOP_WIDTH) {
        const folder = posix.dirname(page);
        scrollingCode.set(folder, scrollingCode.get(folder) + layout.scrolling);
      }
      const ids = [...targets.get(page)];
      anchorsChecked += ids.length;
      problems.push(...(await tab.run(`(${measureAnchors})(${JSON.stringify(ids)})`)));
    }
    if (screen.width === DESKTOP_WIDTH) problems.push(...(await tab.run(`(${measureContrast})(${MIN_CONTRAST})`)));
    failures.push(...problems.map((problem) => `site/${page} at ${screen.width} px, ${theme}: ${problem}`));
  }
}

const jobCount = jobs.length;
let crashed = false;
const tooLong = new Promise((_, reject) => {
  setTimeout(() => reject(new Error(`not finished after ${RUN_LIMIT_MS / 1000} seconds`)), RUN_LIMIT_MS).unref();
});
try {
  await Promise.race([Promise.all(Array.from({ length: TABS }, work)), tooLong]);
} catch (error) {
  crashed = true;
  console.error(`The check itself failed: ${error.message}`);
}

await send('Browser.close').catch(() => {});
await new Promise((resolve) => (browser.exitCode === null ? browser.once('exit', resolve) : resolve()));
server.close();
try {
  rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
} catch {
  console.error(`Could not delete the temporary browser profile ${profile}`);
}

for (const [folder, count] of scrollingCode) {
  if (count > MAX_SCROLLING_CODE) failures.push(`${posix.join(SITE, folder)}/ at ${DESKTOP_WIDTH} px: ${count} code blocks scroll sideways`);
}
for (const failure of failures.sort()) console.log(failure);
console.log(
  `${pages.length} pages, ${jobCount} views, ${anchorsChecked} section links tried, ${failures.length} problems; ` +
    `code blocks that scroll sideways at ${DESKTOP_WIDTH} px, by language: ${[...scrollingCode.values()].join(', ')}.`,
);
process.exit(crashed || failures.length ? 1 : 0);
