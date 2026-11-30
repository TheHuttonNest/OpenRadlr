import { Emitter } from "../util/emitter.js";

/** The Peloton's built-in power and cadence source, with manual resistance. */
export class PelotonTrainer extends Emitter {
  label = "Peloton";
  id = "local-peloton";
  canControlResistance = false;
  connected = false;
  #plugin;
  #listener;
  #timer;
  #closed = false;

  constructor(plugin) {
    super();
    this.#plugin = plugin;
  }

  static async connect(plugin = localPlugin()) {
    if (!plugin) return null;
    const trainer = new PelotonTrainer(plugin);
    try {
      await new Promise((resolve, reject) => {
        trainer.#timer = setTimeout(() => reject(new Error("Peloton sensor data timed out")), 5000);
        trainer.#listen(resolve).catch(reject);
      });
      return trainer;
    } catch {
      trainer.disconnect();
      return null;
    }
  }

  async #listen(resolve) {
    this.#listener = await this.#plugin.addListener("reading", (reading) => {
      if (this.#closed) return;
      const wasConnected = this.connected;
      this.connected = true;
      clearTimeout(this.#timer);
      this.#timer = setTimeout(() => {
        this.connected = false;
        this.emit("disconnected");
      }, 5000);
      resolve();
      if (!wasConnected) this.emit("reconnected");
      this.emit("data", reading);
    });
    if (this.#closed) await this.#listener.remove();
    else await this.#plugin.start();
  }

  disconnect() {
    if (this.#closed) return;
    this.#closed = true;
    clearTimeout(this.#timer);
    this.connected = false;
    this.#listener?.remove().catch(() => {});
    this.#plugin.stop().catch(() => {});
  }
}

function localPlugin() {
  const capacitor = globalThis.Capacitor;
  return capacitor?.isPluginAvailable?.("PelotonSensors") ? capacitor.Plugins.PelotonSensors : null;
}
