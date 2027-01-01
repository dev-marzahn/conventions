import { execFileSync } from "node:child_process";
import { lstatSync, readFileSync } from "node:fs";
import { join, resolve } from "node:path";

const RELEASE = /^\d+\.\d+\.\d+$/;
const WORKFLOWS = ".github/workflows/";
const SOURCES = [
  "*.gradle.kts",
  "*.versions.toml",
  ":(glob)**/project.yaml",
  ":(glob)**/module.yaml",
  "*.module-template.yaml",
  `:(glob)${WORKFLOWS}*.yml`,
  `:(glob)${WORKFLOWS}*.yaml`,
];
const GITHUB_USE = /^dev-marzahn\/conventions\/\.github\/[\w.-]+(?:\/[\w.-]+)*@([^\s]+)$/;
const BLOCK_SCALAR_HEADER = /^[|>][+-]?([1-9]?)[+-]?(?:[ \t]+#.*|[ \t]*)$/;
const FIRST_INDENT = /(?:[ \t]*\n)*([ \t]*)/y;
const BLOCK_KEY = /^((?:[^:#]|:(?![ \t]|$)|(?<![ \t])#)*?):(?=[ \t]|$)/;
const FLOW_TRIVIA = /(?:[ \t\n]+|#[^\n]*|\?(?=[ \t\n]))*/y;
const DOUBLE_QUOTED = /"((?:\\[\s\S]|[^"\\])*)"/y;
const SINGLE_QUOTED = /'((?:''|[^'])*)'/y;
const BLOCK_VALUE = /(?:[^\n#]|(?<![ \t])#)*/y;
const FLOW_SCALAR = /(?:[^:,{}\[\]\n#]|:(?![ \t\n,{}\[\]]|$)|(?<![ \t])#)*/y;
const COORDINATE = /com\.github\.dev-marzahn\.conventions:[a-z-]+:([^'"\s]+)/.source;
const BARE_COORDINATE = new RegExp(`^${COORDINATE}$`);
const QUOTED_COORDINATE = new RegExp(`^['"]${COORDINATE}['"]$`);
const KOTLIN_CODE = /\/\/[^\n]*|\/\*|'(?:\\.|[^'\\\n])'|"""|"|[{}]/g;
const KOTLIN_COMMENT = /\/\*|\*\//g;
const KOTLIN_STRING = /\\.|\$\{|"/g;
const KOTLIN_RAW = /\$\{|"""/g;
const TOML_TOKENS = /#[^\n]*|'[^'\n]*'|"(?:\\.|[^"\\\n])*"/g;
const ALLOWED_DAYS = 7;
const DAY_IN_MS = 24 * 60 * 60 * 1000;

const parts = (version) => version.split(".").map(Number);

const newestFirst = (a, b) => {
  const [x, y] = [parts(a), parts(b)];
  const differing = x.findIndex((part, i) => part !== y[i]);
  return differing === -1 ? 0 : y[differing] - x[differing];
};

const git = (dir, ...args) => execFileSync("git", ["-C", dir, ...args], { encoding: "utf8", maxBuffer: Infinity });

const trackedSources = (dir) => git(dir, "ls-files", "-z", "--", ...SOURCES).split("\0").filter(Boolean);

const releasesIn = (dir) =>
  git(dir, "for-each-ref", "--format=%(refname:lstrip=2) %(creatordate:unix)", "refs/tags")
    .split("\n")
    .map((line) => line.split(" "))
    .filter(([tag]) => RELEASE.test(tag))
    .map(([version, seconds]) => ({ version, publishedAt: Number(seconds) * 1000 }))
    .sort((a, b) => newestFirst(a.version, b.version));

function kotlinStrings(text) {
  const strings = [];
  const stack = [KOTLIN_CODE];
  let offset = 0;
  let start = 0;
  while (offset < text.length) {
    const mode = stack.at(-1);
    mode.lastIndex = offset;
    const match = mode.exec(text);
    if (!match) break;
    offset = mode.lastIndex;
    const token = match[0];
    if (token === "/*") stack.push(KOTLIN_COMMENT);
    else if (token === "*/" || (token === "}" && stack.length > 1)) stack.pop();
    else if (token === "${" || (token === "{" && stack.length > 1)) {
      start = -1;
      stack.push(KOTLIN_CODE);
    } else if (token === '"' || token === '"""') {
      if (mode === KOTLIN_CODE) {
        if (stack.length === 1) start = match.index;
        stack.push(token === '"' ? KOTLIN_STRING : KOTLIN_RAW);
      } else {
        stack.pop();
        if (mode === KOTLIN_STRING && start >= 0) strings.push(text.slice(start, offset));
      }
    }
  }
  return strings;
}

function lineEnd(source, from) {
  const nl = source.indexOf("\n", from);
  return nl === -1 ? source.length : nl;
}

const nextLine = (source, from) => Math.min(lineEnd(source, from) + 1, source.length);

function skipSpaces(source, i) {
  while (source[i] === " " || source[i] === "\t") i++;
  return i;
}

function skipFlowTrivia(source, start) {
  FLOW_TRIVIA.lastIndex = start;
  FLOW_TRIVIA.exec(source);
  return FLOW_TRIVIA.lastIndex;
}

function readQuoted(source, start) {
  const single = source[start] === "'";
  const pattern = single ? SINGLE_QUOTED : DOUBLE_QUOTED;
  pattern.lastIndex = start;
  const match = pattern.exec(source);
  if (!match) return { value: "", end: source.length };
  const value = single ? match[1].replaceAll("''", "'") : match[1].replace(/\\(.)/g, "$1");
  return { value, end: pattern.lastIndex };
}

function readPlain(source, start, pattern) {
  pattern.lastIndex = start;
  const match = pattern.exec(source);
  return { value: match[0].trim(), end: pattern.lastIndex };
}

function skipIndentedLines(source, start, minIndent) {
  let end = start;
  while (end < source.length) {
    const content = skipSpaces(source, end);
    if (content < lineEnd(source, end) && content - end < minIndent) break;
    end = nextLine(source, end);
  }
  return end;
}

function firstIndent(source, start) {
  FIRST_INDENT.lastIndex = start;
  return FIRST_INDENT.exec(source)[1].length;
}

function readBlockScalar(source, headerStart, parentIndent) {
  const headerEnd = lineEnd(source, headerStart);
  const header = BLOCK_SCALAR_HEADER.exec(source.slice(headerStart, headerEnd));
  if (!header) return null;
  const start = nextLine(source, headerEnd);
  const contentIndent = header[1]
    ? parentIndent + Number(header[1])
    : Math.max(parentIndent + 1, firstIndent(source, start));
  const end = skipIndentedLines(source, start, contentIndent);
  return { value: source.slice(start, end).trim(), end };
}

const isQuote = (ch) => ch === "'" || ch === '"';

function tryPushFlow(flow, ch) {
  if (ch !== "{" && ch !== "[") return false;
  flow.push({ key: undefined });
  return true;
}

function readScalar(source, start, plainPattern) {
  const i = skipSpaces(source, start);
  return isQuote(source[i]) ? readQuoted(source, i) : readPlain(source, i, plainPattern);
}

function readBlockKey(source, start, end) {
  if (isQuote(source[start])) {
    const { value, end: quoteEnd } = readQuoted(source, start);
    const colon = skipSpaces(source, quoteEnd);
    return source[colon] === ":" && (colon + 1 >= source.length || /[ \t\n]/.test(source[colon + 1]))
      ? { key: value, afterColon: colon + 1 }
      : null;
  }
  const match = BLOCK_KEY.exec(source.slice(start, end));
  return match ? { key: match[1].trim(), afterColon: start + match[0].length } : null;
}

function advanceFlow(source, start, flow, scalars) {
  const i = skipFlowTrivia(source, start);
  if (i >= source.length) return i;
  const ch = source[i];
  if (tryPushFlow(flow, ch)) return i + 1;
  if (ch === "}" || ch === "]") {
    flow.pop();
    return flow.length === 0 ? nextLine(source, i + 1) : i + 1;
  }
  const entry = flow.at(-1);
  if (ch === ",") {
    entry.key = undefined;
    return i + 1;
  }
  const scalar = readScalar(source, i, FLOW_SCALAR);
  const next = skipFlowTrivia(source, scalar.end);
  if (source[next] === ":") {
    scalars.push({ text: scalar.value });
    entry.key = scalar.value;
    return next + 1;
  }
  scalars.push({ text: scalar.value, key: entry.key });
  return next;
}

function advanceBlock(source, startOfLine, flow, scalars) {
  const end = lineEnd(source, startOfLine);
  const next = Math.min(end + 1, source.length);
  const content = skipSpaces(source, startOfLine);
  if (content >= end || source[content] === "#") return next;

  let i = content;
  let indicatorIndent = content - startOfLine;
  while (/[-?]/.test(source[i]) && (i + 1 === end || source[i + 1] === " " || source[i + 1] === "\t")) {
    indicatorIndent = i - startOfLine;
    i = skipSpaces(source, i + 1);
  }
  const indent = i - startOfLine;
  if (i >= end || source[i] === "#") return next;
  if (tryPushFlow(flow, source[i])) return i + 1;
  const blockItem = readBlockScalar(source, i, indicatorIndent);
  if (blockItem) {
    scalars.push({ text: blockItem.value });
    return blockItem.end;
  }

  const entry = readBlockKey(source, i, end);
  if (!entry) {
    const scalar = readScalar(source, i, BLOCK_VALUE);
    scalars.push({ text: scalar.value });
    const following = nextLine(source, scalar.end);
    return isQuote(source[i]) || i === content ? following : skipIndentedLines(source, following, indicatorIndent + 1);
  }
  scalars.push({ text: entry.key });

  const valueStart = skipSpaces(source, entry.afterColon);
  const valueEnd = lineEnd(source, valueStart);
  if (valueStart >= valueEnd || source[valueStart] === "#") return nextLine(source, valueEnd);
  if (tryPushFlow(flow, source[valueStart])) return valueStart + 1;
  const blockValue = readBlockScalar(source, valueStart, indent);
  if (blockValue) {
    scalars.push({ text: blockValue.value, key: entry.key });
    return blockValue.end;
  }
  const scalar = readScalar(source, valueStart, BLOCK_VALUE);
  scalars.push({ text: scalar.value, key: entry.key });
  const following = nextLine(source, scalar.end);
  return /['"&!]/.test(source[valueStart]) ? following : skipIndentedLines(source, following, indent + 1);
}

function yamlScalars(text) {
  const source = text.replace(/\r\n?/g, "\n");
  const scalars = [];
  const flow = [];
  let i = 0;
  while (i < source.length) {
    i = (flow.length > 0 ? advanceFlow : advanceBlock)(source, i, flow, scalars);
  }
  return scalars;
}

export const yamlUses = (text) =>
  yamlScalars(text)
    .filter(({ key, text }) => key === "uses" && text)
    .map(({ text }) => text);

const captured = (pattern, texts) => texts.map((text) => pattern.exec(text)?.[1]).filter(Boolean);

function versions(file, text) {
  if (file.endsWith(".toml")) return captured(QUOTED_COORDINATE, text.match(TOML_TOKENS) ?? []);
  if (file.endsWith(".kts")) return captured(QUOTED_COORDINATE, kotlinStrings(text));
  if (file.startsWith(WORKFLOWS)) return captured(GITHUB_USE, yamlUses(text));
  return captured(BARE_COORDINATE, yamlScalars(text).map((scalar) => scalar.text));
}

function pinsIn(dir) {
  return trackedSources(dir).flatMap((file) => {
    const path = join(dir, file);
    if (!lstatSync(path, { throwIfNoEntry: false })?.isFile()) return [];
    return versions(file, readFileSync(path, "utf8")).map((version) => ({ file, version }));
  });
}

export function drift({ consumer, conventions, now }) {
  const pins = pinsIn(consumer);
  const releases = releasesIn(conventions);
  if (pins.length === 0) return { ok: false, message: "No conventions version is pinned." };
  const unreleased = pins.filter((pin) => !releases.some((release) => release.version === pin.version));
  if (unreleased.length > 0) {
    return { ok: false, message: unreleased.map((pin) => `${pin.file} pins ${pin.version}, which is no release.`).join("\n") };
  }
  const oldest = pins.reduce((a, b) => (newestFirst(a.version, b.version) > 0 ? a : b));
  const newer = releases.filter((release) => newestFirst(release.version, oldest.version) < 0);
  if (newer.length === 0) return { ok: true, message: `${oldest.file} pins ${oldest.version}, the newest release.` };
  const supersededAt = Math.min(...newer.map((release) => release.publishedAt));
  const days = Math.ceil(((now - supersededAt) / DAY_IN_MS) * 10) / 10;
  return {
    ok: days <= ALLOWED_DAYS,
    message: `${oldest.file} pins ${oldest.version}, superseded for ${days} of ${ALLOWED_DAYS} allowed days; the newest release is ${releases[0].version}.`,
  };
}

if (process.argv[1] && resolve(process.argv[1]) === import.meta.filename) {
  const result = drift({ consumer: process.argv[2] ?? ".", conventions: import.meta.dirname, now: Date.now() });
  console.log(result.message);
  process.exitCode = result.ok ? 0 : 1;
}
