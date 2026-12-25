export type AppThemeId = 'obsidian' | 'gravity-well' | 'antigravity-dark' | 'antigravity-light';

export interface AppThemeOption {
  id: AppThemeId;
  label: string;
  description: string;
  isLight: boolean;
  themeColor: string;
  swatches: [string, string, string];
  mermaid: {
    theme: 'dark' | 'default';
    darkMode: boolean;
    background: string;
    primaryColor: string;
    primaryBorderColor: string;
    primaryTextColor: string;
    lineColor: string;
    secondaryColor: string;
    tertiaryColor: string;
  };
}

export const THEME_STORAGE_KEY = 'gw_theme_v1';

export const APP_THEMES: readonly AppThemeOption[] = [
  {
    id: 'obsidian',
    label: 'Obsidian',
    description: 'True OLED obsidian canvas with tonal surfaces and calm sky-blue accents',
    isLight: false,
    themeColor: '#050608',
    swatches: ['#050608', '#111217', '#8AB4F8'],
    mermaid: {
      theme: 'dark',
      darkMode: true,
      background: '#0B0D12',
      primaryColor: '#1C1E26',
      primaryBorderColor: '#8AB4F8',
      primaryTextColor: '#F3F4F8',
      lineColor: '#A6ADBE',
      secondaryColor: '#111217',
      tertiaryColor: '#050608',
    },
  },
  {
    id: 'gravity-well',
    label: 'Classic Slate',
    description: 'Deep blue-slate dark canvas with electric cyan accents',
    isLight: false,
    themeColor: '#0E1117',
    swatches: ['#0E1117', '#151A23', '#38BDF8'],
    mermaid: {
      theme: 'dark',
      darkMode: true,
      background: '#0B0E14',
      primaryColor: '#1E2533',
      primaryBorderColor: '#38BDF8',
      primaryTextColor: '#EDF2F7',
      lineColor: '#9BA7BA',
      secondaryColor: '#151A23',
      tertiaryColor: '#0E1117',
    },
  },
  {
    id: 'antigravity-dark',
    label: 'Antigravity Dark',
    description: 'Official neutral charcoal dark surfaces with Google Blue accents',
    isLight: false,
    themeColor: '#131314',
    swatches: ['#131314', '#1B1C1E', '#8AB4F8'],
    mermaid: {
      theme: 'dark',
      darkMode: true,
      background: '#0E0F10',
      primaryColor: '#26282B',
      primaryBorderColor: '#8AB4F8',
      primaryTextColor: '#E3E3E3',
      lineColor: '#C4C7C5',
      secondaryColor: '#1B1C1E',
      tertiaryColor: '#131314',
    },
  },
  {
    id: 'antigravity-light',
    label: 'Antigravity Light',
    description: 'Clean gallery-white surfaces with Google Blue accents',
    isLight: true,
    themeColor: '#FFFFFF',
    swatches: ['#FFFFFF', '#F8F9FA', '#0B57D0'],
    mermaid: {
      theme: 'default',
      darkMode: false,
      background: '#F1F3F4',
      primaryColor: '#F0F4F9',
      primaryBorderColor: '#0B57D0',
      primaryTextColor: '#1F1F1F',
      lineColor: '#444746',
      secondaryColor: '#F8F9FA',
      tertiaryColor: '#FFFFFF',
    },
  },
] as const;

type ThemeListener = (theme: AppThemeId) => void;
const listeners = new Set<ThemeListener>();

export function parseAppThemeId(raw: string | null | undefined): AppThemeId {
  const cleaned = (raw ?? '').trim().toLowerCase();
  if (
    cleaned === 'obsidian' ||
    cleaned === 'gravity-well' ||
    cleaned === 'antigravity-dark' ||
    cleaned === 'antigravity-light'
  ) {
    return cleaned;
  }
  return 'obsidian';
}

export function getAppThemeOption(id: AppThemeId): AppThemeOption {
  return APP_THEMES.find((t) => t.id === id) ?? APP_THEMES[0];
}

export function getNextAppTheme(id: AppThemeId): AppThemeId {
  const idx = APP_THEMES.findIndex((t) => t.id === id);
  return APP_THEMES[(idx + 1) % APP_THEMES.length].id;
}

export function loadStoredTheme(): AppThemeId {
  try {
    return parseAppThemeId(localStorage.getItem(THEME_STORAGE_KEY));
  } catch {
    return 'obsidian';
  }
}

export function getCurrentDocumentTheme(): AppThemeId {
  if (typeof document !== 'undefined') {
    const attr = document.documentElement.dataset.theme;
    if (attr) return parseAppThemeId(attr);
  }
  return loadStoredTheme();
}

export function applyTheme(theme: AppThemeId, persist = true): AppThemeId {
  const normalized = parseAppThemeId(theme);
  const opt = getAppThemeOption(normalized);

  if (persist) {
    try {
      localStorage.setItem(THEME_STORAGE_KEY, normalized);
    } catch {
      // ignore storage quota/privacy denial
    }
  }

  if (typeof document !== 'undefined') {
    const root = document.documentElement;
    if (normalized === 'obsidian') {
      delete root.dataset.theme;
    } else {
      root.dataset.theme = normalized;
    }
    root.classList.toggle('dark', !opt.isLight);

    const themeColorMeta = document.querySelector('meta[name="theme-color"]');
    if (themeColorMeta) {
      themeColorMeta.setAttribute('content', opt.themeColor);
    }
    const colorSchemeMeta = document.querySelector('meta[name="color-scheme"]');
    if (colorSchemeMeta) {
      colorSchemeMeta.setAttribute('content', opt.isLight ? 'light' : 'dark');
    }
  }

  listeners.forEach((fn) => fn(normalized));
  return normalized;
}

export function subscribeThemeChange(listener: ThemeListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

if (typeof window !== 'undefined') {
  window.addEventListener('storage', (event) => {
    if (event.key === THEME_STORAGE_KEY) {
      applyTheme(parseAppThemeId(event.newValue), false);
    }
  });
}
