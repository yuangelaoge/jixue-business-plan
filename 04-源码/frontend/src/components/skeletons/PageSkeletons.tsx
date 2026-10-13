import type { ReactNode } from 'react';
import { Skeleton, Space } from 'antd';
import { useLocation } from 'react-router-dom';
import './page-skeletons.css';

const repeat = (count: number) => Array.from({ length: count }, (_, index) => index);

function Surface({
  children,
  className = '',
  minHeight,
}: {
  children: ReactNode;
  className?: string;
  minHeight?: number;
}) {
  return (
    <div className={`jx-card jx-page-skeleton__surface ${className}`.trim()} style={minHeight ? { minHeight } : undefined}>
      {children}
    </div>
  );
}

function LineGroup({
  widths,
  size = 'default',
}: {
  widths: Array<number | string>;
  size?: 'small' | 'default' | 'large';
}) {
  return (
    <Space direction="vertical" size={12} style={{ width: '100%' }}>
      {widths.map((width, index) => (
        <Skeleton.Input
          key={`${String(width)}-${index}`}
          active
          block
          size={size}
          style={{ width, maxWidth: '100%' }}
        />
      ))}
    </Space>
  );
}

function ActionRow({ count = 2 }: { count?: number }) {
  return (
    <div className="jx-page-skeleton__actions">
      {repeat(count).map((index) => (
        <Skeleton.Button key={index} active style={{ width: 108 }} />
      ))}
    </div>
  );
}

function SectionHeader({
  titleWidth = 220,
  subtitleWidths = ['42%', '28%'],
  actions = 2,
}: {
  titleWidth?: number | string;
  subtitleWidths?: Array<number | string>;
  actions?: number;
}) {
  return (
    <div className="jx-page-skeleton__header">
      <div className="jx-page-skeleton__copy">
        <Skeleton.Input active size="large" style={{ width: titleWidth, maxWidth: '100%' }} />
        <LineGroup widths={subtitleWidths} size="small" />
      </div>
      <ActionRow count={actions} />
    </div>
  );
}

function MetricGrid({ count = 4 }: { count?: number }) {
  return (
    <div className="jx-page-skeleton__metric-grid">
      {repeat(count).map((index) => (
        <Surface key={index}>
          <Skeleton.Avatar active size="small" shape="circle" />
          <div style={{ height: 14 }} />
          <Skeleton.Input active size="small" style={{ width: '38%' }} />
          <div style={{ height: 12 }} />
          <Skeleton.Input active size="large" style={{ width: '56%' }} />
        </Surface>
      ))}
    </div>
  );
}

function TableShell({
  filterCount = 3,
  rowCount = 6,
}: {
  filterCount?: number;
  rowCount?: number;
}) {
  return (
    <>
      <div className="jx-page-skeleton__filters">
        {repeat(filterCount).map((index) => (
          <Skeleton.Input key={index} active style={{ width: 220, maxWidth: '100%' }} />
        ))}
      </div>
      <Surface minHeight={360}>
        <LineGroup widths={['24%', '100%', '92%', '96%', '88%', '90%', '86%'].slice(0, rowCount + 1)} />
      </Surface>
    </>
  );
}

function CardGrid({ count = 6 }: { count?: number }) {
  return (
    <div className="jx-page-skeleton__card-grid">
      {repeat(count).map((index) => (
        <Surface key={index} minHeight={184}>
          <Skeleton.Input active size="small" style={{ width: '36%' }} />
          <div style={{ height: 14 }} />
          <Skeleton.Input active size="large" style={{ width: '68%' }} />
          <div style={{ height: 14 }} />
          <LineGroup widths={['82%', '58%', '74%']} size="small" />
        </Surface>
      ))}
    </div>
  );
}

