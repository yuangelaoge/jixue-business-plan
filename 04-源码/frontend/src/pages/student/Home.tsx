import { useEffect, useMemo, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Alert, App as AntdApp, Button, Empty } from "antd";
import {
  ArrowDownOutlined,
  ArrowRightOutlined,
  CheckOutlined,
  ClockCircleOutlined,
  EditOutlined,
  ReadOutlined,
  ReloadOutlined,
  ThunderboltOutlined,
} from "@ant-design/icons";
import dayjs from "dayjs";
import { useNavigate } from "react-router-dom";
import { studentApi } from "@/api/student.api";
import { StudentHomeSkeleton } from "@/components/skeletons/PageSkeletons";
import { getTimeGreeting, STATE_LABEL } from "@/constants/copy";
import type { StudentTaskListItem } from "@/types/domain";
import { StudentTaskCategory, SubmissionState } from "@/types/enums";
import { buildClosedTaskMessage, isWritingClosed } from "@/utils/taskAccess";
import { resolveStudentTaskCategory } from "@/utils/studentTaskCategory";
import { HomeFeatureMotion } from "./HomeFeatureMotion";
import "./home.css";

type HomeFilter = "ALL" | SubmissionState;
const filters: { value: HomeFilter; label: string }[] = [
  { value: "ALL", label: "全部任务" },
  { value: SubmissionState.DRAFT, label: "进行中" },
  { value: SubmissionState.REFLECTED, label: "待提交" },
  { value: SubmissionState.VALIDATION_REQUIRED, label: "待复核 / 补充说明" },
  { value: SubmissionState.PASSED, label: "已通过" },
];

