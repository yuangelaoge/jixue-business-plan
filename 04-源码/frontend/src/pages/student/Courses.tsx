import { useDeferredValue, useMemo, useState, type ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, App as AntdApp, Button, Empty, Input, Progress, Tag, Typography } from 'antd';
import {
  ArrowRightOutlined,
  BookOutlined,
  CalendarOutlined,
  ClockCircleOutlined,
  FileTextOutlined,
  SearchOutlined,
  StarOutlined,
  UserOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import { useNavigate } from 'react-router-dom';
import { studentApi } from '@/api/student.api';
import { CardsPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { STATE_LABEL } from '@/constants/copy';
import type {
  StudentCourseOverview,
  StudentCourseResourceSummary,
  StudentCourseTaskSummary,
} from '@/types/domain';
import { SubmissionState } from '@/types/enums';
import { buildClosedTaskMessage, isWritingClosed } from '@/utils/taskAccess';
import './courses.css';

const { Title, Text } = Typography;

const TASK_PRIORITY: Record<SubmissionState, number> = {
  [SubmissionState.VALIDATION_REQUIRED]: 0,
  [SubmissionState.SUBMITTED]: 1,
  [SubmissionState.UNDER_REVIEW]: 2,
  [SubmissionState.NEED_REVISION]: 3,
  [SubmissionState.REJECTED]: 3,
  [SubmissionState.REFLECTED]: 4,
  [SubmissionState.DRAFT]: 5,
  [SubmissionState.DECLARED]: 6,
  [SubmissionState.INIT]: 7,
  [SubmissionState.PASSED]: 8,
};

type StatusTone = 'primary' | 'success' | 'danger' | 'muted' | 'warning';

interface CourseCardModel {
  course: StudentCourseOverview;
  displayName: string;
  displayTeacher: string;
  progressPercent: number;
  startedTaskCount: number;
  primaryTask: StudentCourseTaskSummary | null;
  primaryTaskTitle: string;
  primaryTaskHint: string;
  primaryActionLabel: string;
  primaryTaskTone: string;
  resourcesPreview: StudentCourseResourceSummary[];
  statusSummary: Array<{
    key: string;
    label: string;
    value: number;
    tone: StatusTone;
  }>;
  searchText: string;
}

export default function StudentCoursesPage() {
  const nav = useNavigate();
  const { modal } = AntdApp.useApp();
  const [keyword, setKeyword] = useState('');
  const deferredKeyword = useDeferredValue(keyword);
  const { data = [], isLoading, error, refetch } = useQuery({
    queryKey: ['student-courses'],
    queryFn: () => studentApi.listCourses(),
  });

  const courseCards = useMemo(() => data.map((course) => buildCourseCardModel(course)), [data]);
  const filteredCourses = useMemo(() => {
    const normalizedKeyword = deferredKeyword.trim().toLowerCase();
    if (!normalizedKeyword) {
      return courseCards;
    }

    return courseCards.filter((course) => course.searchText.includes(normalizedKeyword));
  }, [courseCards, deferredKeyword]);

  const openTask = (task: StudentCourseTaskSummary) => {
    const blocked = isTaskBlocked(task);
    if (blocked) {
      modal.warning({
        title: '任务已关闭',
        content: buildClosedTaskMessage(task.title, task.deadline),
        okText: '我知道了',
        centered: true,
      });
      return;
    }

    if (task.state === SubmissionState.INIT) {
      nav(`/s/task/${task.taskId}`);
      return;
    }

    if (hasPendingValidation(task) && task.submissionId) {
      nav(`/s/validation/${task.submissionId}`);
      return;
    }

    if (task.state === SubmissionState.VALIDATION_REQUIRED && task.submissionId) {
      nav(`/s/validation/${task.submissionId}`);
      return;
    }

    if (task.submissionId) {
      nav(`/s/writing/${task.submissionId}`);
      return;
    }

    nav(`/s/task/${task.taskId}`);
  };

  if (error) return <Alert type="error" showIcon message="课程加载失败" description={error.message} action={<Button onClick={() => void refetch()}>重试</Button>} />;

  if (isLoading) {
    return <CardsPageSkeleton />;
  }

  return (
    <div className="student-courses-page">
      <section className="student-courses-header">
        <div className="student-courses-header-copy">
          <div className="student-courses-eyebrow">课程目录</div>
          <Title level={2} style={{ margin: '10px 0 8px' }}>
            课程
          </Title>
          <Text className="student-courses-description">
            按课程查看教师、资料与下一步入口。任务清单请在工作台查看。
          </Text>
          <div className="student-courses-summary">
            {keyword.trim()
              ? `筛选结果 ${filteredCourses.length} / ${courseCards.length} 门课程`
              : `共 ${courseCards.length} 门课程`}
          </div>
        </div>

        <div className="student-courses-toolbar">
          <Input
            allowClear
            className="student-courses-search"
            prefix={<SearchOutlined />}
            placeholder="搜索课程、教师、资料或最近任务"
            value={keyword}
            onChange={(event) => setKeyword(event.target.value)}
          />
        </div>
      </section>

      {filteredCourses.length === 0 ? (
        <div className="student-courses-empty jx-card">
          <Empty
            description={
              courseCards.length === 0 ? '当前还没有加入课程' : '没有找到匹配的课程'
            }
          />
        </div>
      ) : (
        <div className="student-course-list">
          {filteredCourses.map((courseCard) => {
            const blocked = courseCard.primaryTask ? isTaskBlocked(courseCard.primaryTask) : false;

            return (
              <article key={courseCard.course.id} className="student-course-card">
                <div className="student-course-card__header">
                  <div className="student-course-card__title-block">
                    <div className="student-course-card__eyebrow">课程</div>
                    <h3 className="student-course-card__title">{courseCard.displayName}</h3>
                    <div className="student-course-card__meta">
                      <span>
                        <BookOutlined /> {courseCard.course.term || '当前学期'}
                      </span>
                      <span>
                        <UserOutlined /> {courseCard.displayTeacher}
                      </span>
                      <span>
                        <CalendarOutlined /> {formatCourseDeadline(courseCard.course.nextDeadline)}
                      </span>
                    </div>
                  </div>

                  <div className="student-course-card__progress">
                    <div className="student-course-card__progress-head">
                      <span>累计写作 / 最低要求</span>
                      <strong>
                        {courseCard.course.totalWordCount.toLocaleString()} /{' '}
                        {courseCard.course.totalWordTarget.toLocaleString()}
                      </strong>
                    </div>
                    <Progress
                      percent={courseCard.progressPercent}
                      showInfo={false}
                      strokeColor={{ '0%': '#4F46E5', '100%': '#0D9488' }}
                    />
                    <div className="student-course-card__progress-foot">
                      <span>按全部作业最低字数计算</span>
                      <strong>{courseCard.progressPercent}%</strong>
                    </div>
                  </div>
                </div>

                <div className="student-course-card__metrics">
                  <CourseMetric
                    icon={<BookOutlined />}
                    label="任务"
                    value={courseCard.course.taskCount}
                  />
                  <CourseMetric
                    icon={<FileTextOutlined />}
                    label="资料"
                    value={courseCard.course.docCount}
                  />
                  <CourseMetric
                    icon={<ClockCircleOutlined />}
                    label="已启动"
                    value={courseCard.startedTaskCount}
                  />
                  <CourseMetric
                    icon={<StarOutlined />}
                    label="作业均分"
                    value={
                      courseCard.course.averageScore == null
                        ? '--'
                        : formatAverageScore(courseCard.course.averageScore)
                    }
                  />
                </div>

                <div className="student-course-card__body">
                  <section className="student-course-card__next">
                    <div className="student-course-card__section-eyebrow">下一步</div>
                    {courseCard.primaryTask ? (
                      <>
                        <div className="student-course-card__next-title">
                          {courseCard.primaryTaskTitle}
                        </div>
                        <div className="student-course-card__next-meta">
                          <span className={`jx-tag ${courseCard.primaryTaskTone}`}>
                            {STATE_LABEL[courseCard.primaryTask.state]}
                          </span>
                          <span>
                            <CalendarOutlined />{' '}
                            {formatTaskDeadlineText(courseCard.primaryTask.deadline)}
                          </span>
                          <span>
                            <ClockCircleOutlined />{' '}
                            {courseCard.primaryTask.lastEditAt
                              ? `上次编辑 ${formatShortDateTime(courseCard.primaryTask.lastEditAt)}`
                              : '尚未留下写作记录'}
                          </span>
                        </div>
                        <div className="student-course-card__next-hint">
                          {courseCard.primaryTaskHint}
                        </div>
                      </>
                    ) : (
                      <div className="student-course-card__empty-copy">
                        教师发布任务后，这里会显示本课程的下一步入口。
                      </div>
                    )}
                  </section>

                  <section className="student-course-card__resources">
                    <div className="student-course-card__section-eyebrow">资料预览</div>
                    {courseCard.resourcesPreview.length === 0 ? (
                      <div className="student-course-card__empty-copy">
                        教师暂未上传课程资料。
                      </div>
                    ) : (
                      <div className="student-course-card__resource-list">
                        {courseCard.resourcesPreview.map((resource) => (
                          <ResourcePreview key={resource.id} resource={resource} />
                        ))}
                        {courseCard.course.resources.length > courseCard.resourcesPreview.length ? (
                          <div className="student-course-card__more">
                            另有{' '}
                            {courseCard.course.resources.length - courseCard.resourcesPreview.length}{' '}
                            份资料已进入课程空间
                          </div>
                        ) : null}
                      </div>
                    )}
                  </section>
                </div>

                <div className="student-course-card__footer">
                  <div className="student-course-card__states">
                    {courseCard.statusSummary.map((item) => (
                      <CourseStatusPill
                        key={item.key}
                        label={item.label}
                        value={item.value}
                        tone={item.tone}
                      />
                    ))}
                  </div>

                  <div className="student-course-card__actions">
                    <div className="student-course-card__activity">
                      {formatCourseActivity(courseCard.course.lastActivityAt)}
                    </div>
                    <Button
                      type="primary"
                      icon={<ArrowRightOutlined />}
                      className={
                        blocked
                          ? 'student-course-card__action-button student-course-card__action-button--blocked'
                          : 'student-course-card__action-button'
                      }
                      disabled={!courseCard.primaryTask}
                      onClick={() => {
                        if (courseCard.primaryTask) {
                          openTask(courseCard.primaryTask);
                        }
                      }}
                    >
                      {courseCard.primaryActionLabel}
                    </Button>
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}

function CourseMetric({
  icon,
  label,
  value,
}: {
  icon: ReactNode;
  label: string;
  value: number | string;
}) {
  return (
    <div className="student-course-card__metric">
      <div className="student-course-card__metric-icon">{icon}</div>
      <div>
        <div className="student-course-card__metric-value">{value}</div>
        <div className="student-course-card__metric-label">{label}</div>
      </div>
    </div>
  );
}

function CourseStatusPill({
  label,
  value,
  tone,
}: {
  label: string;
  value: number;
  tone: StatusTone;
}) {
  return (
    <div className={`student-course-card__state-pill student-course-card__state-pill--${tone}`}>
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  );
}

function ResourcePreview({ resource }: { resource: StudentCourseResourceSummary }) {
  return (
    <div className="student-course-card__resource-row">
      <div className="student-course-card__resource-icon">
        <FileTextOutlined />
      </div>
      <div className="student-course-card__resource-main">
        <div className="student-course-card__resource-title">
          {sanitizeDisplayText(resource.title, '资料标题待同步')}
        </div>
        <div className="student-course-card__resource-meta">
          <span>{resource.charCount.toLocaleString()} 字</span>
          <span>
            {resource.uploadedAt ? `上传于 ${formatShortDate(resource.uploadedAt)}` : '上传时间待同步'}
          </span>
        </div>
        {resource.tags.length > 0 ? (
          <div className="student-course-card__resource-tags">
            {resource.tags.slice(0, 2).map((tag) => (
              <Tag key={tag} bordered={false}>
                {tag}
              </Tag>
            ))}
          </div>
        ) : null}
      </div>
    </div>
  );
}

function buildCourseCardModel(course: StudentCourseOverview): CourseCardModel {
  const primaryTask = pickPrimaryTask(course.tasks);
  const startedTaskCount = course.tasks.filter((task) => task.state !== SubmissionState.INIT).length;

  return {
    course,
    displayName: sanitizeDisplayText(course.name, '课程名称待同步'),
    displayTeacher: sanitizeDisplayText(course.teacherName, '未分配教师'),
    progressPercent: getWordProgressPercent(course.totalWordCount, course.totalWordTarget),
    startedTaskCount,
    primaryTask,
    primaryTaskTitle: primaryTask
      ? sanitizeDisplayText(primaryTask.title, '任务标题待同步')
      : '当前暂无可继续任务',
    primaryTaskHint: primaryTask ? getTaskActionHint(primaryTask) : '当前课程还没有任务。',
    primaryActionLabel: primaryTask ? getTaskActionLabel(primaryTask) : '当前暂无任务',
    primaryTaskTone: primaryTask ? getTaskTone(primaryTask.state, primaryTask.pendingValidationCount) : 'jx-tag-muted',
    resourcesPreview: course.resources.slice(0, 3),
    statusSummary: [
      {
        key: 'reviewing',
        label: '待复核',
        value: countTasksByState(course.tasks, [SubmissionState.UNDER_REVIEW]),
        tone: 'primary',
      },
      {
        key: 'revision',
        label: '待修改',
        value: countTasksByState(course.tasks, [SubmissionState.NEED_REVISION, SubmissionState.REJECTED]),
        tone: 'warning',
      },
      {
        key: 'validation',
        label: '待补充说明',
        value: countPendingValidationTasks(course.tasks),
        tone: 'danger',
      },
      {
        key: 'passed',
        label: '已通过',
        value: countTasksByState(course.tasks, [SubmissionState.PASSED]),
        tone: 'success',
      },
      {
        key: 'init',
        label: '未开始',
        value: countTasksByState(course.tasks, [SubmissionState.INIT]),
        tone: 'muted',
      },
    ],
    searchText: [
      sanitizeDisplayText(course.name, ''),
      course.term || '',
      sanitizeDisplayText(course.teacherName, ''),
      primaryTask ? sanitizeDisplayText(primaryTask.title, '') : '',
      ...course.resources.map((resource) => sanitizeDisplayText(resource.title, '')),
    ]
      .join(' ')
      .toLowerCase(),
  };
}

function pickPrimaryTask(tasks: StudentCourseTaskSummary[]) {
  if (tasks.length === 0) {
    return null;
  }

  return [...tasks].sort((left, right) => {
    const priorityGap = taskPriority(left) - taskPriority(right);
    if (priorityGap !== 0) {
      return priorityGap;
    }

    const deadlineGap = normalizeDeadlineValue(left.deadline) - normalizeDeadlineValue(right.deadline);
    if (deadlineGap !== 0) {
      return deadlineGap;
    }

    return normalizeActivityValue(right.lastEditAt) - normalizeActivityValue(left.lastEditAt);
  })[0];
}

function getTaskActionLabel(task: StudentCourseTaskSummary) {
  if (isTaskBlocked(task)) {
    return '查看截止说明';
  }

  if (hasPendingValidation(task)) {
    return '补充说明';
  }

  switch (task.state) {
    case SubmissionState.INIT:
      return '开始写作';
    case SubmissionState.VALIDATION_REQUIRED:
      return '补充说明';
    case SubmissionState.DRAFT:
    case SubmissionState.DECLARED:
    case SubmissionState.REFLECTED:
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return '继续写作';
    default:
      return '查看内容';
  }
}

function getTaskActionHint(task: StudentCourseTaskSummary) {
  if (isTaskBlocked(task)) {
    return '任务已截止，点击查看关闭说明。';
  }

  if (hasPendingValidation(task)) {
    return '系统为这篇提交生成了补充说明问题。补充说明不会阻塞复核，但会影响是否保留 R6 风格突变风险。';
  }

  switch (task.state) {
    case SubmissionState.VALIDATION_REQUIRED:
      return '系统为这篇提交生成了补充说明问题。补充说明不会阻塞复核，但会影响是否保留 R6 风格突变风险。';
    case SubmissionState.UNDER_REVIEW:
    case SubmissionState.SUBMITTED:
      return '当前提交已进入复核阶段，可查看内容与状态。';
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return '教师已给出修改意见，完善后重新提交即可恢复复核。';
    case SubmissionState.PASSED:
      return '该任务已通过，可回看提交内容与写作记录。';
    case SubmissionState.INIT:
      return '从课程页直接进入任务，开始本次写作。';
    default:
      return '从当前状态继续推进这项任务。';
  }
}

function getTaskTone(state: SubmissionState, pendingValidationCount = 0) {
  if (pendingValidationCount > 0) {
    return 'jx-tag-danger';
  }

  switch (state) {
    case SubmissionState.DRAFT:
    case SubmissionState.DECLARED:
    case SubmissionState.REFLECTED:
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return 'jx-tag-warn';
    case SubmissionState.SUBMITTED:
    case SubmissionState.UNDER_REVIEW:
      return 'jx-tag-primary';
    case SubmissionState.VALIDATION_REQUIRED:
      return 'jx-tag-danger';
    case SubmissionState.PASSED:
      return 'jx-tag-success';
    default:
      return 'jx-tag-muted';
  }
}

function isTaskBlocked(task: StudentCourseTaskSummary) {
  return isWritingClosed(task.deadline, task.state) && !task.submissionId && !hasPendingValidation(task);
}

function getWordProgressPercent(current: number, target: number) {
  if (!target || target <= 0) {
    return 0;
  }
  return Math.min(100, Math.round((current / target) * 100));
}

function countTasksByState(tasks: StudentCourseTaskSummary[], states: SubmissionState[]) {
  const stateSet = new Set(states);
  return tasks.filter((task) => stateSet.has(task.state)).length;
}

function countPendingValidationTasks(tasks: StudentCourseTaskSummary[]) {
  return tasks.filter((task) => hasPendingValidation(task)).length;
}

function hasPendingValidation(task: { pendingValidationCount?: number | null }) {
  return (task.pendingValidationCount || 0) > 0;
}

function taskPriority(task: StudentCourseTaskSummary) {
  return hasPendingValidation(task) ? 0 : TASK_PRIORITY[task.state];
}

function formatCourseDeadline(deadline?: string | null) {
  if (!deadline) {
    return '当前没有即将截止任务';
  }
  const dueAt = dayjs(deadline);
  if (!dueAt.isValid()) {
    return '截止时间待确认';
  }
  return `下一项截止 ${dueAt.format('MM-DD HH:mm')}`;
}

function formatTaskDeadlineText(deadline?: string | null) {
  if (!deadline) {
    return '截止时间待确认';
  }

  const dueAt = dayjs(deadline);
  if (!dueAt.isValid()) {
    return '截止时间待确认';
  }

  const now = dayjs();
  if (dueAt.isBefore(now)) {
    return `已于 ${dueAt.format('MM-DD HH:mm')} 截止`;
  }

  const diffHours = dueAt.diff(now, 'hour', true);
  if (diffHours < 24) {
    return `${Math.max(1, Math.ceil(diffHours))} 小时后截止`;
  }

  return `${Math.ceil(diffHours / 24)} 天后截止`;
}

function formatCourseActivity(lastActivityAt?: string | null) {
  if (!lastActivityAt) {
    return '尚无写作记录';
  }

  const activityAt = dayjs(lastActivityAt);
  if (!activityAt.isValid()) {
    return '活动时间待同步';
  }

  return `最近活动 ${activityAt.format('MM-DD HH:mm')}`;
}

function formatShortDateTime(value?: string | null) {
  const ts = dayjs(value);
  return ts.isValid() ? ts.format('MM-DD HH:mm') : '--';
}

function formatShortDate(value?: string | null) {
  const ts = dayjs(value);
  return ts.isValid() ? ts.format('MM-DD') : '--';
}

function normalizeDeadlineValue(deadline?: string | null) {
  if (!deadline) {
    return Number.MAX_SAFE_INTEGER;
  }
  const dueAt = dayjs(deadline);
  if (!dueAt.isValid()) {
    return Number.MAX_SAFE_INTEGER;
  }
  return dueAt.valueOf();
}

function normalizeActivityValue(value?: string | null) {
  if (!value) {
    return 0;
  }
  const activityAt = dayjs(value);
  return activityAt.isValid() ? activityAt.valueOf() : 0;
}

function formatAverageScore(value: number) {
  return Number.isInteger(value) ? `${value}` : value.toFixed(1);
}

function sanitizeDisplayText(value: string | null | undefined, fallback: string) {
  if (isBrokenDisplayText(value)) {
    return fallback;
  }

  return value!.trim();
}

function isBrokenDisplayText(value: string | null | undefined) {
  const text = value?.trim();
  if (!text) {
    return true;
  }

  const compact = text.replace(/\s/g, '');
  if (!compact) {
    return true;
  }

  return /^[?？�]+$/.test(compact) || compact.includes('�');
}
