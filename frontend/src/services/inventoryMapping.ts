export type BackendBloodGroup = 'O_NEGATIVE' | 'O_POSITIVE' | 'A_NEGATIVE' | 'A_POSITIVE' | 'B_NEGATIVE' | 'B_POSITIVE' | 'AB_NEGATIVE' | 'AB_POSITIVE';
export type BackendComponent = 'RBC' | 'PLASMA' | 'PLATELETS';
const groups: Record<string, BackendBloodGroup> = { 'O-':'O_NEGATIVE','O+':'O_POSITIVE','A-':'A_NEGATIVE','A+':'A_POSITIVE','B-':'B_NEGATIVE','B+':'B_POSITIVE','AB-':'AB_NEGATIVE','AB+':'AB_POSITIVE' };
const groupLabels = Object.fromEntries(Object.entries(groups).map(([label, value]) => [value, label])) as Record<BackendBloodGroup, string>;
const components: Record<string, BackendComponent> = { RBC:'RBC', Plasma:'PLASMA', PLASMA:'PLASMA', Platelets:'PLATELETS', PLATELETS:'PLATELETS' };
const componentLabels: Record<BackendComponent, string> = { RBC:'RBC', PLASMA:'Plasma', PLATELETS:'Platelets' };
const toGroup = (value: string) => { const mapped = groups[value]; if (!mapped) throw new Error(`Unsupported blood group: ${value}`); return mapped; };
const toComponent = (value: string) => { const mapped = components[value]; if (!mapped) throw new Error(`Unsupported blood component: ${value}`); return mapped; };

export interface InventoryItem {
  id: string;
  bloodGroup: string;
  component: string;
  availableUnits: number;
  expiryDate: string;
  createdAt: string;
  updatedAt: string;
}

export interface BloodBankMatch {
  bloodBankProfileId: string;
  name: string;
  city: string;
  bloodGroup: string;
  component: string;
  availableUnits: number;
  requestedUnits: number;
  canFulfill: boolean;
  nearestExpiryDate: string;
  distanceKm: number;
}

export type BackendInventory = Omit<InventoryItem, 'bloodGroup' | 'component'> & {
  bloodGroup: BackendBloodGroup;
  component: BackendComponent;
};
export type BackendAdminInventory = {
  id: string;
  bloodBankName: string;
  city: string;
  bloodGroup: BackendBloodGroup;
  component: BackendComponent;
  availableUnits: number;
  expiryDate: string;
  createdAt: string;
  updatedAt: string;
};
export type AdminInventoryItem = Omit<BackendAdminInventory, 'bloodGroup' | 'component'> & {
  bloodGroup: string;
  component: string;
};
export type BackendMatch = Omit<BloodBankMatch, 'bloodGroup' | 'component'> & {
  bloodGroup: BackendBloodGroup;
  component: BackendComponent;
};

export const mapInventory = (item: BackendInventory): InventoryItem => ({
  ...item,
  bloodGroup: groupLabels[item.bloodGroup],
  component: componentLabels[item.component],
});
export const mapAdminInventory = (item: BackendAdminInventory): AdminInventoryItem => ({
  ...item,
  bloodGroup: groupLabels[item.bloodGroup],
  component: componentLabels[item.component],
});
export const mapMatch = (item: BackendMatch): BloodBankMatch => ({
  ...item,
  bloodGroup: groupLabels[item.bloodGroup],
  component: componentLabels[item.component],
});
export const toInventoryPayload = (item: Pick<InventoryItem, 'bloodGroup' | 'component' | 'availableUnits' | 'expiryDate'>) => ({
  bloodGroup: toGroup(item.bloodGroup),
  component: toComponent(item.component),
  availableUnits: item.availableUnits,
  expiryDate: item.expiryDate,
});
export const toAvailabilityParams = (query: { group: string; component: string; units: number; city: string }) => ({
  group: toGroup(query.group),
  component: toComponent(query.component),
  units: query.units,
  city: query.city,
});
