import React from 'react';

export interface ProgressBarProps {
  value: number;
  min?: number;
  max?: number;
  label?: string;
  labelledBy?: string;
  valueText?: string;
  className?: string;
  barClassName?: string;
  children?: React.ReactNode;
}

export function ProgressBar({
  value,
  min = 0,
  max = 100,
  label,
  labelledBy,
  valueText,
  className = 'h-1.5 rounded-full bg-stratum-well overflow-hidden',
  barClassName = 'h-full bg-signal-cyan',
  children,
}: ProgressBarProps) {
  const safeValue = Number.isFinite(value) ? Math.max(min, Math.min(max, value)) : min;
  const span = max - min;
  const pct = span > 0 ? Math.max(0, Math.min(100, ((safeValue - min) / span) * 100)) : 0;

  return (
    <div
      role="progressbar"
      aria-valuenow={safeValue}
      aria-valuemin={min}
      aria-valuemax={max}
      aria-valuetext={valueText}
      aria-label={label}
      aria-labelledby={labelledBy}
      className={className}
    >
      <div className={barClassName} style={{ width: `${pct}%` }} />
      {children}
    </div>
  );
}
