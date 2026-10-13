import { DataLoadError } from '@/components/DataLoadError';
import { useDeferredValue, useMemo, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Progress, Typography } from 'antd';
import {
  AlertOutlined,
  CheckCircleOutlined,
  ClusterOutlined,
  FileDoneOutlined,
  SafetyCertificateOutlined,
  TeamOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import type { EChartsOption } from 'echarts';
import * as echarts from 'echarts/core';
import ReactEChartsCore from 'echarts-for-react/lib/core';
import { BarChart, HeatmapChart, PieChart, ScatterChart } from 'echarts/charts';
import { GridComponent, LegendComponent, TooltipComponent, VisualMapComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import { teacherApi } from '@/api/teacher.api';
import { WorkspaceDashboardSkeleton } from '@/components/skeletons/PageSkeletons';
import type {
  TeacherAnalyticsCourseComparison,
  TeacherAnalyticsTaskCompletion,
  TeacherAnalyticsValueNode,
} from '@/types/teacherAnalytics';
import './analytics.css';

echarts.use([
  BarChart,
  GridComponent,
  HeatmapChart,
  LegendComponent,
  PieChart,
  ScatterChart,
  TooltipComponent,
  VisualMapComponent,
  CanvasRenderer,
]);

const { Title, Text } = Typography;

const CHART_TEXT = '#64748B';
const CHART_TEXT_STRONG = '#0F172A';
const CHART_GRID = 'rgba(148, 163, 184, 0.18)';
const CHART_GRID_STRONG = 'rgba(148, 163, 184, 0.26)';
const CHART_SURFACE = '#FFFFFF';

export default function TeacherAnalyticsPage() {
  const overviewQuery = useQuery({
    queryKey: ['teacher-analytics-overview'],
    queryFn: () => teacherApi.getAnalyticsOverview(),
  });
  const overview = useDeferredValue(overviewQuery.data);

  const focusTask = useMemo(() => {
    const rows = overview?.taskCompletion ?? [];
    return rows[0];
  }, [overview]);

  const focusCourse = useMemo(() => {
    const rows = overview?.courseComparison ?? [];
    return rows[0];
  }, [overview]);

  const attemptHeatmapOption = useMemo(
    () => buildAttemptHeatmapOption(overview?.taskCompletion ?? []),
    [overview],
  );
  const riskSeverityOption = useMemo(
    () => buildDonutOption(overview?.integrity.riskSeverity ?? [], ['#38BDF8', '#F59E0B', '#FB7185'], false),
    [overview],
  );
  const similarityOption = useMemo(
    () => buildDonutOption(overview?.integrity.similarityStatus ?? [], ['#60A5FA', '#8B5CF6', '#34D399']),
    [overview],
  );
  const courseScatterOption = useMemo(
    () => buildCourseScatterOption(overview?.courseComparison ?? []),
    [overview],
  );

  const pageLoadError = overviewQuery.error;
  if (pageLoadError) return <DataLoadError error={pageLoadError} onRetry={() => { void overviewQuery.refetch(); }} />;

  if (overviewQuery.isLoading) {
    return <WorkspaceDashboardSkeleton />;
  }

  if (!overview) {
    return <div className="teacher-analytics-page" />;
  }

  const hasIntegrityData =
    overview.integrity.riskSeverity.some((item) => item.value > 0) ||
    overview.integrity.similarityStatus.some((item) => item.value > 0) ||
    overview.integrity.topRiskRules.some((item) => item.value > 0) ||
    overview.integrity.aiDeclarations > 0 ||
    overview.integrity.aiSourceSubmissions > 0 ||
    overview.integrity.unsourcedSubmissionCount > 0;
  const hasCourseData = overview.courseComparison.length > 0;
  const hasAttemptHeatmapData = overview.taskCompletion.some((item) => item.expectedCount > 0);

  const summaryCards = [
    {
      label: '班级覆盖',
      value: `${overview.summary.courseCount}`,
      detail: `${overview.summary.studentCount} 名学生`,
      accent: 'sky',
      icon: <TeamOutlined />,
    },
    {
      label: '作业完成率',
      value: `${formatPercent(overview.summary.completionRate)}%`,
      detail: `${overview.summary.submissionCount} 份提交已纳入统计`,
      accent: 'violet',
      icon: <FileDoneOutlined />,
    },
    {
      label: '平均得分',
      value: formatScore(overview.summary.averageScore),
      detail: `${overview.summary.reviewedCount} 份已完成复核`,
      accent: 'emerald',
      icon: <CheckCircleOutlined />,
    },
    {
      label: '作弊风险率',
      value: `${formatPercent(overview.summary.flaggedSubmissionRate)}%`,
      detail: `${overview.summary.highRiskSubmissionCount} 份高风险提交`,
      accent: 'rose',
      icon: <SafetyCertificateOutlined />,
    },
    {
      label: '待复核队列',
      value: `${overview.summary.reviewBacklogCount}`,
      detail: `${overview.summary.confirmedIssueCount} 份已确认问题`,
      accent: 'amber',
      icon: <AlertOutlined />,
    },
    {
      label: 'AI 声明覆盖',
      value: `${formatPercent(overview.summary.aiDeclarationRate)}%`,
      detail: `${overview.summary.taskCount} 个任务持续监测`,
      accent: 'cyan',
      icon: <ClusterOutlined />,
    },
  ] as const;

  return (
    <div className="teacher-analytics-page">
      <section className="teacher-analytics-hero">
        <div className="teacher-analytics-hero__mesh" />
        <div className="teacher-analytics-hero__header">
          <div className="teacher-analytics-hero__copy">
            <div className="teacher-analytics-pill">教师学情报表</div>
            <Title level={2} className="teacher-analytics-hero__title">
              一屏掌握
            </Title>
            <Text className="teacher-analytics-hero__subtitle">
              聚焦任务热力、风险分布与班级差异，帮助教师更快识别需要跟进的课程和学生群体。
            </Text>
          </div>

          <div className="teacher-analytics-hero__live">
            <div className="teacher-analytics-panel__badge">实时概览</div>
            <div className="teacher-analytics-hero__live-grid">
              <HeroMetric label="数据更新时间" value={dayjs(overview.updatedAt).format('MM-DD HH:mm')} />
              <HeroMetric label="按时提交率" value={`${formatPercent(overview.summary.onTimeRate)}%`} />
              <HeroMetric label="平均风险" value={`${formatPercent(overview.summary.avgRiskScore)} 分`} />
              <HeroMetric label="待复核队列" value={`${overview.summary.reviewBacklogCount}`} />
            </div>
          </div>
        </div>

        <div className="teacher-analytics-hero__signals">
          <SignalCard
            label="优先催交任务"
            value={focusTask ? focusTask.title : '暂无待跟进任务'}
            detail={focusTask ? `${focusTask.courseName} · 完成率 ${formatPercent(focusTask.completionRate)}%` : '当前暂无需要重点跟进的任务'}
          />
          <SignalCard
            label="重点关注班级"
            value={focusCourse ? focusCourse.name : '暂无班级数据'}
            detail={focusCourse ? `风险率 ${formatPercent(focusCourse.flaggedRate)}% · 待复核 ${focusCourse.reviewBacklogCount}` : '当前暂无可比对的班级数据'}
          />
          <SignalCard
            label="当前复核节奏"
            value={overview.summary.reviewBacklogCount > 0 ? `${overview.summary.reviewBacklogCount} 份待处理` : '暂无待处理'}
            detail={`已确认问题 ${overview.summary.confirmedIssueCount} 份 · AI 声明覆盖 ${formatPercent(overview.summary.aiDeclarationRate)}%`}
          />
        </div>

        <div className="teacher-analytics-kpis">
          {summaryCards.map((card) => (
            <div key={card.label} className={`teacher-analytics-kpi teacher-analytics-kpi--${card.accent}`}>
              <div className="teacher-analytics-kpi__icon">{card.icon}</div>
              <div className="teacher-analytics-kpi__label">{card.label}</div>
              <div className="teacher-analytics-kpi__value">{card.value}</div>
              <div className="teacher-analytics-kpi__detail">{card.detail}</div>
            </div>
          ))}
        </div>
      </section>

      {overviewQuery.isError ? (
        <Alert
          type="warning"
          showIcon
          message="学情报表数据刷新失败"
          description="当前展示的是上一次成功拉取的结果；刷新页面后会自动重试。"
        />
      ) : null}

      <section className="teacher-analytics-focus">
        <Panel
          title="风险与相似度分布"
          subtitle="对比风险等级与相似对状态，帮助教师快速定位主要风险来源。"
          badge="风险地图"
        >
          {hasIntegrityData ? (
            <div className="teacher-analytics-mini-grid teacher-analytics-mini-grid--focus">
              <Chart option={riskSeverityOption} className="teacher-analytics-chart teacher-analytics-chart--focus-donut" />
              <Chart option={similarityOption} className="teacher-analytics-chart teacher-analytics-chart--focus-donut" />
            </div>
          ) : (
            <PanelEmpty
              title="当前暂无风险分布数据"
              description="产生风险标签、相似对和来源治理记录后，这里会展示对应分布。"
              accent="rose"
              metrics={[
                { label: '高风险', value: '0' },
                { label: '相似对', value: '0' },
                { label: '无来源提交', value: `${overview.integrity.unsourcedSubmissionCount}` },
              ]}
            />
          )}
        </Panel>

        <Panel
          title="分次热力矩阵"
          subtitle="按每次任务查看提交、进行中、通过、待修改和未提交占比，分母为该次任务对应班级学生数。"
          badge="分次热图"
        >
          {hasAttemptHeatmapData ? (
            <Chart option={attemptHeatmapOption} className="teacher-analytics-chart teacher-analytics-chart--heatmap" />
          ) : (
            <PanelEmpty
              title="当前暂无分次热力数据"
              description="产生任务并形成班级提交后，这里会按每次任务自动显示各状态覆盖占比。"
              accent="sky"
              metrics={[
                { label: '任务数', value: `${overview.summary.taskCount}` },
                { label: '学生数', value: `${overview.summary.studentCount}` },
                { label: '提交数', value: `${overview.summary.submissionCount}` },
              ]}
            />
          )}
        </Panel>

      </section>

      <Panel
        title="班级整体学情对比"
        subtitle="横向比较完成率、平均得分、风险率与待复核压力，帮助教师更直观地识别班级差异。"
        badge="班级对比"
      >
        {hasCourseData ? (
          <div className="teacher-analytics-grid teacher-analytics-grid--course">
            <Chart option={courseScatterOption} className="teacher-analytics-chart teacher-analytics-chart--xlarge" />
            <div className="teacher-analytics-course-list">
              {overview.courseComparison.map((course) => (
                <CourseCard key={course.courseId} course={course} />
              ))}
            </div>
          </div>
        ) : (
          <div className="teacher-analytics-course-empty">
            <PanelEmpty
              title="当前暂无班级对比数据"
              description="课程、学生和提交数据完善后，这里会展示不同班级的学习表现与处理压力。"
              accent="sky"
              metrics={[
                { label: '班级数', value: `${overview.summary.courseCount}` },
                { label: '学生数', value: `${overview.summary.studentCount}` },
                { label: '提交数', value: `${overview.summary.submissionCount}` },
              ]}
            />
          </div>
        )}
      </Panel>
    </div>
  );
}

function Panel(props: { title: string; subtitle: string; badge: string; children: ReactNode }) {
  return (
    <section className="teacher-analytics-panel">
      <div className="teacher-analytics-panel__header">
        <div>
          <div className="teacher-analytics-panel__badge">{props.badge}</div>
          <h3 className="teacher-analytics-panel__title">{props.title}</h3>
          <p className="teacher-analytics-panel__subtitle">{props.subtitle}</p>
        </div>
      </div>
      {props.children}
    </section>
  );
}

function Chart(props: { option: EChartsOption; className: string }) {
  return <ReactEChartsCore echarts={echarts} option={props.option} className={props.className} />;
}

function SignalCard(props: { label: string; value: string; detail: string }) {
  return (
    <div className="teacher-analytics-signal">
      <div className="teacher-analytics-signal__label">{props.label}</div>
      <div className="teacher-analytics-signal__value">{props.value}</div>
      <div className="teacher-analytics-signal__detail">{props.detail}</div>
    </div>
  );
}

function HeroMetric(props: { label: string; value: string }) {
  return (
    <div className="teacher-analytics-hero__metric">
      <span>{props.label}</span>
      <strong>{props.value}</strong>
    </div>
  );
}

function PanelEmpty(props: {
  title: string;
  description: string;
  accent: 'sky' | 'violet' | 'emerald' | 'amber' | 'rose' | 'cyan';
  metrics: Array<{ label: string; value: string }>;
}) {
  return (
    <div className={`teacher-analytics-empty teacher-analytics-empty--${props.accent}`}>
      <div className="teacher-analytics-empty__orb" />
      <div className="teacher-analytics-empty__body">
        <div className="teacher-analytics-empty__copy">
          <div className="teacher-analytics-empty__eyebrow">暂无数据</div>
          <div className="teacher-analytics-empty__title">{props.title}</div>
          <div className="teacher-analytics-empty__description">{props.description}</div>
        </div>
        <div className="teacher-analytics-empty__metrics">
          {props.metrics.map((metric) => (
            <div key={metric.label} className="teacher-analytics-empty__metric">
              <span>{metric.label}</span>
              <strong>{metric.value}</strong>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}

function CourseCard({ course }: { course: TeacherAnalyticsCourseComparison }) {
  return (
    <div className="teacher-analytics-course-card">
      <div className="teacher-analytics-course-card__top">
        <div>
          <div className="teacher-analytics-course-card__title">{course.name}</div>
          <div className="teacher-analytics-course-card__meta">
            {(course.term || '当前学期')} · {course.studentCount} 人 · {course.taskCount} 个任务
          </div>
        </div>
        <div className="teacher-analytics-course-card__score">{formatScore(course.averageScore)}</div>
      </div>

      <div className="teacher-analytics-course-card__metrics">
        <CourseMetric label="完成率" value={`${formatPercent(course.completionRate)}%`} />
        <CourseMetric label="风险率" value={`${formatPercent(course.flaggedRate)}%`} />
        <CourseMetric label="按时率" value={`${formatPercent(course.onTimeRate)}%`} />
        <CourseMetric label="待复核" value={`${course.reviewBacklogCount}`} />
      </div>

      <div className="teacher-analytics-course-card__bars">
        <div>
          <div className="teacher-analytics-course-card__barlabel">作业完成</div>
          <Progress percent={Math.round(course.completionRate)} showInfo={false} strokeColor={{ '0%': '#38BDF8', '100%': '#8B5CF6' }} />
        </div>
        <div>
          <div className="teacher-analytics-course-card__barlabel">风险暴露</div>
          <Progress percent={Math.round(course.flaggedRate)} showInfo={false} strokeColor={{ '0%': '#F97316', '100%': '#FB7185' }} />
        </div>
      </div>
    </div>
  );
}

function CourseMetric(props: { label: string; value: string }) {
  return (
    <div className="teacher-analytics-course-card__metric">
      <span>{props.label}</span>
      <strong>{props.value}</strong>
    </div>
  );
}

function buildAttemptHeatmapOption(rows: TeacherAnalyticsTaskCompletion[]): EChartsOption {
  const orderedRows = [...rows]
    .sort((left, right) => {
      const leftDeadline = left.deadline ? dayjs(left.deadline).valueOf() : Number.POSITIVE_INFINITY;
      const rightDeadline = right.deadline ? dayjs(right.deadline).valueOf() : Number.POSITIVE_INFINITY;
      if (leftDeadline !== rightDeadline) return leftDeadline - rightDeadline;
      const leftTaskId = Number(left.taskId);
      const rightTaskId = Number(right.taskId);
      if (Number.isFinite(leftTaskId) && Number.isFinite(rightTaskId) && leftTaskId !== rightTaskId) {
        return leftTaskId - rightTaskId;
      }
      return left.title.localeCompare(right.title, 'zh-CN');
    })
    .slice(-8)
    .map((item, index, source) => ({
      ...item,
      attemptNo: rows.length - source.length + index + 1,
    }));

  const metrics = [
    { label: '已提交', value: (item: TaskHeatRow) => percentageByClass(item.submittedCount, item.expectedCount) },
    { label: '进行中', value: (item: TaskHeatRow) => percentageByClass(item.inProgressCount, item.expectedCount) },
    { label: '已通过', value: (item: TaskHeatRow) => percentageByClass(item.passedCount, item.expectedCount) },
    { label: '待修改', value: (item: TaskHeatRow) => percentageByClass(item.revisionCount, item.expectedCount) },
    {
      label: '未提交',
      value: (item: TaskHeatRow) =>
        percentageByClass(Math.max(item.expectedCount - item.submittedCount - item.inProgressCount, 0), item.expectedCount),
    },
  ] as const;

  const data = orderedRows.flatMap((row, columnIndex) =>
    metrics.map((metric, rowIndex) => {
      const rawValue = metric.value(row);
      return [columnIndex, rowIndex, rawValue, rawValue];
    }),
  );

  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      confine: true,
      position: 'top',
      formatter: (rawParams) => {
        const params = Array.isArray(rawParams) ? rawParams[0] : rawParams;
        const dataPoint = (params && Array.isArray(params.data) ? params.data : undefined) as [number, number, number, number] | undefined;
        if (!dataPoint) return '';
        const [columnIndex, rowIndex, , rawValue] = dataPoint;
        const task = orderedRows[columnIndex];
        if (!task) return '';
        return [
          `第 ${task.attemptNo} 次`,
          `${task.title}`,
          `${task.courseName}`,
          `${metrics[rowIndex]?.label ?? ''}：${formatHeatPercent(rawValue)}`,
          `班级人数：${task.expectedCount}`,
        ].join('<br/>');
      },
    },
    grid: { left: 18, right: 84, top: 12, bottom: 30, containLabel: true },
    xAxis: {
      type: 'category',
      data: orderedRows.map((item) => `第${item.attemptNo}次`),
      splitArea: { show: true, areaStyle: { color: ['rgba(248, 250, 252, 0.58)', 'rgba(255, 255, 255, 0.92)'] } },
      axisLabel: { color: CHART_TEXT, margin: 12 },
      axisLine: { lineStyle: { color: CHART_GRID_STRONG } },
      axisTick: { show: false },
    },
    yAxis: {
      type: 'category',
      inverse: true,
      data: metrics.map((metric) => metric.label),
      axisLabel: { color: CHART_TEXT_STRONG, margin: 14 },
      axisLine: { show: false },
      axisTick: { show: false },
      splitArea: { show: true, areaStyle: { color: ['rgba(255, 255, 255, 0.98)', 'rgba(248, 250, 252, 0.78)'] } },
    },
    visualMap: {
      min: 0,
      max: 100,
      dimension: 2,
      orient: 'vertical',
      right: 8,
      top: 'center',
      calculable: false,
      itemWidth: 12,
      itemHeight: 132,
      text: ['高', '低'],
      textGap: 8,
      textStyle: { color: CHART_TEXT },
      inRange: {
        color: ['#EEF2FF', '#BFDBFE', '#60A5FA', '#8B5CF6'],
      },
    },
    series: [
      {
        type: 'heatmap',
        data,
        progressive: 0,
        label: {
          show: true,
          color: CHART_TEXT_STRONG,
          fontSize: 11,
          fontWeight: 700,
          formatter: (params) => {
            const dataPoint = (Array.isArray(params.data) ? params.data : undefined) as [number, number, number, number] | undefined;
            if (!dataPoint) return '';
            return formatHeatPercent(dataPoint[3]);
          },
        },
        itemStyle: {
          borderRadius: 10,
          borderColor: CHART_SURFACE,
          borderWidth: 2,
        },
        emphasis: {
          itemStyle: {
            borderColor: '#FFFFFF',
            borderWidth: 2,
            shadowBlur: 18,
            shadowColor: 'rgba(79, 70, 229, 0.18)',
          },
        },
      },
    ],
  };
}

function buildDonutOption(rows: TeacherAnalyticsValueNode[], colors: string[], showSliceLabels = true): EChartsOption {
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      confine: true,
    },
    legend: {
      bottom: 6,
      left: 'center',
      itemWidth: 10,
      itemHeight: 10,
      itemGap: 16,
      textStyle: { color: CHART_TEXT },
    },
    series: [
      {
        type: 'pie',
        radius: ['40%', '60%'],
        center: ['50%', '40%'],
        avoidLabelOverlap: true,
        minShowLabelAngle: 4,
        label: {
          show: showSliceLabels,
          position: 'outside',
          alignTo: 'edge',
          edgeDistance: 10,
          bleedMargin: 4,
          width: 72,
          overflow: 'break',
          lineHeight: 16,
          color: CHART_TEXT_STRONG,
          formatter: (params) => {
            const value = typeof params.value === 'number' ? params.value : Number(params.value ?? 0);
            if (!value) return '';
            return `${params.name}\n${value}`;
          },
        },
        labelLine: {
          show: showSliceLabels,
          length: 10,
          length2: 8,
          lineStyle: {
            color: CHART_GRID_STRONG,
          },
        },
        itemStyle: {
          borderColor: CHART_SURFACE,
          borderWidth: 4,
        },
        emphasis: {
          scale: false,
        },
        data: rows.map((item, index) => ({
          name: item.label,
          value: item.value,
          itemStyle: { color: colors[index % colors.length] },
        })),
      },
    ],
  };
}

function buildCourseScatterOption(rows: TeacherAnalyticsCourseComparison[]): EChartsOption {
  type ScatterDatum = [number, number, number, number, string];

  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      formatter: (rawParams) => {
        const params = Array.isArray(rawParams) ? rawParams[0] : rawParams;
        const data = (params && Array.isArray(params.data) ? params.data : undefined) as ScatterDatum | undefined;
        if (!data) return '';
        return `${data[4]}<br/>完成率：${Math.round(data[0])}%<br/>平均分：${Math.round(data[1] ?? 0)}<br/>风险率：${Math.round(data[2])}%<br/>学生数：${data[3]}`;
      },
    },
    grid: { left: 40, right: 52, top: 52, bottom: 36, containLabel: true },
    xAxis: {
      type: 'value',
      name: '完成率',
      min: 0,
      max: 100,
      axisLabel: { color: CHART_TEXT, formatter: '{value}%' },
      splitLine: { lineStyle: { color: CHART_GRID } },
      nameGap: 24,
      nameTextStyle: { color: CHART_TEXT },
    },
    yAxis: {
      type: 'value',
      name: '平均得分',
      min: 0,
      max: 100,
      axisLabel: { color: CHART_TEXT },
      splitLine: { lineStyle: { color: CHART_GRID } },
      nameGap: 28,
      nameTextStyle: {
        color: CHART_TEXT,
        padding: [8, 0, 0, 0],
      },
    },
    visualMap: {
      min: 0,
      max: 100,
      dimension: 2,
      right: 0,
      top: 'middle',
      calculable: true,
      textStyle: { color: CHART_TEXT },
      inRange: {
        color: ['#34D399', '#38BDF8', '#8B5CF6', '#FB7185'],
      },
    },
    series: [
      {
        type: 'scatter',
        clip: false,
        symbolSize: (data) => {
          const tuple = data as ScatterDatum;
          return 16 + tuple[3] * 1.1;
        },
        itemStyle: {
          shadowBlur: 18,
          shadowColor: 'rgba(56, 189, 248, 0.35)',
        },
        label: {
          show: true,
          position: 'top',
          distance: 10,
          color: CHART_TEXT_STRONG,
          formatter: (params) => {
            const tuple = (Array.isArray(params.data) ? params.data : undefined) as ScatterDatum | undefined;
            return tuple?.[4] ?? '';
          },
        },
        labelLayout: {
          hideOverlap: true,
        },
        data: rows.map((row) => [
          row.completionRate,
          row.averageScore ?? 0,
          row.flaggedRate,
          row.studentCount,
          row.name,
        ]),
      },
    ],
  };
}

function formatPercent(value: number) {
  return Number.isFinite(value) ? value.toFixed(value >= 10 ? 1 : 1).replace(/\.0$/, '') : '--';
}

function percentageByClass(value: number, total: number) {
  if (!Number.isFinite(value) || !Number.isFinite(total) || total <= 0) return 0;
  return Number(((value / total) * 100).toFixed(1));
}

function formatHeatPercent(value: number) {
  return `${formatPercent(value)}%`;
}

function formatScore(value?: number | null) {
  if (value == null || Number.isNaN(value)) return '--';
  return Number.isInteger(value) ? `${value}` : value.toFixed(1);
}

type TaskHeatRow = TeacherAnalyticsTaskCompletion & { attemptNo: number };
