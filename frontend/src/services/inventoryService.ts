import { api, USE_MOCKS, delay } from './api';
import { mapInventory, mapMatch, toAvailabilityParams, toInventoryPayload, type BackendInventory, type BackendMatch, type InventoryItem, type BloodBankMatch } from './inventoryMapping';
export type { InventoryItem, BloodBankMatch } from './inventoryMapping';

export const inventoryService = {
  listMine: async (): Promise<InventoryItem[]> => {
    if (USE_MOCKS) return delay([]);
    const response = await api.get<BackendInventory[]>('/blood-banks/me/inventory');
    return response.data.map(mapInventory);
  },
  add: async (item: Omit<InventoryItem, 'id' | 'createdAt' | 'updatedAt'>): Promise<InventoryItem> => {
    if (USE_MOCKS) throw new Error('Inventory management is unavailable in demo mode through the real API service.');
    const response = await api.post<BackendInventory>('/blood-banks/me/inventory', toInventoryPayload(item));
    return mapInventory(response.data);
  },
  updateUnits: async (id: string, availableUnits: number): Promise<InventoryItem> => {
    if (USE_MOCKS) throw new Error('Inventory management is unavailable in demo mode through the real API service.');
    const response = await api.patch<BackendInventory>(`/blood-banks/me/inventory/${encodeURIComponent(id)}`, { availableUnits });
    return mapInventory(response.data);
  },
  available: async (query: { group: string; component: string; units: number; city: string }): Promise<BloodBankMatch[]> => {
    if (USE_MOCKS) return delay([]);
    const response = await api.get<BackendMatch[]>('/inventory/available', { params: toAvailabilityParams(query) });
    return response.data.map(mapMatch);
  },
};
