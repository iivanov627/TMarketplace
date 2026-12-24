import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';

import { env } from '../../config/env';
import { ApiError } from './ApiError';
import { parseErrorBody } from './parseErrorBody';

export interface ApiClientConfig {
  getAccessToken?: () => string | null | undefined;
  refreshAccessToken?: () => Promise<string | null>;
  onUnauthorized?: (error: ApiError) => void;
}

const clientConfig: ApiClientConfig = {};
let inflightRefresh: Promise<string | null> | null = null;

function runSingleFlightRefresh(): Promise<string | null> {
  if (!clientConfig.refreshAccessToken) return Promise.resolve(null);
  inflightRefresh ??= clientConfig.refreshAccessToken().finally(() => {
    inflightRefresh = null;
  });
  return inflightRefresh;
}

export function configureApiClient(patch: Partial<ApiClientConfig>) {
  Object.assign(clientConfig, patch);
}

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** true — не подставлять токен и не редиректить на логин при 401 (для каталога, входа, регистрации) */
    skipAuth?: boolean;
    /** Внутренний флаг однократного повтора после refresh */
    _retry?: boolean;
  }
}

export const apiClient = axios.create({
  baseURL: env.apiUrl,
  timeout: 15_000,
  headers: {
    Accept: 'application/json',
  },
});


apiClient.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  if (!config.skipAuth) {
    const token = clientConfig.getAccessToken?.();
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
  }

  return config;
});

apiClient.interceptors.response.use(undefined, async (error: unknown) => {
  if (!axios.isAxiosError(error)) return Promise.reject(error);

  const original = error.config as InternalAxiosRequestConfig | undefined;
  if (
    error.response?.status !== 401 ||
    !original ||
    original._retry ||
    original.skipAuth ||
    !clientConfig.refreshAccessToken
  ) {
    return Promise.reject(error);
  }

  const sent = String(original.headers?.Authorization ?? '');
  const current = clientConfig.getAccessToken?.();
  if (current && sent !== `Bearer ${current}`) {
    original._retry = true;
    original.headers.Authorization = `Bearer ${current}`;
    return apiClient(original);
  }

  original._retry = true;
  const newToken = await runSingleFlightRefresh();
  if (!newToken) {
    return Promise.reject(error);
  }

  original.headers.Authorization = `Bearer ${newToken}`;
  return apiClient(original);
});


apiClient.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (error instanceof ApiError) return Promise.reject(error);

    if (!axios.isAxiosError(error)) {
      return Promise.reject(
        new ApiError({
          kind: 'network',
          message: 'Неизвестная ошибка при выполнении запроса',
          originalError: error,
        })
      );
    }

    const axiosError = error as AxiosError;

    if (axios.isCancel(axiosError) || axiosError.code === 'ERR_CANCELED') {
      return Promise.reject(
        new ApiError({
          kind: 'aborted',
          message: 'Запрос отменён',
          originalError: axiosError,
        })
      );
    }

    if (axiosError.code === 'ECONNABORTED' || axiosError.message.includes('timeout')) {
      return Promise.reject(
        new ApiError({
          kind: 'timeout',
          message: 'Сервер долго не отвечает. Попробуйте позже',
          originalError: axiosError,
        })
      );
    }

    if (!axiosError.response) {
      return Promise.reject(
        new ApiError({
          kind: 'network',
          message: 'Нет соединения с сервером',
          originalError: axiosError,
        })
      );
    }

    const { status, statusText, data, headers } = axiosError.response;
    const parsed = parseErrorBody(data);

    const apiError = new ApiError({
      kind: 'http',
      status,
      message: parsed.message ?? (statusText || `Ошибка HTTP ${status}`),
      code: parsed.code,
      fieldErrors: parsed.fieldErrors,
      traceId: parsed.traceId ?? (headers?.['x-request-id'] as string | undefined),
      data,
      originalError: axiosError,
    });

    
    if (status === 401 && !axiosError.config?.skipAuth) {
      clientConfig.onUnauthorized?.(apiError);
    }

    return Promise.reject(apiError);
  }
);
