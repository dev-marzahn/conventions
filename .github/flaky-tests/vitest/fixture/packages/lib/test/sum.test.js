import { expect, test } from "vitest";
import { sum } from "../src/sum.js";

test("adds", () => {
  expect(process.env.FAILING).not.toContain("sum");
  expect(sum(1, 2)).toBe(3);
});
