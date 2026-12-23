import { once } from "node:events";
import { existsSync } from "node:fs";
import { createRequire } from "node:module";
import { isAbsolute, join } from "node:path";
import { pathToFileURL } from "node:url";

const [{ run, files }] = await once(process, "message");
const vitestNode = createRequire(run.vitestBinary).resolve("vitest/node");
const { createVitest } = await import(pathToFileURL(vitestNode));
const vitest = await createVitest({
  root: run.root,
  config: run.configFile ?? false,
  mode: run.mode,
  watch: false,
  reporters: [],
});
const NO_FILE = join(run.root, "no-such-file");

try {
  const selection = await selectTests();
  await new Promise((sent) => process.send(selection, sent));
} finally {
  await vitest.close();
}
process.exit();

async function selectTests() {
  await loadImportsOfTests();
  const specifications = await vitest.globTestSpecifications();
  const testFiles = specifications.map(({ moduleId }) => moduleId);
  const unloadable = [
    ...specifications.filter(lacksSetupFile).map(({ moduleId }) => moduleId),
    ...(await testsSelectedBy([NO_FILE, ...(await filesWithMissingImports())])),
  ];

  const filesWithTests = [];
  const reached = new Set(unloadable);
  for (const file of files) {
    const selected = await testsSelectedBy([file]);
    selected.forEach((test) => reached.add(test));
    if (selected.some((test) => !unloadable.includes(test) || importersOf(file).has(test))) filesWithTests.push(file);
  }
  return { testFiles, filesWithTests, reached: [...reached] };
}

async function loadImportsOfTests() {
  await testsSelectedBy([NO_FILE]);
  await loadImportsThatBrokenSetupFilesHide();
}

async function loadImportsThatBrokenSetupFilesHide() {
  const setupFiles = vitest.projects.map(({ config }) => config.setupFiles);
  vitest.projects.forEach(({ config }) => (config.setupFiles = []));
  await testsSelectedBy([NO_FILE]);
  vitest.projects.forEach(({ config }, index) => (config.setupFiles = setupFiles[index]));
}

function lacksSetupFile({ project }) {
  return project.config.setupFiles.some((file) => !existsSync(file));
}

async function testsSelectedBy(changedFiles) {
  vitest.config.related = changedFiles;
  const specifications = await vitest.getRelevantTestSpecifications();
  return specifications.map(({ moduleId }) => moduleId);
}

function environments() {
  return vitest.projects.flatMap(({ vite }) => Object.values(vite.environments));
}

async function filesWithMissingImports() {
  const imports = environments().flatMap((environment) =>
    [...environment.moduleGraph.idToModuleMap.values()].flatMap((importer) =>
      [...importer.importedModules].map((imported) => ({ environment, importer, imported })),
    ),
  );
  const missing = await Promise.all(imports.map(isMissing));
  return imports.filter((_, index) => missing[index]).map(({ importer }) => importer.file);
}

async function isMissing({ environment, importer, imported }) {
  const isWatchedOnly = imported.id === null;
  if (isWatchedOnly || imported.id.startsWith("\0")) return false;
  if (isAbsolute(imported.file) && existsSync(imported.file)) return false;
  const resolved = await environment.pluginContainer.resolveId(imported.url, importer.id).catch(() => null);
  return !resolved || resolved.meta?.["vite:alias"]?.noResolved === true;
}

function importersOf(file) {
  const modules = new Set(environments().flatMap(({ moduleGraph }) => [...(moduleGraph.getModulesByFile(file) ?? [])]));
  for (const { importers } of modules) importers.forEach((importer) => modules.add(importer));
  return new Set([...modules].map((module) => module.file));
}