export default function StudentHome() {
  const nav = useNavigate();
  const { modal } = AntdApp.useApp();
  const tasksQuery = useQuery({
    queryKey: ["student-tasks"],
    queryFn: () => studentApi.listAllTasks(),
    refetchInterval: 10_000,
  });
  const statsQuery = useQuery({
    queryKey: ["student-dashboard"],
    queryFn: () => studentApi.getDashboardStats(),
  });
  const quotaQuery = useQuery({
    queryKey: ["student-ai-quota"],
    queryFn: () => studentApi.getAiQuota(),
  });
  const data = tasksQuery.data;
  const stats = statsQuery.data;
  const quota = quotaQuery.data;
  const [filter, setFilter] = useState<HomeFilter>("ALL");
  const [now, setNow] = useState(() => new Date());

  useEffect(() => {
    let intervalId: number | undefined;
    const current = new Date();
    const timeoutId = window.setTimeout(
      () => {
        setNow(new Date());
        intervalId = window.setInterval(() => setNow(new Date()), 60_000);
      },
      (60 - current.getSeconds()) * 1000 - current.getMilliseconds(),
    );
    return () => {
      window.clearTimeout(timeoutId);
      if (intervalId != null) window.clearInterval(intervalId);
    };
  }, []);

  const records = data?.records;
  const list = useMemo(
    () =>
      (records || []).filter(
        (task) => filter === "ALL" || matchesHomeFilter(task, filter),
      ),
    [records, filter],
  );
  const counts = useMemo(
    () => ({
      active: (records || []).filter(
        (task) =>
          resolveStudentTaskCategory(task) === StudentTaskCategory.IN_PROGRESS,
      ).length,
      ready: (records || []).filter(
        (task) =>
          resolveStudentTaskCategory(task) ===
          StudentTaskCategory.READY_TO_SUBMIT,
      ).length,
      passed: (records || []).filter(
        (task) =>
          resolveStudentTaskCategory(task) === StudentTaskCategory.PASSED,
      ).length,
    }),
    [records],
  );
  const featuredTask =
    (records || [])
      .filter(
        (task) =>
          !isWritingClosed(task.deadline, task.state) &&
          resolveStudentTaskCategory(task) === StudentTaskCategory.IN_PROGRESS,
      )
      .sort((a, b) =>
        (b.lastEditAt || "").localeCompare(a.lastEditAt || ""),
      )[0] ||
    (records || []).find(
      (task) =>
        !isWritingClosed(task.deadline, task.state) && task.state === SubmissionState.INIT,
    );

  function openTask(task: StudentTaskListItem) {
    if (isWritingClosed(task.deadline, task.state) && !task.submissionId && !hasPendingValidation(task)) {
      modal.warning({
        title: "任务已关闭",
        content: buildClosedTaskMessage(task.title, task.deadline),
        okText: "我知道了",
        centered: true,
      });
      return;
    }
    if (task.state === SubmissionState.INIT) nav(`/s/task/${task.taskId}`);
    else if (
      (hasPendingValidation(task) ||
        task.state === SubmissionState.VALIDATION_REQUIRED) &&
      task.submissionId
    )
      nav(`/s/validation/${task.submissionId}`);
    else if (task.submissionId) nav(`/s/writing/${task.submissionId}`);
  }

  if (
    (tasksQuery.isLoading || statsQuery.isLoading || quotaQuery.isLoading)
  )
    return <StudentHomeSkeleton />;
  const loadFailed =
    (tasksQuery.isError || statsQuery.isError || quotaQuery.isError);
  const quotaPercent = Math.max(0, Math.min(100, quota?.remainingPercent || 0));

  return (
    <div className="jx-studio-home">
      <header className="studio-greeting studio-reveal">
        <div>
          <p className="studio-welcome">
            {getTimeGreeting(now)}。
          </p>
          <h1>
            让想法，<span>继续生长。</span>
          </h1>
        </div>
        <div className="studio-date">
          <span>{dayjs(now).format("MM.DD")}</span>
          <small>
            {dayjs(now).format("YYYY")} ·{" "}
            {
              [
                "星期日",
                "星期一",
                "星期二",
                "星期三",
                "星期四",
                "星期五",
                "星期六",
              ][now.getDay()]
            }
          </small>
        </div>
      </header>

      {loadFailed && (
        <Alert
          className="studio-error"
          type="warning"
          showIcon
          message="部分数据暂时无法加载"
          description="已保留可用内容，你可以稍后重试。"
          action={
            <Button
              size="small"
              icon={<ReloadOutlined />}
              onClick={() => {
                void tasksQuery.refetch();
                void statsQuery.refetch();
                void quotaQuery.refetch();
              }}
            >
              重试
            </Button>
          }
        />
      )}

      <HomeFeatureMotion>
        <div className="studio-feature-copy">
          <div className="studio-feature-label">
            <span />{" "}
            {featuredTask ? "继续写作" : "开始新一篇"}
          </div>
          <h2 id="studio-feature-title">
            {featuredTask?.title || "你的下一篇，\n从这里开始。"}
          </h2>
          {featuredTask && (
            <p>
              {featuredTask.courseName}
              {featuredTask.wordTarget
                ? ` · 目标 ${featuredTask.wordTarget.toLocaleString()} 字`
                : ""}
            </p>
          )}
          {featuredTask ? (
            <div className="studio-feature-actions">
              <button
                className="studio-lime-button"
                onClick={() => openTask(featuredTask)}
              >
                {primaryLabel(featuredTask)}
                <ArrowRightOutlined />
              </button>
              {featuredTask.lastEditAt && (
                <span>
                  上次编辑 {dayjs(featuredTask.lastEditAt).format("MM-DD HH:mm")}
                </span>
              )}
            </div>
          ) : (
            <button
              className="studio-lime-button"
              onClick={() =>
                document
                  .getElementById("studio-tasks")
                  ?.scrollIntoView({
                    behavior: window.matchMedia(
                      "(prefers-reduced-motion: reduce)",
                    ).matches
                      ? "auto"
                      : "smooth",
                  })
              }
            >
              查看我的任务
              <ArrowDownOutlined />
            </button>
          )}
        </div>
        <div className="studio-feature-art" aria-hidden="true">
          <div className="studio-art-scene">
            <div className="studio-orbit studio-orbit-one" />
            <div className="studio-orbit studio-orbit-two" />
            <svg className="studio-thought-trail" viewBox="0 0 320 310" fill="none">
              <path className="studio-trail-line" d="M 20 220 C 95 270 288 231 283 121 C 280 49 140 8 88 72 C 51 118 91 165 167 154 C 241 143 235 82 198 83" />
              <path className="studio-trail-spark" pathLength="1" d="M 20 220 C 95 270 288 231 283 121 C 280 49 140 8 88 72 C 51 118 91 165 167 154 C 241 143 235 82 198 83" />
              <circle cx="198" cy="83" r="4" />
            </svg>
            <span className="studio-art-cross studio-art-cross-one">+</span>
            <span className="studio-art-cross studio-art-cross-two">+</span>
            <div className="studio-paper-back" />
            <div className="studio-art-paper">
              <span className="studio-paper-top">
                JIXUE <i />
              </span>
              <span className="studio-paper-character">迹</span>
              <div className="studio-paper-lines">
                <i />
                <i />
                <i />
                <i />
              </div>
              <div className="studio-paper-foot">
                <EditOutlined />
              </div>
            </div>
            <div className="studio-art-progress">
              <span className="studio-progress-dot" />
              <span>
                {featuredTask
                  ? `${(featuredTask.wordCount || 0).toLocaleString()} 字正在生长`
                  : "思考，落笔，留下轨迹"}
              </span>
            </div>
          </div>
        </div>
      </HomeFeatureMotion>

      <div className="studio-home-grid studio-reveal">
        <section
          className="studio-task-section"
          id="studio-tasks"
          aria-labelledby="studio-tasks-title"
        >
          <div className="studio-section-heading">
            <div>
              <h2 id="studio-tasks-title">
                我的任务{" "}
                <span>
                  {data ? String(data.records.length).padStart(2, "0") : "—"}
                </span>
              </h2>
            </div>
          </div>
          <div
            className="studio-task-filters"
            role="group"
            aria-label="任务状态筛选"
          >
            {filters.map((item) => (
              <button
                key={item.value}
                className={filter === item.value ? "is-active" : ""}
                aria-pressed={filter === item.value}
                onClick={() => setFilter(item.value)}
              >
                {item.label}
              </button>
            ))}
          </div>
          {list.length === 0 ? (
            <div className="studio-empty">
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={
                  tasksQuery.isError
                    ? "任务列表暂时无法加载，请重试"
                    : filter === "ALL"
                      ? "桌面空空，新的任务到来时会出现在这里"
                      : "这个分类下还没有任务"
                }
              />
            </div>
          ) : (
            <div className="studio-task-list">
              {list.map((task, index) => (
                <TaskRow
                  key={task.taskId}
                  task={task}
                  index={index}
                  onOpen={openTask}
                />
              ))}
            </div>
          )}
        </section>

        <aside className="studio-home-aside" aria-label="写作统计">
          <section className="studio-stat-panel">
            <h2>写过的，都算数。</h2>
            <div className="studio-word-count">
              {stats ? stats.totalWordCount.toLocaleString() : "—"}
              <span>字</span>
            </div>
            <p className="studio-stat-caption">累计写作</p>
            <div className="studio-stat-rule">
              {Array.from({ length: 18 }, (_, index) => (
                <span key={index} />
              ))}
            </div>
            <div className="studio-small-stats">
              <div>
                <strong>
                  {stats && stats.submittedCount > 0
                    ? `${stats.onTimeSubmissionRate}%`
                    : "—"}
                </strong>
                <span>按时提交率</span>
              </div>
              <div>
                <strong>
                  {stats?.overallAverageScore == null
                    ? "—"
                    : formatScore(stats.overallAverageScore)}
                </strong>
                <span>全部课程平均分</span>
              </div>
            </div>
            <div className="studio-task-counts">
              <div>
                <span>
                  <i className="is-active" />
                  进行中
                </span>
                <b>{data ? counts.active : "—"}</b>
              </div>
              <div>
                <span>
                  <i className="is-ready" />
                  待提交
                </span>
                <b>{data ? counts.ready : "—"}</b>
              </div>
              <div>
                <span>
                  <i className="is-passed" />
                  已通过
                </span>
                <b>{data ? counts.passed : "—"}</b>
              </div>
            </div>
          </section>
          <section className="studio-quota-panel">
            <div className="studio-quota-title">
              <span className="studio-ai-icon">
                <ThunderboltOutlined />
              </span>
              <div>
                <h3>AI 写作助手</h3>
              </div>
            </div>
            <div className="studio-quota-amount">
              <span>剩余额度</span>
              <strong>{quota ? `${quota.remainingPercent}%` : "—"}</strong>
            </div>
            <div
              className="studio-quota-bar"
              role="progressbar"
              aria-label="AI 剩余额度"
              aria-valuenow={quotaPercent}
              aria-valuemin={0}
              aria-valuemax={100}
            >
              <span style={{ width: `${quotaPercent}%` }} />
            </div>
            <span className="studio-quota-detail">
              {quota
                ? `${quota.remaining.toLocaleString()} / ${quota.limit.toLocaleString()} 词元`
                : quotaQuery.isError
                  ? "额度暂时无法加载"
                  : "额度同步中"}
            </span>
          </section>
        </aside>
      </div>


    </div>
  );
}

