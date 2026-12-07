import assert from "node:assert/strict";
import { describe, test } from "node:test";

import { parseForcedVariants } from "../src/runtime/captureBridge";

describe("parseForcedVariants", () => {
  test("reads every forced variant of the link", () => {
    assert.deepEqual(
      parseForcedVariants(
        "myapp://home?detour_experiments_force=promo%3AB&detour_experiments_force=darkMode:A",
      ),
      { promo: "B", darkMode: "A" },
    );
  });

  // The README says to put the screen's route in the link, so the route must not change the variant.
  test("reads the variant with a route and without a path alike", () => {
    const forced = { pr75_main: "B" };
    assert.deepEqual(
      parseForcedVariants("myapp://checkout?detour_experiments_force=pr75_main:B"),
      forced,
    );
    assert.deepEqual(parseForcedVariants("myapp://?detour_experiments_force=pr75_main:B"), forced);
    assert.deepEqual(
      parseForcedVariants("myapp://playlist/37i9?detour_experiments_force=pr75_main%3AB"),
      forced,
    );
  });

  test("ignores a value that is not one capital letter", () => {
    assert.deepEqual(parseForcedVariants("myapp://home?detour_experiments_force=promo:b"), {});
    assert.deepEqual(parseForcedVariants("myapp://home?detour_experiments_force=promo:AB"), {});
    assert.deepEqual(parseForcedVariants("myapp://home?detour_experiments_force=promo"), {});
  });

  test("a link with a malformed escape does not throw", () => {
    assert.deepEqual(parseForcedVariants("myapp://home?foo=%E0%A4%A&bar=1"), {});
    assert.deepEqual(parseForcedVariants("myapp://home?%E0%A4%A=1"), {});
    assert.deepEqual(
      parseForcedVariants(
        "myapp://home?detour_experiments_force=%E0%A4%A&detour_experiments_force=promo:B",
      ),
      { promo: "B" },
    );
  });
});
