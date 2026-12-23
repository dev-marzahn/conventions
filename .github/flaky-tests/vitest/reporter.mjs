import { randomUUID } from "node:crypto";
import { mkdirSync, realpathSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { stripVTControlCharacters } from "node:util";

const RESULTS = process.env.FLAKY_TESTS_RESULTS;

export default class FlakyTestsReporter {
  #resultFile = join(RESULTS, `${randomUUID()}.json`);
  #run;

  onInit(vitest) {
    this.#run = {
      root: vitest.config.root,
      workingDirectory: process.cwd(),
      configFile: vitest.vite.config.configFile,
      mode: vitest.vite.config.mode,
      vitestBinary: realpathSync(process.argv[1]),
    };
    mkdirSync(RESULTS, { recursive: true });
    this.#write({});
  }

  onTestRunEnd(testModules, unhandledErrors, reason) {
    const failures = testModules.filter((testModule) => !testModule.ok()).map(failureOf);
    const failedByTestsAlone = failures.length > 0 && unhandledErrors.length === 0 && reason === "failed";
    if (failedByTestsAlone) process.exitCode = undefined;
    process.once("exit", (exitCode) => {
      this.#write({
        outcome: {
          failures,
          failedBesidesTests: exitCode !== 0,
          unhandledErrors: unhandledErrors.map(messageOf),
        },
      });
    });
  }

  #write(result) {
    writeFileSync(this.#resultFile, JSON.stringify({ ...this.#run, ...result }));
  }
}

function failureOf(testModule) {
  const outsideTests = [testModule, ...testModule.children.allSuites()].flatMap((suite) => suite.errors().map(messageOf));
  const inTests = [...testModule.children.allTests("failed")].flatMap((testCase) =>
    testCase.result().errors.map((error) => `${testCase.fullName}: ${messageOf(error)}`),
  );
  return { file: testModule.moduleId, message: [...outsideTests, ...inTests].join("\n") };
}

function messageOf(error) {
  return stripVTControlCharacters(String(error.message));
}