export function AuthPageSkeleton() {
  return (
    <div className="jx-auth-skeleton">
      <div className="jx-auth-skeleton__shell">
        <div className="jx-auth-skeleton__panel jx-auth-skeleton__panel--brand">
          <Skeleton.Input active size="small" style={{ width: 96 }} />
          <div style={{ height: 24 }} />
          <Skeleton.Avatar active size={56} shape="square" style={{ borderRadius: 18 }} />
          <div style={{ height: 20 }} />
          <LineGroup widths={['58%', '82%', '66%']} size="large" />
          <div style={{ height: 24 }} />
          {repeat(3).map((index) => (
            <div key={index} className="jx-auth-skeleton__feature">
              <Skeleton.Avatar active size={40} shape="circle" />
              <LineGroup widths={['62%', '94%']} size="small" />
            </div>
          ))}
        </div>
        <div className="jx-auth-skeleton__panel">
          <LineGroup widths={['42%', '72%']} size="large" />
          <div style={{ height: 18 }} />
          <Skeleton.Input active style={{ width: '100%' }} />
          <div style={{ height: 12 }} />
          <Skeleton.Input active style={{ width: '100%' }} />
          <div style={{ height: 12 }} />
          <Skeleton.Button active block style={{ width: '100%', height: 42 }} />
        </div>
      </div>
    </div>
  );
}

export function StudentHomeSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <Surface className="jx-page-skeleton__hero" minHeight={208}>
        <div className="jx-page-skeleton__hero-copy">
          <LineGroup widths={['52%', '72%', '48%']} size="large" />
        </div>
        <div className="jx-page-skeleton__hero-side">
          <Skeleton.Button active style={{ width: 116 }} />
          <Skeleton.Input active size="large" style={{ width: 144 }} />
        </div>
      </Surface>
      <MetricGrid />
      <Surface>
        <SectionHeader titleWidth={168} subtitleWidths={['28%']} actions={1} />
        <div style={{ height: 8 }} />
        <div className="jx-page-skeleton__filters">
          <Skeleton.Button active style={{ width: 360, maxWidth: '100%' }} />
          <Skeleton.Button active style={{ width: 220 }} />
        </div>
        <div style={{ height: 8 }} />
        <CardGrid count={3} />
      </Surface>
    </div>
  );
}

export function WorkspaceDashboardSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <SectionHeader />
      <MetricGrid />
      <div className="jx-page-skeleton__split">
        <Surface minHeight={320}>
          <Skeleton.Input active size="large" style={{ width: '28%', maxWidth: '100%' }} />
          <div style={{ height: 18 }} />
          <LineGroup widths={['100%', '92%', '96%', '90%', '88%', '84%']} />
        </Surface>
        <Surface minHeight={320}>
          <Skeleton.Input active size="large" style={{ width: '32%', maxWidth: '100%' }} />
          <div style={{ height: 18 }} />
          <LineGroup widths={['88%', '94%', '90%']} />
          <div style={{ height: 24 }} />
          <LineGroup widths={['96%', '90%']} />
        </Surface>
      </div>
    </div>
  );
}

export function CardsPageSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <SectionHeader />
      <div className="jx-page-skeleton__filters">
        <Skeleton.Input active style={{ width: 320, maxWidth: '100%' }} />
      </div>
      <CardGrid />
    </div>
  );
}

export function TablePageSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <SectionHeader titleWidth={180} subtitleWidths={['52%']} actions={0} />
      <TableShell />
    </div>
  );
}

export function DetailPageSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <Skeleton.Button active style={{ width: 120 }} />
      <Surface>
        <LineGroup widths={['24%', '64%', '46%']} size="large" />
      </Surface>
      <div className="jx-page-skeleton__split">
        <Surface minHeight={260}>
          <LineGroup widths={['28%', '100%', '92%', '86%', '72%']} />
        </Surface>
        <Surface minHeight={260}>
          <LineGroup widths={['34%', '88%', '94%', '90%']} />
        </Surface>
      </div>
    </div>
  );
}

export function FormPageSkeleton() {
  return (
    <div className="jx-page-skeleton jx-page-skeleton--narrow">
      <SectionHeader titleWidth={160} subtitleWidths={['38%']} actions={0} />
      <Surface>
        <LineGroup widths={['24%', '100%', '24%', '100%', '24%', '100%', '40%', '100%']} />
      </Surface>
      <Surface>
        <LineGroup widths={['24%', '100%', '24%', '100%', '24%', '100%']} />
      </Surface>
    </div>
  );
}

export function SubmitPageSkeleton() {
  return (
    <div className="jx-page-skeleton jx-page-skeleton--narrow">
      <SectionHeader titleWidth={180} subtitleWidths={['44%']} actions={0} />
      <Surface>
        <LineGroup widths={['100%', '82%']} />
      </Surface>
      <Surface minHeight={420}>
        <LineGroup widths={['26%', '100%', '22%', '100%', '100%', '28%', '100%']} />
        <div style={{ height: 20 }} />
        <ActionRow count={2} />
      </Surface>
    </div>
  );
}

