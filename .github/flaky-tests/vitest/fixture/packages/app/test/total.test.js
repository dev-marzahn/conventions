import { expect, test } from "vitest";
import { total } from "../src/total.js";

test("totals", () => {
  expect(process.env.FAILING).not.toContain("total");
  expect(total([1, 2])).toBe("3 EUR");
});