function TaskRow({
  task,
  index,
  onOpen,
}: {
  task: StudentTaskListItem;
  index: number;
  onOpen: (task: StudentTaskListItem) => void;
}) {
  const deadline = dayjs(task.deadline);
  const deadlineValid = deadline.isValid();
  const leftHours = deadlineValid ? deadline.diff(dayjs(), "hour") : Number.NaN;
  const urgent = deadlineValid && leftHours >= 0 && leftHours < 48;
  const closed = isWritingClosed(task.deadline, task.state) && !task.submissionId && !hasPendingValidation(task);
  const category = resolveStudentTaskCategory(task);
  const progress = taskProgress(task);
  const score = task.reviewFeedback?.score ?? task.score;
  const stateClass =
    hasPendingValidation(task) ||
    task.state === SubmissionState.VALIDATION_REQUIRED
      ? "needs-attention"
      : category === StudentTaskCategory.PASSED
        ? "is-passed"
        : category === StudentTaskCategory.READY_TO_SUBMIT
          ? "is-ready"
          : "";
  return (
    <article className="studio-task-row">
      <span className="studio-task-number">
        {String(index + 1).padStart(2, "0")}
      </span>
      <div className="studio-task-main">
        <div className="studio-task-topline">
          <span className="studio-task-course">{task.courseName}</span>
          <span className={`studio-state ${stateClass}`}>
            {category === StudentTaskCategory.PASSED ? (
              <CheckOutlined />
            ) : (
              <i />
            )}
            {hasPendingValidation(task)
              ? "待补充说明"
              : category === StudentTaskCategory.READY_TO_SUBMIT
                ? "待提交"
                : STATE_LABEL[task.state]}
          </span>
        </div>
        <h3>
          <button onClick={() => onOpen(task)}>{task.title}</button>
        </h3>
        <div className="studio-task-meta">
          <span className={urgent ? "is-urgent" : ""}>
            <ClockCircleOutlined />
            {urgent
              ? `还剩 ${leftHours < 1 ? "不足 1" : leftHours} 小时`
              : closed
                ? "任务已截止"
                : deadlineValid
                  ? `${deadline.format("MM-DD HH:mm")} 截止`
                  : "截止时间待确认"}
          </span>
          <span>
            {task.wordTarget
              ? `目标 ${task.wordTarget.toLocaleString()} 字`
              : "字数要求待同步"}
          </span>
          {score != null && (
            <span className="studio-task-score">{formatScore(score)} 分</span>
          )}
        </div>
        <div className="studio-task-bottom">
          <div className="studio-task-progress-wrap">
            <div
              className="studio-task-progress"
              role="progressbar"
              aria-label={`${task.title} 字数进度`}
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={progress}
            >
              <span style={{ width: `${progress}%` }} />
            </div>
            <span>
              {task.wordCount
                ? `${task.wordCount.toLocaleString()} 字`
                : "尚未动笔"}
              <b>{progress}%</b>
            </span>
          </div>
          <button
            className={`studio-task-open ${closed ? "is-closed" : ""}`}
            onClick={() => onOpen(task)}
            aria-label={`${closed ? "查看关闭提醒" : primaryLabel(task)}：${task.title}`}
          >
            {closed ? "已截止" : primaryLabel(task)}
            <ArrowRightOutlined />
          </button>
        </div>
        {task.reviewFeedback?.comments?.trim() && (
          <div className="studio-task-feedback">
            <ReadOutlined />
            <div>
              <span>
                教师反馈
                {task.reviewFeedback.createdAt
                  ? ` · ${dayjs(task.reviewFeedback.createdAt).format("MM-DD")}`
                  : ""}
              </span>
              <p>{task.reviewFeedback.comments}</p>
            </div>
          </div>
        )}
      </div>
    </article>
  );
}

