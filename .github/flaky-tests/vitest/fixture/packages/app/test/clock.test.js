import { expect, test } from "vitest";
import { hour } from "../src/clock.js";

test("tells the hour", () => {
  expect(process.env.FAILING).not.toContain("clock");
  expect(hour(new Date(0))).toBe(0);
});
