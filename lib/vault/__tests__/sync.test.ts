import { settleSync } from "../sync";
import type { VaultItem } from "../types";

jest.mock("../crypto", () => ({ encryptItem: jest.fn(), decryptItem: jest.fn() }));

function item(id: string, updatedAt: number): VaultItem {
  return { id, type: "login", name: id, createdAt: 1, updatedAt };
}

const ids = (items?: VaultItem[] | null) => (items ?? []).map((entry) => entry.id).sort();

describe("settleSync", () => {
  it("keeps an edit made while the synced vault is being written", async () => {
    let mutation = 0;
    let current = [item("synced-a", 1)];
    const writes: string[][] = [];

    const settled = await settleSync({
      synced: [item("synced-a", 1)],
      mutationAtStart: 0,
      getMutation: () => mutation,
      getItems: () => current,
      isActive: () => true,
      persist: async (items) => {
        writes.push(ids(items));
        if (writes.length === 1) {
          current = [item("added-b", 2), ...current];
          mutation += 1;
        }
      },
    });

    expect(ids(settled?.items)).toEqual(["added-b", "synced-a"]);
    expect(settled?.mutated).toBe(true);
    expect(writes[writes.length - 1]).toEqual(["added-b", "synced-a"]);
  });

  it("reports a clean vault when nothing changed", async () => {
    const settled = await settleSync({
      synced: [item("remote", 5)],
      mutationAtStart: 3,
      getMutation: () => 3,
      getItems: () => [],
      isActive: () => true,
      persist: async () => {},
    });
    expect(settled).toEqual({ items: [item("remote", 5)], mutated: false, mutation: 3 });
  });

  it("returns nothing when the vault locks before or during the write", async () => {
    const persist = jest.fn(async () => {});
    const base = {
      synced: [item("secret", 1)],
      mutationAtStart: 0,
      getMutation: () => 0,
      getItems: () => [],
    };
    expect(await settleSync({ ...base, isActive: () => false, persist })).toBeNull();
    expect(persist).not.toHaveBeenCalled();

    let active = true;
    const settled = await settleSync({
      ...base,
      isActive: () => active,
      persist: async () => {
        active = false;
      },
    });
    expect(settled).toBeNull();
  });
});
