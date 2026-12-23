import { expect, test } from "bun:test";

test("adds", () => {
  expect(1 + 2).toBe(process.env.PLANTED_FAILURE ? 4 : 3);
});

test.skip("adds a planted skipped number", () => {});
