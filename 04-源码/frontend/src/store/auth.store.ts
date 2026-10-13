import { create } from 'zustand';
import { createJSONStorage, persist, type StateStorage } from 'zustand/middleware';
import type { User } from '@/types/domain';
import { queryClient } from '@/lib/queryClient';

const AUTH_STORAGE_KEY = 'jixue-auth';
const REMEMBER_TTL_MS = 7 * 24 * 60 * 60 * 1000;

function isExpired(value: string | null): boolean {
  if (!value) return true;
  const expiresAt = Date.parse(value);
  return Number.isNaN(expiresAt) || expiresAt <= Date.now();
}

const authStateStorage: StateStorage = {
  getItem: (name) => {
    if (typeof window === 'undefined') return null;
    const localValue = window.localStorage.getItem(name);
    if (localValue) {
      try {
        const parsed = JSON.parse(localValue);
        if (!parsed?.state?.remember || isExpired(parsed?.state?.rememberUntil ?? null)) {
          window.localStorage.removeItem(name);
        } else {
          return localValue;
        }
      } catch {
        window.localStorage.removeItem(name);
      }
    }
    return window.sessionStorage.getItem(name);
  },
  setItem: (name, value) => {
    if (typeof window === 'undefined') return;
    let remember = false;
    let rememberUntil: string | null = null;
    try {
      const state = JSON.parse(value)?.state;
      remember = Boolean(state?.remember);
      rememberUntil = state?.rememberUntil ?? null;
    } catch {
      // Invalid persisted payloads should fall back to the non-persistent branch.
    }
    const shouldPersist = remember && !isExpired(rememberUntil);
    const primary = shouldPersist ? window.localStorage : window.sessionStorage;
    const secondary = shouldPersist ? window.sessionStorage : window.localStorage;
    primary.setItem(name, value);
    secondary.removeItem(name);
  },
  removeItem: (name) => {
    if (typeof window === 'undefined') return;
    window.localStorage.removeItem(name);
    window.sessionStorage.removeItem(name);
  },
};

interface AuthState {
  token: string | null;
  refreshToken: string | null;
  user: User | null;
  remember: boolean;
  rememberUntil: string | null;
  setTokens: (t: string, rt: string, remember?: boolean) => void;
  setUser: (u: User | null) => void;
  logout: () => void;
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set, get) => ({
      token: null,
      refreshToken: null,
      user: null,
      remember: false,
      rememberUntil: null,
      setTokens: (t, rt, remember) => {
        const nextRemember = remember ?? get().remember;
        set({
          token: t,
          refreshToken: rt,
          remember: nextRemember,
          rememberUntil: nextRemember ? new Date(Date.now() + REMEMBER_TTL_MS).toISOString() : null,
        });
      },
      setUser: (u) => set({ user: u }),
      logout: () => {
        queryClient.clear();
        set({ token: null, refreshToken: null, user: null, remember: false, rememberUntil: null });
      },
    }),
    {
      name: AUTH_STORAGE_KEY,
      storage: createJSONStorage(() => authStateStorage),
    },
  ),
);