export function ValidationPageSkeleton() {
  return (
    <div className="jx-page-skeleton jx-page-skeleton--narrow">
      <SectionHeader titleWidth={200} subtitleWidths={['56%']} actions={1} />
      <Surface>
        <LineGroup widths={['100%', '72%']} />
      </Surface>
      {repeat(2).map((index) => (
        <Surface key={index}>
          <LineGroup widths={['22%', '100%', '92%', '24%', '88%', '24%', '100%']} />
          <div style={{ height: 16 }} />
          <ActionRow count={2} />
        </Surface>
      ))}
    </div>
  );
}

export function WritingPageSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <div className="jx-page-skeleton__writing-top">
        <Skeleton.Button active style={{ width: 116 }} />
        <div className="jx-page-skeleton__writing-top-copy">
          <LineGroup widths={['38%', '56%']} />
        </div>
        <ActionRow count={3} />
      </div>
      <div className="jx-page-skeleton__writing-grid">
        <Surface minHeight={520}>
          <LineGroup widths={['42%', '84%', '76%', '68%', '88%', '60%']} />
        </Surface>
        <Surface minHeight={520}>
          <LineGroup widths={['26%', '100%', '100%', '100%', '96%', '92%']} />
        </Surface>
        <Surface minHeight={520}>
          <LineGroup widths={['34%', '100%', '96%', '90%']} />
        </Surface>
      </div>
    </div>
  );
}

export function SubmissionReviewSkeleton() {
  return (
    <div className="jx-page-skeleton">
      <div className="jx-page-skeleton__writing-top">
        <Skeleton.Button active style={{ width: 116 }} />
        <div className="jx-page-skeleton__writing-top-copy">
          <LineGroup widths={['34%', '52%']} />
        </div>
      </div>
      <Surface>
        <div className="jx-page-skeleton__review-banner">
          <Skeleton.Input active size="large" style={{ width: 86 }} />
          <LineGroup widths={['34%', '22%']} />
        </div>
      </Surface>
      <Surface>
        <div className="jx-page-skeleton__tab-row">
          {repeat(6).map((index) => (
            <Skeleton.Button key={index} active style={{ width: 92 }} />
          ))}
        </div>
      </Surface>
      <div className="jx-page-skeleton__review-grid">
        <Surface minHeight={560}>
          <LineGroup widths={['18%', '100%', '92%', '98%', '86%', '90%']} />
        </Surface>
        <div className="jx-page-skeleton__review-side">
          <Surface minHeight={180}>
            <LineGroup widths={['28%', '100%', '100%', '100%']} />
          </Surface>
          <Surface minHeight={320}>
            <LineGroup widths={['38%', '100%', '92%', '88%', '100%']} />
          </Surface>
        </div>
      </div>
    </div>
  );
}

export function RouteFallbackSkeleton() {
  const { pathname } = useLocation();

  if (pathname === '/login') {
    return <AuthPageSkeleton />;
  }

  if (pathname.startsWith('/s/writing/')) {
    return <WritingPageSkeleton />;
  }

  if (pathname.startsWith('/t/submission/')) {
    return <SubmissionReviewSkeleton />;
  }

  if (pathname.startsWith('/s/submit/')) {
    return <SubmitPageSkeleton />;
  }

  if (pathname.startsWith('/s/validation/')) {
    return <ValidationPageSkeleton />;
  }

  if (pathname.startsWith('/t/task/new') || pathname.endsWith('/edit')) {
    return <FormPageSkeleton />;
  }

  if (pathname.startsWith('/t/review-inbox') || pathname.startsWith('/t/risks') || pathname.startsWith('/t/task/')) {
    return <TablePageSkeleton />;
  }

  if (pathname.startsWith('/t/courses/') || pathname.startsWith('/s/task/')) {
    return <DetailPageSkeleton />;
  }

  if (pathname.startsWith('/t/courses') || pathname.startsWith('/s/courses')) {
    return <CardsPageSkeleton />;
  }

  if (pathname.startsWith('/a/users') || pathname.startsWith('/a/courses')) {
    return <TablePageSkeleton />;
  }

  if (pathname.startsWith('/a')) {
    return <WorkspaceDashboardSkeleton />;
  }

  if (pathname.startsWith('/t')) {
    return <WorkspaceDashboardSkeleton />;
  }

  return <StudentHomeSkeleton />;
}
