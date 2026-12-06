import test from 'node:test';
import assert from 'node:assert/strict';
import axios, { AxiosHeaders, AxiosError } from 'axios';
import { createAiAdminService } from '../src/services/aiAdminService.ts';

type SeenRequest = {
  method?: string;
  url?: string;
  params?: unknown;
  data?: unknown;
};

function createRecordingClient(responseData: unknown = { ok: true }) {
  const seen: SeenRequest[] = [];
  const client = axios.create({ adapter: async (config) => {
    seen.push({
      method: config.method,
      url: config.url,
      params: config.params,
      data: config.data ? JSON.parse(String(config.data)) : undefined,
    });
    return {
      data: responseData,
      status: 200,
      statusText: 'OK',
      headers: new AxiosHeaders(),
      config,
    };
  } });
  return { client, seen };
}

const modelId = '7d31a046-b2cc-4a9e-915a-1f00bb8d9060';
const runId = '9285be98-7842-4b44-9b7f-1499f1a1d176';

test('model service uses all backend methods, routes, payloads, and page filters', async () => {
  const { client, seen } = createRecordingClient({ content: [], page: 2, size: 10, totalElements: 0, totalPages: 0 });
  const service = createAiAdminService(client);

  await service.listModels({ type: 'BLOOD_DEMAND_FORECAST', status: 'REGISTERED', page: 2, size: 10 });
  await service.registerModel({ modelName: 'Demand model', modelType: 'BLOOD_DEMAND_FORECAST', modelVersion: '1.0', framework: 'Test', description: 'Forecast', artifactLocation: 'registry/path' });
  await service.getModel(modelId);
  await service.updateModel(modelId, { modelName: 'Demand model v2', framework: 'Test', description: null, artifactLocation: null });
  await service.activateModel(modelId);
  await service.deactivateModel(modelId);

  assert.deepEqual(seen.map(({ method, url }) => [method, url]), [
    ['get', '/admin/ai/models'],
    ['post', '/admin/ai/models'],
    ['get', `/admin/ai/models/${modelId}`],
    ['put', `/admin/ai/models/${modelId}`],
    ['put', `/admin/ai/models/${modelId}/activate`],
    ['put', `/admin/ai/models/${modelId}/deactivate`],
  ]);
  assert.deepEqual(seen[0].params, { type: 'BLOOD_DEMAND_FORECAST', status: 'REGISTERED', page: 2, size: 10 });
  assert.deepEqual(seen[1].data, { modelName: 'Demand model', modelType: 'BLOOD_DEMAND_FORECAST', modelVersion: '1.0', framework: 'Test', description: 'Forecast', artifactLocation: 'registry/path' });
  assert.deepEqual(seen[3].data, { modelName: 'Demand model v2', framework: 'Test', description: null, artifactLocation: null });
  assert.equal(seen[4].data, undefined);
  assert.equal(seen[5].data, undefined);
});

