import {
  BarChart3,
  BookOpen,
  Bot,
  Brain,
  Bug,
  Code2,
  Rocket,
  Search,
  Shield,
  Sparkles,
  Terminal,
  Wrench,
  type LucideIcon,
} from 'lucide-react';
import type { AgentColorId, AgentIconId } from '../api/types';

export const AGENT_ICON_LIST: Array<{ id: AgentIconId; label: string; icon: LucideIcon }> = [
  { id: 'robot', label: 'Robot', icon: Bot },
  { id: 'sparkles', label: 'Sparkles', icon: Sparkles },
  { id: 'rocket', label: 'Rocket', icon: Rocket },
  { id: 'shield', label: 'Shield', icon: Shield },
  { id: 'code', label: 'Code', icon: Code2 },
  { id: 'search', label: 'Search', icon: Search },
  { id: 'terminal', label: 'Terminal', icon: Terminal },
  { id: 'book', label: 'Book', icon: BookOpen },
  { id: 'bug', label: 'Bug', icon: Bug },
  { id: 'wrench', label: 'Wrench', icon: Wrench },
  { id: 'analytics', label: 'Analytics', icon: BarChart3 },
  { id: 'brain', label: 'Brain', icon: Brain },
];

export const AGENT_COLOR_LIST: Array<{
  id: AgentColorId;
  label: string;
  swatch: string;
  bgDim: string;
  text: string;
  border: string;
}> = [
  {
    id: 'cyan',
    label: 'Cyan',
    swatch: 'bg-signal-cyan',
    bgDim: 'bg-signal-cyan-dim',
    text: 'text-signal-cyan',
    border: 'border-signal-cyan/50',
  },
  {
    id: 'violet',
    label: 'Violet',
    swatch: 'bg-signal-violet',
    bgDim: 'bg-signal-violet-dim',
    text: 'text-signal-violet',
    border: 'border-signal-violet/50',
  },
  {
    id: 'emerald',
    label: 'Emerald',
    swatch: 'bg-signal-emerald',
    bgDim: 'bg-signal-emerald-dim',
    text: 'text-signal-emerald',
    border: 'border-signal-emerald/50',
  },
  {
    id: 'amber',
    label: 'Amber',
    swatch: 'bg-signal-amber',
    bgDim: 'bg-signal-amber-dim',
    text: 'text-signal-amber',
    border: 'border-signal-amber/50',
  },
  {
    id: 'crimson',
    label: 'Crimson',
    swatch: 'bg-signal-crimson',
    bgDim: 'bg-signal-crimson-dim',
    text: 'text-signal-crimson',
    border: 'border-signal-crimson/50',
  },
];

export function getAgentIcon(id?: string): LucideIcon {
  return AGENT_ICON_LIST.find((x) => x.id === id)?.icon || Bot;
}

export function getAgentColor(id?: string) {
  return AGENT_COLOR_LIST.find((x) => x.id === id) || AGENT_COLOR_LIST[0];
}
