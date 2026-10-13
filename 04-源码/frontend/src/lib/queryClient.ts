import { QueryClient } from '@tanstack/react-query';

export const queryClient = new QueryClient({
  defaultOptions: {
    mutations: {
      onError: (error) => window.dispatchEvent(new CustomEvent('jixue:request-error', { detail: error.message || '操作失败，请重试' })),
    },
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
      staleTime: 30_000,
    },
  },
});
