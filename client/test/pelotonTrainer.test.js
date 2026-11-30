import assert from "node:assert/strict";
import test from "node:test";
import { PelotonTrainer } from "../public/js/ble/pelotonTrainer.js";

test("local Peloton trainer connects on sensor data and forwards subsequent readings", async () => {
  let receive;
  let removed = false;
  let stopped = false;
  const reading = { power: 123, cadence: 81, resistance: 40 };
  const plugin = {
    async addListener(event, callback) {
      assert.equal(event, "reading");
      receive = callback;
      return { async remove() { removed = true; } };
    },
    async start() { receive(reading); },
    async stop() { stopped = true; },
  };
  const trainer = await PelotonTrainer.connect(plugin);
  assert.equal(trainer.connected, true);
  assert.equal(trainer.canControlResistance, false);
  const readings = [];
  trainer.on("data", (data) => readings.push(data));
  receive(reading);
  trainer.disconnect();
  receive(reading);
  assert.deepEqual(readings, [reading]);
  assert.equal(removed, true);
  assert.equal(stopped, true);
});

test("local Peloton trainer releases listeners if the service is unavailable", async () => {
  let removed = false;
  const trainer = await PelotonTrainer.connect({
    async addListener() { return { async remove() { removed = true; } }; },
    async start() { throw new Error("Unavailable"); },
    async stop() {},
  });
  assert.equal(trainer, null);
  assert.equal(removed, true);
});
