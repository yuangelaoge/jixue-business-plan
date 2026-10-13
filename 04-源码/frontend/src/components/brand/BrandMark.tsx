import './brand.css';

export function BrandMark({ compact = false, inverse = false }: { compact?: boolean; inverse?: boolean }) {
  return (
    <span className={`jx-brand${inverse ? ' jx-brand--inverse' : ''}`}>
      <svg className="jx-brand__mark" width="36" height="36" viewBox="0 0 36 36" fill="none" aria-hidden="true">
        <path d="M8 8H26V18C26 25 21 29 14 29H8" stroke="currentColor" strokeWidth="3" />
        <path d="M8 15H19V18C19 21 17 23 14 23H8M8 3V8M26 29V33" stroke="currentColor" strokeWidth="2" />
        <circle cx="8" cy="29" r="3" fill="currentColor" />
      </svg>
      {!compact && <span className="jx-brand__wordmark">迹学<span>JIXUE</span></span>}
      {compact && <span className="jx-sr-only">迹学</span>}
    </span>
  );
}
