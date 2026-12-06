import type { AxiosInstance } from 'axios';
import { api } from './api.ts';
import type {
  AiAdminPage,
  AiModel,
  AiModelMetric,
  AiPredictionLog,
  AiTrainingRun,
  CompleteAiTrainingRunRequest,
  CreateAiModelMetricRequest,
  CreateAiPredictionRequest,
  CreateAiTrainingRunRequest,
  ListAiModelsQuery,
  ListAiPredictionsQuery,
  ListAiTrainingRunsQuery,
  RegisterAiModelRequest,
  UpdateAiModelRequest,
  AiMetricListQuery,
  UUID,
} from './aiAdminTypes.ts';

function idPath(id: UUID): string {
  return encodeURIComponent(id);
}

function predictionPayload(request: CreateAiPredictionRequest): CreateAiPredictionRequest {
  const common = {
    modelId: request.modelId,
    modelVersion: request.modelVersion,
    ...(request.confidence !== undefined ? { confidence: request.confidence } : {}),
    ...(request.predictionTimestamp !== undefined ? { predictionTimestamp: request.predictionTimestamp } : {}),
  };

  if (request.predictionType === 'DONOR_RESPONSE') {
    if (Object.keys(request.predictionResult).sort().join(',') !== 'acceptanceProbability,outcome') {
      throw new TypeError('The prediction result contains missing or unsupported prediction result fields.');
    }
    return {
      ...common,
      predictionType: 'DONOR_RESPONSE',
      predictionResult: {
        outcome: request.predictionResult.outcome,
        acceptanceProbability: request.predictionResult.acceptanceProbability,
      },
    };
  }

  if (Object.keys(request.predictionResult).sort().join(',') !== 'forecastUnits,horizonDays') {
    throw new TypeError('The prediction result contains missing or unsupported prediction result fields.');
  }
  return {
    ...common,
    predictionType: 'BLOOD_DEMAND_FORECAST',
    predictionResult: {
      forecastUnits: request.predictionResult.forecastUnits,
      horizonDays: request.predictionResult.horizonDays,
    },
  };
}

export function createAiAdminService(client: AxiosInstance) {
  return {
    listModels: async (query: ListAiModelsQuery = {}): Promise<AiAdminPage<AiModel>> =>
      (await client.get<AiAdminPage<AiModel>>('/admin/ai/models', { params: query })).data,

    registerModel: async (request: RegisterAiModelRequest): Promise<AiModel> =>
      (await client.post<AiModel>('/admin/ai/models', request)).data,

    getModel: async (id: UUID): Promise<AiModel> =>
      (await client.get<AiModel>(`/admin/ai/models/${idPath(id)}`)).data,

    updateModel: async (id: UUID, request: UpdateAiModelRequest): Promise<AiModel> =>
      (await client.put<AiModel>(`/admin/ai/models/${idPath(id)}`, request)).data,

    activateModel: async (id: UUID): Promise<AiModel> =>
      (await client.put<AiModel>(`/admin/ai/models/${idPath(id)}/activate`)).data,

    deactivateModel: async (id: UUID): Promise<AiModel> =>
      (await client.put<AiModel>(`/admin/ai/models/${idPath(id)}/deactivate`)).data,

    createMetric: async (modelId: UUID, request: CreateAiModelMetricRequest): Promise<AiModelMetric> =>
      (await client.post<AiModelMetric>(`/admin/ai/models/${idPath(modelId)}/metrics`, request)).data,

    listMetrics: async (modelId: UUID, query: AiMetricListQuery = {}): Promise<AiAdminPage<AiModelMetric>> =>
      (await client.get<AiAdminPage<AiModelMetric>>(`/admin/ai/models/${idPath(modelId)}/metrics`, { params: query })).data,

    listPredictions: async (query: ListAiPredictionsQuery = {}): Promise<AiAdminPage<AiPredictionLog>> =>
      (await client.get<AiAdminPage<AiPredictionLog>>('/admin/ai/predictions', { params: query })).data,

    recordPrediction: async (request: CreateAiPredictionRequest): Promise<AiPredictionLog> =>
      (await client.post<AiPredictionLog>('/admin/ai/predictions', predictionPayload(request))).data,

    listTrainingRuns: async (query: ListAiTrainingRunsQuery = {}): Promise<AiAdminPage<AiTrainingRun>> =>
      (await client.get<AiAdminPage<AiTrainingRun>>('/admin/ai/training-runs', { params: query })).data,

    createTrainingRun: async (request: CreateAiTrainingRunRequest): Promise<AiTrainingRun> =>
      (await client.post<AiTrainingRun>('/admin/ai/training-runs', request)).data,

    getTrainingRun: async (id: UUID): Promise<AiTrainingRun> =>
      (await client.get<AiTrainingRun>(`/admin/ai/training-runs/${idPath(id)}`)).data,

    completeTrainingRun: async (id: UUID, request: CompleteAiTrainingRunRequest): Promise<AiTrainingRun> =>
      (await client.patch<AiTrainingRun>(`/admin/ai/training-runs/${idPath(id)}`, request)).data,
  };
}

/** Uses the shared Axios client, including its existing bearer-token interceptors. */
export const aiAdminService = createAiAdminService(api);
