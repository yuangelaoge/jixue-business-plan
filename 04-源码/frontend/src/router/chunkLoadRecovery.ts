import { lazy, type ComponentType } from 'react';

const RECOVERY_STORAGE_PREFIX = 'jixue:chunk-reload:';
const CHUNK_LOAD_ERROR_PATTERNS = [
  /Failed to fetch dynamically imported module/i,
  /Importing a module script failed/i,
  /error loading dynamically imported module/i,
  /Unable to preload CSS/i,
  /Loading chunk [\w-]+ failed/i,
];

type LazyModule<T extends ComponentType<any>> = Promise<{ default: T }>;

function getErrorMessage(error: unknown) {
  if (error instanceof Error) {
    return error.message;
  }

  return typeof error === 'string' ? error : '';
}

function getRecoveryStorageKey(routeKey: string) {
  return `${RECOVERY_STORAGE_PREFIX}${routeKey}`;
}

export function isChunkLoadError(error: unknown) {
  const message = getErrorMessage(error);
  return CHUNK_LOAD_ERROR_PATTERNS.some((pattern) => pattern.test(message));
}

export function resetChunkRecovery(routeKey: string) {
  if (typeof window === 'undefined') {
    return;
  }

  window.sessionStorage.removeItem(getRecoveryStorageKey(routeKey));
}

export function tryRecoverChunkLoadError(routeKey: string, error: unknown) {
  if (typeof window === 'undefined' || !isChunkLoadError(error)) {
    return false;
  }

  const recoveryKey = getRecoveryStorageKey(routeKey);
  const attempted = window.sessionStorage.getItem(recoveryKey) === '1';

  if (attempted) {
    window.sessionStorage.removeItem(recoveryKey);
    return false;
  }

  window.sessionStorage.setItem(recoveryKey, '1');
  window.location.reload();
  return true;
}

export function lazyWithRecovery<T extends ComponentType<any>>(
  routeKey: string,
  importer: () => LazyModule<T>,
) {
  return lazy(async () => {
    try {
      const module = await importer();
      resetChunkRecovery(routeKey);
      return module;
    } catch (error) {
      if (tryRecoverChunkLoadError(routeKey, error)) {
        return new Promise<never>(() => {});
      }

      throw error;
    }
  });
}
