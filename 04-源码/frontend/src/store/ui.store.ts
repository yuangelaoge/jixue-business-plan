import { create } from 'zustand';

interface UiState {
  globalLoading: boolean;
  setGlobalLoading: (b: boolean) => void;
}

export const useUiStore = create<UiState>((set) => ({
  globalLoading: false,
  setGlobalLoading: (b) => set({ globalLoading: b }),
}));
