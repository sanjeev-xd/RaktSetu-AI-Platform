export function isMockMode(productionBuild: boolean, configuredValue: string | undefined): boolean {
  return !productionBuild && configuredValue !== 'false';
}