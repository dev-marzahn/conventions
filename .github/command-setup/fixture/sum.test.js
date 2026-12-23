import { expect, test } from "vitest";

test("adds", () => {
  expect(1 + 2).toBe(process.env.PLANTED_FAILURE ? 4 : 3);
});