test('metrics service uses the model-scoped endpoint and supports paging', async () => {
  const { client, seen } = createRecordingClient({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  const service = createAiAdminService(client);

  await service.createMetric(modelId, {
    modelVersion: '1.0', accuracy: 0.95, precisionScore: 0.92, recall: 0.9,
    f1Score: 0.91, meanAbsoluteError: 1.25, rootMeanSquaredError: 2.5,
    evaluationDatasetSize: 120, evaluationTimestamp: '2026-11-15T10:30:00Z',
  });
  await service.listMetrics(modelId, { page: 1, size: 10 });

  assert.deepEqual(seen.map(({ method, url }) => [method, url]), [
    ['post', `/admin/ai/models/${modelId}/metrics`],
    ['get', `/admin/ai/models/${modelId}/metrics`],
  ]);
  assert.deepEqual(seen[0].data, {
    modelVersion: '1.0', accuracy: 0.95, precisionScore: 0.92, recall: 0.9,
    f1Score: 0.91, meanAbsoluteError: 1.25, rootMeanSquaredError: 2.5,
    evaluationDatasetSize: 120, evaluationTimestamp: '2026-11-15T10:30:00Z',
  });
  assert.deepEqual(seen[1].params, { page: 1, size: 10 });
});

test('prediction list passes the backend type, model, date-range and pagination filters', async () => {
  const { client, seen } = createRecordingClient({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  await createAiAdminService(client).listPredictions({
    type: 'DONOR_RESPONSE', modelId, from: '2026-11-01T00:00:00Z',
    to: '2026-11-15T00:00:00Z', page: 0, size: 25,
  });

  assert.deepEqual(seen, [{
    method: 'get', url: '/admin/ai/predictions',
    params: { type: 'DONOR_RESPONSE', modelId, from: '2026-11-01T00:00:00Z', to: '2026-11-15T00:00:00Z', page: 0, size: 25 },
    data: undefined,
  }]);
});

test('prediction creation sends only backend-approved fields and never inputReference', async () => {
  const { client, seen } = createRecordingClient();
  const service = createAiAdminService(client);

  await service.recordPrediction({
    modelId, modelVersion: '1.0', predictionType: 'DONOR_RESPONSE',
    predictionResult: { outcome: 'ACCEPTED', acceptanceProbability: 0.8 },
    confidence: 0.8, predictionTimestamp: '2026-11-15T10:30:00Z',
  });

  assert.equal(seen[0].method, 'post');
  assert.equal(seen[0].url, '/admin/ai/predictions');
  assert.deepEqual(seen[0].data, {
    modelId, modelVersion: '1.0', predictionType: 'DONOR_RESPONSE',
    predictionResult: { outcome: 'ACCEPTED', acceptanceProbability: 0.8 },
    confidence: 0.8, predictionTimestamp: '2026-11-15T10:30:00Z',
  });
  assert.equal('inputReference' in (seen[0].data as Record<string, unknown>), false);
});

test('prediction creation rejects unsupported result fields and strips extra top-level fields', async () => {
  const { client, seen } = createRecordingClient();
  const service = createAiAdminService(client);
  const request = {
    modelId, modelVersion: '1.0', predictionType: 'BLOOD_DEMAND_FORECAST',
    predictionResult: { forecastUnits: 14, horizonDays: 7 },
    inputReference: 'client-must-not-supply-this',
  } as never;

  await service.recordPrediction(request);
  assert.deepEqual(seen[0].data, {
    modelId, modelVersion: '1.0', predictionType: 'BLOOD_DEMAND_FORECAST',
    predictionResult: { forecastUnits: 14, horizonDays: 7 },
  });

  await assert.rejects(() => service.recordPrediction({
    modelId, modelVersion: '1.0', predictionType: 'DONOR_RESPONSE',
    predictionResult: { outcome: 'ACCEPTED', acceptanceProbability: 0.8, donorEmail: 'private@example.test' },
  } as never), /unsupported prediction result fields/);
});

test('training-run service uses exact create, list, retrieve, and patch contracts', async () => {
  const { client, seen } = createRecordingClient({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  const service = createAiAdminService(client);

  await service.createTrainingRun({ modelId, modelVersion: '1.0' });
  await service.listTrainingRuns({ status: 'TRAINING', modelId, page: 0, size: 20 });
  await service.getTrainingRun(runId);
  await service.completeTrainingRun(runId, {
    status: 'SUCCEEDED', datasetSize: 120,
    evaluationSummary: { accuracy: 0.95, precision: 0.92, recall: 0.9, f1Score: 0.91, mae: 1.2, rmse: 2.1 },
  });

  assert.deepEqual(seen.map(({ method, url }) => [method, url]), [
    ['post', '/admin/ai/training-runs'],
    ['get', '/admin/ai/training-runs'],
    ['get', `/admin/ai/training-runs/${runId}`],
    ['patch', `/admin/ai/training-runs/${runId}`],
  ]);
  assert.deepEqual(seen[0].data, { modelId, modelVersion: '1.0' });
  assert.deepEqual(seen[1].params, { status: 'TRAINING', modelId, page: 0, size: 20 });
  assert.deepEqual(seen[3].data, {
    status: 'SUCCEEDED', datasetSize: 120,
    evaluationSummary: { accuracy: 0.95, precision: 0.92, recall: 0.9, f1Score: 0.91, mae: 1.2, rmse: 2.1 },
  });
});

test('AI service preserves Axios errors for existing application error handling', async () => {
  const failure = new AxiosError('Forbidden', 'ERR_BAD_REQUEST', undefined, undefined, {
    data: { detail: 'Administrator role required' },
    status: 403,
    statusText: 'Forbidden',
    headers: new AxiosHeaders(),
    config: { headers: new AxiosHeaders() },
  });
  const client = axios.create({ adapter: async () => { throw failure; } });

  await assert.rejects(() => createAiAdminService(client).listModels(), error => error === failure);
});