function taskProgress(task: StudentTaskListItem) {
  return task.wordTarget
    ? Math.max(
        0,
        Math.min(
          100,
          Math.round(((task.wordCount || 0) / task.wordTarget) * 100),
        ),
      )
    : 0;
}
function hasPendingValidation(task: StudentTaskListItem) {
  return (task.pendingValidationCount || 0) > 0;
}
function primaryLabel(task: StudentTaskListItem) {
  if (
    hasPendingValidation(task) ||
    task.state === SubmissionState.VALIDATION_REQUIRED
  )
    return "补充说明";
  if (task.state === SubmissionState.INIT) return "开始写作";
  if (
    (
      [
        SubmissionState.DRAFT,
        SubmissionState.DECLARED,
        SubmissionState.REFLECTED,
        SubmissionState.NEED_REVISION,
        SubmissionState.REJECTED,
      ] as SubmissionState[]
    ).includes(task.state)
  )
    return "继续写作";
  return "查看内容";
}
function matchesHomeFilter(task: StudentTaskListItem, filter: SubmissionState) {
  const category = resolveStudentTaskCategory(task);
  switch (filter) {
    case SubmissionState.DRAFT:
      return category === StudentTaskCategory.IN_PROGRESS;
    case SubmissionState.REFLECTED:
      return category === StudentTaskCategory.READY_TO_SUBMIT;
    case SubmissionState.VALIDATION_REQUIRED:
      return category === StudentTaskCategory.PENDING_VALIDATION;
    case SubmissionState.PASSED:
      return category === StudentTaskCategory.PASSED;
    default:
      return task.state === filter;
  }
}
function formatScore(value: number) {
  return Number.isInteger(value) ? String(value) : value.toFixed(1);
}
